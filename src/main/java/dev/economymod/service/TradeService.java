package dev.economymod.service;

import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.gui.TradeMenu;
import dev.economymod.storage.Database;
import dev.economymod.util.ChatInput;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import dev.economymod.util.Perms;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Direct trade between two online players: each one offers items and/or money, both confirm,
 * and after a short countdown everything is exchanged at once.
 * <p>
 * Offered items leave the player's inventory and are kept in the {@code trade_escrow} table until the
 * trade ends: if the server crashes they are returned through the collection box at the next start.
 * Money is only withdrawn when the trade completes. Any change to either offer resets both confirmations.
 */
public final class TradeService {
	private TradeService() {}

	/** Item slots available to each player in the trade GUI. */
	public static final int MAX_ITEMS = 20;
	private static final String RETURN_SOURCE = "Returned from a cancelled trade";

	public static final class Offer {
		final long escrowId;
		public final ItemStack item;
		public int count;

		Offer(long escrowId, ItemStack item, int count) {
			this.escrowId = escrowId;
			this.item = item;
			this.count = count;
		}
	}

	public static final class Side {
		public final ServerPlayer player;
		public final List<Offer> items = new ArrayList<>();
		public long money;
		public boolean ready;
		public boolean typing;
		TradeMenu menu;
		boolean reopening;

		Side(ServerPlayer player) {
			this.player = player;
		}

		public String name() {
			return player.getPlainTextName();
		}
	}

	public static final class Session {
		public final Side a, b;
		/** Seconds left before completion, -1 when not counting down. */
		public int countdown = -1;
		boolean closed;

		Session(ServerPlayer a, ServerPlayer b) {
			this.a = new Side(a);
			this.b = new Side(b);
		}

		public Side side(ServerPlayer p) {
			return a.player.getUUID().equals(p.getUUID()) ? a : b;
		}

		public Side other(Side s) {
			return s == a ? b : a;
		}

		public boolean active() {
			return !closed;
		}
	}

	private record Request(UUID from, String fromName, UUID to, long expiresAt) {}

	/** Pending requests, keyed by the sender (one outgoing request per player). */
	private static final Map<UUID, Request> requests = new HashMap<>();
	private static final Map<UUID, Session> sessions = new HashMap<>();

	public static Session session(ServerPlayer p) {
		return sessions.get(p.getUUID());
	}

	// ---------------------------------------------------------------- requests

	/** Why the two players can't trade right now, or null if they can. */
	private static String problem(ServerPlayer from, ServerPlayer to) {
		ModConfig c = ModConfig.get();
		if (from.getUUID().equals(to.getUUID())) return "You can't trade with yourself.";
		if (sessions.containsKey(from.getUUID())) return "You are already trading.";
		if (sessions.containsKey(to.getUUID())) return to.getPlainTextName() + " is already trading.";
		if (to.isSpectator() || from.isSpectator()) return "Spectators can't trade.";
		if (!Perms.check(to, Perms.TRADE, c.tradePermissionLevel)) return to.getPlainTextName() + " can't trade.";
		if (c.tradeMaxDistance > 0) {
			if (from.level() != to.level() || from.distanceTo(to) > c.tradeMaxDistance) {
				return "You must be within " + (int) c.tradeMaxDistance + " blocks of " + to.getPlainTextName() + " to trade.";
			}
		}
		return null;
	}

