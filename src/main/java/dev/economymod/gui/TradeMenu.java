package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.service.TradeService;
import dev.economymod.service.TradeService.Offer;
import dev.economymod.service.TradeService.Session;
import dev.economymod.service.TradeService.Side;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Trade GUI (6 rows). Left: your offer (4×5 slots), right: the other player's offer.
 * Bottom bar: cancel, your money, your confirmation, status, their confirmation, their money, help.
 */
public final class TradeMenu extends BaseMenu {
	private static final int CANCEL = 45, MY_MONEY = 46, MY_READY = 47, STATUS = 49, THEIR_READY = 51, THEIR_MONEY = 52, HELP = 53;

	private final Session session;
	private final Side side;

	private TradeMenu(int id, ServerPlayer player, Session session, Side side) {
		super(id, player, 6);
		this.session = session;
		this.side = side;
	}

	/** Use {@link TradeService#open} instead: it keeps the trade alive while the GUI is reopened. */
	public static void open(ServerPlayer player, Session session, Side side, Consumer<TradeMenu> onCreated) {
		Side other = session.other(side);
		BaseMenu.open(player, Component.literal("Trade with " + other.name()), id -> {
			TradeMenu m = new TradeMenu(id, player, session, side);
			onCreated.accept(m);
			return m;
		});
	}

	/** Chest slot of the i-th item of an offer: 4 columns × 5 rows, on the left (mine) or right (theirs). */
	private static int slot(int index, boolean mine) {
		return (index / 4) * 9 + (index % 4) + (mine ? 0 : 5);
	}

	@Override
	protected void draw() {
		if (!session.active()) return;
		Side other = session.other(side);

		for (int i = 0; i < side.items.size(); i++) {
			Offer o = side.items.get(i);
			int index = i;
			set(slot(i, true), Icons.withLore(o.item, o.count, List.of(
					Icons.line("Your offer: " + o.count + "x", ChatFormatting.GRAY),
					Icons.line("Left-click: take back", ChatFormatting.YELLOW),
					Icons.line("Right-click: take back 1", ChatFormatting.YELLOW))),
					c -> TradeService.removeItem(session, side, index, c.right()));
		}
		for (int i = 0; i < other.items.size(); i++) {
			Offer o = other.items.get(i);
			set(slot(i, false), Icons.withLore(o.item, o.count, List.of(
					Icons.line(other.name() + "'s offer: " + o.count + "x", ChatFormatting.GRAY))));
		}
		// Divider between the two offers
		for (int r = 0; r < 5; r++) set(r * 9 + 4, Icons.of(Items.IRON_BARS, " ", ChatFormatting.DARK_GRAY));
		// Empty slots on my side are left blank (clicking the inventory fills them); theirs get a light pane
		for (int i = other.items.size(); i < TradeService.MAX_ITEMS; i++) {
			set(slot(i, false), Icons.of(new ItemStack(Items.STAINED_GLASS_PANE.lightGray()), other.name() + "'s offer",
					ChatFormatting.GRAY, List.of()));
		}

		set(CANCEL, Icons.of(Items.BARRIER, "Cancel trade", ChatFormatting.RED,
				Icons.line("All items are given back", ChatFormatting.GRAY)), c -> TradeService.cancel(player));

		List<Component> moneyLore = new ArrayList<>();
		moneyLore.add(Icons.line("Your balance: " + Eco.format(Eco.balance(player)), ChatFormatting.GRAY));
		moneyLore.add(Icons.line("Left-click: type the amount", ChatFormatting.YELLOW));
		if (side.money > 0) moneyLore.add(Icons.line("Right-click: remove the money", ChatFormatting.YELLOW));
		set(MY_MONEY, Icons.glowIf(Icons.of(new ItemStack(Items.GOLD_INGOT), "Your money: " + Eco.format(side.money),
				ChatFormatting.GOLD, moneyLore), side.money > 0), c -> {
			if (c.right()) TradeService.setMoney(session, side, 0);
			else TradeService.askMoney(session, side);
		});

		set(MY_READY, side.ready
				? Icons.glow(Icons.of(Items.DYE.lime(), "You are ready", ChatFormatting.GREEN,
						Icons.line("Click to cancel your confirmation", ChatFormatting.GRAY)))
				: Icons.of(Items.DYE.gray(), "Click when ready", ChatFormatting.YELLOW,
						Icons.line("The trade happens when both", ChatFormatting.GRAY),
						Icons.line("players are ready", ChatFormatting.GRAY)),
				c -> TradeService.toggleReady(session, side));

		set(STATUS, status(other));

		set(THEIR_READY, other.ready
				? Icons.glow(Icons.of(Items.DYE.lime(), other.name() + " is ready", ChatFormatting.GREEN))
				: Icons.of(Items.DYE.gray(), other.name() + " is not ready", ChatFormatting.GRAY));
		set(THEIR_MONEY, Icons.glowIf(Icons.of(new ItemStack(Items.GOLD_INGOT), other.name() + "'s money: " + Eco.format(other.money),
				ChatFormatting.GOLD, List.of()), other.money > 0));

		set(HELP, Icons.of(Items.BOOK, "How it works", ChatFormatting.AQUA,
				Icons.line("Click an item in your inventory to offer it", ChatFormatting.GRAY),
				Icons.line("(right-click: one item at a time)", ChatFormatting.GRAY),
				Icons.line("Click your offered items to take them back", ChatFormatting.GRAY),
				Icons.line("Any change resets both confirmations", ChatFormatting.GRAY),
				Icons.line("Closing this window cancels the trade", ChatFormatting.GRAY)));
		fill(45, 54);
	}

	private ItemStack status(Side other) {
		if (other.typing) {
			return Icons.of(Items.WRITABLE_BOOK, other.name() + " is typing an amount...", ChatFormatting.YELLOW);
		}
		if (session.countdown > 0) {
			return Icons.glow(Icons.withLore(Icons.of(Items.CLOCK, "Trading in " + session.countdown + "...", ChatFormatting.GREEN),
					session.countdown, List.of(Icons.line("Any change stops the countdown", ChatFormatting.GRAY))));
		}
		String text = side.ready ? "Waiting for " + other.name() : other.ready ? other.name() + " is waiting for you" : "Prepare your offer";
		return Icons.of(Items.CLOCK, text, ChatFormatting.WHITE,
				Icons.line("You give: " + describe(side), ChatFormatting.GRAY),
				Icons.line("You get: " + describe(other), ChatFormatting.GRAY));
	}

	private static String describe(Side s) {
		int n = s.items.stream().mapToInt(o -> o.count).sum();
		String items = n + (n == 1 ? " item" : " items");
		return s.money > 0 ? items + " + " + Eco.format(s.money) : items;
	}

	@Override
	protected void onInventoryClick(int inventorySlot, ItemStack stack, Click click) {
		if (stack.isEmpty() || !(click.left() || click.right())) return;
		TradeService.addItem(session, side, inventorySlot, click.right());
	}

	@Override
	public void removed(Player p) {
		super.removed(p);
		TradeService.onMenuClosed(session, side, this);
	}
}