	public static void request(ServerPlayer from, ServerPlayer to) {
		String err = problem(from, to);
		if (err != null) {
			from.sendSystemMessage(Msg.err(err));
			return;
		}
		// If the other player had already asked us, the request counts as accepted
		Request reverse = requests.get(to.getUUID());
		if (reverse != null && reverse.to().equals(from.getUUID())) {
			requests.remove(to.getUUID());
			start(to, from);
			return;
		}
		int timeout = Math.max(10, ModConfig.get().tradeRequestTimeoutSeconds);
		requests.put(from.getUUID(), new Request(from.getUUID(), from.getPlainTextName(), to.getUUID(),
				System.currentTimeMillis() + timeout * 1000L));
		String name = from.getPlainTextName();
		from.sendSystemMessage(Msg.ok("Trade request sent to " + to.getPlainTextName() + " (expires in " + timeout + "s). ").copy()
				.append(Msg.button("Cancel", ChatFormatting.RED, "/trade cancel", "Withdraw the request")));
		to.sendSystemMessage(Msg.info(name + " wants to trade with you. ").copy()
				.append(Msg.button("Accept", ChatFormatting.GREEN, "/trade accept " + name, "Open the trade"))
				.append(" ")
				.append(Msg.button("Decline", ChatFormatting.RED, "/trade deny " + name, "Decline the request")));
	}

	/** Accepts the request of {@code fromName} (or the most recent one if null). */
	public static void accept(ServerPlayer to, String fromName) {
		Request r = incoming(to, fromName);
		if (r == null) {
			to.sendSystemMessage(Msg.err(fromName == null ? "You have no trade requests." : "No trade request from " + fromName + "."));
			return;
		}
		ServerPlayer from = Mailbox.online(r.from());
		if (from == null) {
			requests.remove(r.from());
			to.sendSystemMessage(Msg.err(r.fromName() + " is no longer online."));
			return;
		}
		String err = problem(to, from);
		if (err != null) {
			to.sendSystemMessage(Msg.err(err));
			return;
		}
		requests.remove(r.from());
		start(from, to);
	}

	public static void deny(ServerPlayer to, String fromName) {
		Request r = incoming(to, fromName);
		if (r == null) {
			to.sendSystemMessage(Msg.err(fromName == null ? "You have no trade requests." : "No trade request from " + fromName + "."));
			return;
		}
		requests.remove(r.from());
		to.sendSystemMessage(Msg.info("Trade request from " + r.fromName() + " declined."));
		ServerPlayer from = Mailbox.online(r.from());
		if (from != null) from.sendSystemMessage(Msg.err(to.getPlainTextName() + " declined your trade request."));
	}

	/** Withdraws the player's outgoing request, or cancels the trade in progress. */
	public static void cancel(ServerPlayer player) {
		Session s = sessions.get(player.getUUID());
		if (s != null) {
			cancel(s, player.getPlainTextName() + " cancelled the trade.", null);
			return;
		}
		Request r = requests.remove(player.getUUID());
		if (r == null) {
			player.sendSystemMessage(Msg.err("You have no pending trade request."));
			return;
		}
		player.sendSystemMessage(Msg.info("Trade request withdrawn."));
		ServerPlayer to = Mailbox.online(r.to());
		if (to != null) to.sendSystemMessage(Msg.info(r.fromName() + " withdrew the trade request."));
	}

	private static Request incoming(ServerPlayer to, String fromName) {
		Request best = null;
		for (Request r : requests.values()) {
			if (!r.to().equals(to.getUUID())) continue;
			if (fromName != null && !r.fromName().equalsIgnoreCase(fromName)) continue;
			if (best == null || r.expiresAt() > best.expiresAt()) best = r;
		}
		return best;
	}

	/** Names of the players who sent a request to this player (for command suggestions). */
	public static List<String> incomingNames(UUID to) {
		return requests.values().stream().filter(r -> r.to().equals(to)).map(Request::fromName).toList();
	}

	// ---------------------------------------------------------------- session

	private static void start(ServerPlayer a, ServerPlayer b) {
		requests.remove(a.getUUID());
		requests.remove(b.getUUID());
		Session s = new Session(a, b);
		sessions.put(a.getUUID(), s);
		sessions.put(b.getUUID(), s);
		open(s, s.a);
		open(s, s.b);
		a.sendSystemMessage(Msg.ok("Trade with " + b.getPlainTextName() + " started."));
		b.sendSystemMessage(Msg.ok("Trade with " + a.getPlainTextName() + " started."));
	}

	/** Opens (or reopens) the trade GUI for one side without cancelling the trade. */
	public static void open(Session s, Side side) {
		if (s.closed) return;
		side.typing = false;
		side.reopening = true;
		try {
			TradeMenu.open(side.player, s, side, m -> side.menu = m);
		} finally {
			side.reopening = false;
		}
		refresh(s);
	}

	/** Called when a trade GUI is closed. */
	public static void onMenuClosed(Session s, Side side, TradeMenu menu) {
		if (s.closed || side.reopening || side.typing || side.menu != menu) return;
		cancel(s, side.name() + " closed the trade.", side.player);
	}

	/** Puts items from an inventory slot into the trade (the whole stack, or one item). */
	public static void addItem(Session s, Side side, int invSlot, boolean single) {
		if (s.closed) return;
		Inventory inv = side.player.getInventory();
		ItemStack stack = inv.getItem(invSlot);
		if (stack.isEmpty()) return;
		if (ModConfig.get().tradeRespectBlacklist && ItemUtil.blacklisted(stack)) {
			side.player.sendSystemMessage(Msg.err("This item can't be traded."));
			return;
		}
		ItemStack template = stack.copyWithCount(1);
		int want = single ? 1 : stack.getCount();
		int max = Math.max(1, template.getMaxStackSize());
		int moved = 0;
		// The escrow is written before the items leave the inventory
		for (Offer o : side.items) {
			if (moved >= want) break;
			if (o.count < max && ItemUtil.same(o.item, template)) {
				int n = Math.min(max - o.count, want - moved);
				Database.get().updateEscrowCount(o.escrowId, o.count + n);
				o.count += n;
				moved += n;
			}
		}
		while (moved < want && side.items.size() < MAX_ITEMS) {
			int n = Math.min(max, want - moved);
			long id = Database.get().insertEscrow(side.player.getUUID(), template, n);
			side.items.add(new Offer(id, template, n));
			moved += n;
		}
		if (moved == 0) {
			side.player.sendSystemMessage(Msg.err("Your side of the trade is full."));
			return;
		}
		stack.shrink(moved);
		if (stack.isEmpty()) inv.setItem(invSlot, ItemStack.EMPTY);
		inv.setChanged();
		changed(s);
	}

	/** Takes back items from one's own offer (the whole entry, or one item). */
	public static void removeItem(Session s, Side side, int index, boolean single) {
		if (s.closed || index < 0 || index >= side.items.size()) return;
		Offer o = side.items.get(index);
		int fit = Math.min(single ? 1 : o.count, ItemUtil.space(side.player, o.item));
		if (fit <= 0) {
			side.player.sendSystemMessage(Msg.err("Your inventory is full."));
			return;
		}
		Database.get().updateEscrowCount(o.escrowId, o.count - fit);
		o.count -= fit;
		if (o.count <= 0) side.items.remove(index);
		ItemUtil.give(side.player, o.item, fit);
		changed(s);
	}

	/** Asks the amount of money to offer in chat. */
	public static void askMoney(Session s, Side side) {
		if (s.closed) return;
		side.typing = true;
		Runnable back = () -> {
			if (!s.closed && sessions.get(side.player.getUUID()) == s) open(s, side);
		};
		ChatInput.request(side.player, "How much money do you want to offer? (balance: " + Eco.format(Eco.balance(side.player)) + ")",
				text -> {
					if (s.closed) {
						side.player.sendSystemMessage(Msg.err("The trade is no longer active."));
						return;
					}
					long v = text.equals("0") ? 0 : Eco.parse(text);
					if (v < 0) side.player.sendSystemMessage(Msg.err("Invalid amount."));
					else setMoney(s, side, v);
					back.run();
				}, back, back);
		changed(s); // stops a running countdown while the amount is being typed
	}

	public static void setMoney(Session s, Side side, long amount) {
		if (s.closed || amount < 0 || amount == side.money) return;
		long balance = Eco.balance(side.player);
		if (amount > balance) {
			side.player.sendSystemMessage(Msg.err("You only have " + Eco.format(balance) + "."));
			return;
		}
		side.money = amount;
		changed(s);
	}

	public static void toggleReady(Session s, Side side) {
		if (s.closed) return;
		if (!side.ready) {
			if (side.money > 0 && !Eco.has(side.player, side.money)) {
				side.player.sendSystemMessage(Msg.err("You don't have " + Eco.format(side.money) + " anymore."));
				return;
			}
			Side other = s.other(side);
			if (side.items.isEmpty() && side.money == 0 && other.items.isEmpty() && other.money == 0) {
				side.player.sendSystemMessage(Msg.err("Both offers are empty."));
				return;
			}
		}
		side.ready = !side.ready;
		if (s.a.ready && s.b.ready) {
			s.countdown = Math.max(0, ModConfig.get().tradeCountdownSeconds);
			if (s.countdown == 0) {
				complete(s);
				return;
			}
		} else {
			s.countdown = -1;
		}
		refresh(s);
	}

	/** Any change to an offer resets both confirmations. */
	private static void changed(Session s) {
		s.a.ready = false;
		s.b.ready = false;
		s.countdown = -1;
		refresh(s);
	}

	private static void refresh(Session s) {
		for (Side side : List.of(s.a, s.b)) {
			if (side.menu != null && side.player.containerMenu == side.menu) side.menu.redraw();
		}
	}

	// ---------------------------------------------------------------- completion / cancellation

	private static void complete(Session s) {
		if (s.closed) return;
		Side a = s.a, b = s.b;
		Eco.Result ra = Eco.withdraw(a.player, a.money);
		if (!ra.success()) {
			abort(s, a.name() + " doesn't have enough money anymore.");
			return;
		}
		Eco.Result rb = Eco.withdraw(b.player, b.money);
		if (!rb.success()) {
			Eco.deposit(a.player.getUUID(), a.name(), a.money, "Trade refund");
			abort(s, b.name() + " doesn't have enough money anymore.");
			return;
		}
		close(s);
		String gaveA = summary(a), gaveB = summary(b);
		logTrade(a, b);
		logTrade(b, a);
		Eco.deposit(b.player.getUUID(), b.name(), a.money, "Trade with " + a.name());
		Eco.deposit(a.player.getUUID(), a.name(), b.money, "Trade with " + b.name());
		closeMenu(a, null);
		closeMenu(b, null);
		deliver(a, b.player, "Trade with " + a.name());
		deliver(b, a.player, "Trade with " + b.name());
		a.player.sendSystemMessage(Msg.ok("Trade with " + b.name() + " completed: you received " + gaveB + " and gave " + gaveA + "."));
		b.player.sendSystemMessage(Msg.ok("Trade with " + a.name() + " completed: you received " + gaveA + " and gave " + gaveB + "."));
	}

	/** The trade can't be completed now: confirmations are reset but the trade stays open. */
	private static void abort(Session s, String reason) {
		s.a.player.sendSystemMessage(Msg.err(reason));
		s.b.player.sendSystemMessage(Msg.err(reason));
		changed(s);
	}

	/** Cancels the trade and gives every item back to its owner. */
	public static void cancel(Session s, String reason, ServerPlayer closing) {
		if (s.closed) return;
		close(s);
		for (Side side : List.of(s.a, s.b)) {
			deliver(side, side.player, RETURN_SOURCE);
			if (side.player != closing) closeMenu(side, closing);
			side.player.sendSystemMessage(Msg.err("Trade cancelled: " + reason));
		}
	}

	private static void close(Session s) {
		s.closed = true;
		s.countdown = -1;
		sessions.remove(s.a.player.getUUID(), s);
		sessions.remove(s.b.player.getUUID(), s);
		for (Side side : List.of(s.a, s.b)) {
			if (side.typing) ChatInput.cancel(side.player.getUUID());
		}
	}

	private static void closeMenu(Side side, ServerPlayer closing) {
		if (side.player == closing) return;
		if (side.menu != null && side.player.containerMenu == side.menu) side.player.closeContainer();
	}

	/** Gives the side's offered items to {@code to}; whatever doesn't fit (or an offline player) goes to the collection box. */
	private static void deliver(Side from, ServerPlayer to, String source) {
		boolean canReceive = !to.hasDisconnected() && !to.isRemoved() && !to.isDeadOrDying();
		for (Offer o : from.items) {
			Database.get().updateEscrowCount(o.escrowId, 0);
			if (canReceive) Mailbox.giveOrStore(to, o.item, o.count, source);
			else Mailbox.store(to.getUUID(), o.item, o.count, source);
		}
		from.items.clear();
	}

	private static void logTrade(Side from, Side to) {
		Database db = Database.get();
		UUID a = from.player.getUUID(), b = to.player.getUUID();
		if (from.money > 0) db.log("TRADE_MONEY", a, from.name(), b, to.name(), null, 0, from.money);
		for (Offer o : from.items) db.log("TRADE_ITEM", a, from.name(), b, to.name(), ItemUtil.id(o.item), o.count, 0);
	}

	private static String summary(Side side) {
		List<String> parts = new ArrayList<>();
		if (side.money > 0) parts.add(Eco.format(side.money));
		int n = side.items.stream().mapToInt(o -> o.count).sum();
		if (n > 0) parts.add(n + (n == 1 ? " item" : " items"));
		return parts.isEmpty() ? "nothing" : String.join(" + ", parts);
	}

	// ---------------------------------------------------------------- lifecycle

	/** Called once per second: request expiry and countdown. */
	public static void tick() {
		if (!requests.isEmpty()) {
			long now = System.currentTimeMillis();
			requests.values().removeIf(r -> {
				if (r.expiresAt() > now) return false;
				ServerPlayer from = Mailbox.online(r.from());
				if (from != null) from.sendSystemMessage(Msg.info("Your trade request has expired."));
				return true;
			});
		}
		if (sessions.isEmpty()) return;
		Set<Session> unique = new LinkedHashSet<>(sessions.values());
		for (Session s : unique) {
			if (s.closed) continue;
			// Safety net: a player who died/respawned (new player object) or lost the GUI some other way
			Side gone = null;
			for (Side side : List.of(s.a, s.b)) {
				if (side.player.isRemoved() || side.player.hasDisconnected()
						|| (!side.typing && side.menu != null && side.player.containerMenu != side.menu)) gone = side;
			}
			if (gone != null) {
				cancel(s, gone.name() + " is no longer in the trade.", null);
				continue;
			}
			if (s.countdown < 0) continue;
			try {
				if (--s.countdown <= 0) complete(s);
				else refresh(s);
			} catch (Exception e) {
				EconomyMod.LOGGER.error("Error while completing a trade", e);
				cancel(s, "an error occurred.", null);
			}
		}
	}

	public static void onDisconnect(ServerPlayer player) {
		Session s = sessions.get(player.getUUID());
		if (s != null) cancel(s, player.getPlainTextName() + " left the game.", null);
		requests.remove(player.getUUID());
		requests.values().removeIf(r -> r.to().equals(player.getUUID()));
	}

	/** Server stopping: every open trade is cancelled and the items given back. */
	public static void cancelAll() {
		for (Session s : new LinkedHashSet<>(sessions.values())) cancel(s, "the server is stopping.", null);
		requests.clear();
	}

	/** Server start: returns items left in escrow by a crash. */
	public static void recover() {
		int n = Database.get().recoverEscrow("Returned from an interrupted trade");
		if (n > 0) EconomyMod.LOGGER.warn("Returned {} trade escrow entries to the collection boxes", n);
	}
}
