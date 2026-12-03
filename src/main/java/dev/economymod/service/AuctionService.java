package dev.economymod.service;

import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.model.Auction;
import dev.economymod.storage.Database;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import dev.economymod.util.Perms;
import dev.economymod.util.TimeUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * Auction house.
 * <ul>
 *     <li>on creation the items are taken from the inventory and held by the mod;</li>
 *     <li>every bid withdraws the money immediately; an outbid player is refunded right away;</li>
 *     <li>when it ends the winner gets the items in the collection box and the seller gets the money (minus tax);
 *     with no bids the items go back to the seller.</li>
 * </ul>
 */
public final class AuctionService {
	private AuctionService() {}

	public static final int AUCTIONS_CAP = 100;

	private static final Map<Long, Auction> active = new LinkedHashMap<>();

	public enum Sort {
		ENDING("Ending soon"), NEWEST("Newest"), PRICE_LOW("Lowest price"), PRICE_HIGH("Highest price");

		public final String label;

		Sort(String label) {
			this.label = label;
		}

		public Sort next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	public static void load() {
		active.clear();
		for (Auction a : Database.get().loadActiveAuctions()) {
			if (a.item.isEmpty()) {
				EconomyMod.LOGGER.warn("Auction {} has an item that is no longer valid: skipped", a.id);
				continue;
			}
			active.put(a.id, a);
		}
		EconomyMod.LOGGER.info("Loaded {} active auctions", active.size());
	}

	public static Auction get(long id) {
		return active.get(id);
	}

	public static boolean isActive(Auction a) {
		return active.get(a.id) == a && a.status == Auction.Status.ACTIVE;
	}

	public static List<Auction> list(Sort sort, UUID onlySeller) {
		List<Auction> list = new ArrayList<>();
		for (Auction a : active.values()) if (onlySeller == null || a.seller.equals(onlySeller)) list.add(a);
		Comparator<Auction> c = switch (sort) {
			case ENDING -> Comparator.comparingLong(a -> a.endsAt);
			case NEWEST -> Comparator.comparingLong((Auction a) -> a.created).reversed();
			case PRICE_LOW -> Comparator.comparingLong(AuctionService::displayPrice);
			case PRICE_HIGH -> Comparator.comparingLong(AuctionService::displayPrice).reversed();
		};
		list.sort(c);
		return list;
	}

	/** Auctions where the player is currently the highest bidder. */
	public static List<Auction> leading(UUID bidder) {
		return active.values().stream().filter(a -> bidder.equals(a.bidder)).toList();
	}

	public static long displayPrice(Auction a) {
		return a.hasBids() ? a.currentBid : a.startPrice;
	}

	public static int limit(ServerPlayer player) {
		ModConfig c = ModConfig.get();
		return Perms.limit(player, Perms.BYPASS_AUCTION_LIMIT, c.bypassPermissionLevel, Perms.MAX_AUCTIONS_OPTION,
				Perms.AUCTIONS_NODE_PREFIX, c.maxAuctionsPerPlayer, AUCTIONS_CAP);
	}

	public static int activeCount(UUID seller) {
		int n = 0;
		for (Auction a : active.values()) if (a.seller.equals(seller)) n++;
		return n;
	}

	public static boolean isModerator(ServerPlayer player) {
		return Perms.check(player, Perms.AUCTION_ADMIN, ModConfig.get().adminPermissionLevel);
	}

	/** Minimum amount accepted for the next bid. */
	public static long minNextBid(Auction a) {
		if (!a.hasBids()) return a.startPrice;
		ModConfig c = ModConfig.get();
		long pct = (long) Math.ceil(a.currentBid * Math.max(0, c.auctionMinBidIncrementPercent) / 100.0);
		long fixed = Eco.parseOr(c.auctionMinBidIncrement, Eco.unit());
		return a.currentBid + Math.max(1, Math.max(pct, fixed));
	}

	// ---------------------------------------------------------------- creation

	/** Checks before opening the creation GUI; returns an error or null. */
	public static String canCreate(ServerPlayer player) {
		int limit = limit(player);
		if (activeCount(player.getUUID()) >= limit) {
			return "You already have " + limit + (limit == 1 ? " active auction" : " active auctions") + " (limit reached).";
		}
		return null;
	}

	public static Auction create(ServerPlayer player, ItemStack template, int quantity, long startPrice, long durationMillis) {
		ModConfig c = ModConfig.get();
		String err = canCreate(player);
		if (err == null && (template.isEmpty() || quantity <= 0)) err = "Select an item to sell.";
		if (err == null && ItemUtil.blacklisted(template)) err = "This item can't be auctioned.";
		if (err == null && quantity > c.auctionMaxQuantity) err = "Maximum quantity per auction: " + c.auctionMaxQuantity + ".";
		long minPrice = Eco.parseOr(c.auctionMinStartPrice, 1);
		long maxPrice = Eco.parseOr(c.auctionMaxStartPrice, Long.MAX_VALUE / 4);
		if (err == null && (startPrice < Math.max(1, minPrice) || startPrice > maxPrice)) {
			err = "The starting price must be between " + Eco.format(Math.max(1, minPrice)) + " and " + Eco.format(maxPrice) + ".";
		}
		long minD = c.auctionMinDurationMinutes * 60_000L, maxD = c.auctionMaxDurationMinutes * 60_000L;
		if (err == null && (durationMillis < minD || durationMillis > maxD)) {
			err = "The duration must be between " + TimeUtil.format(minD) + " and " + TimeUtil.format(maxD) + ".";
		}
		if (err == null && ItemUtil.count(player, template) < quantity) err = "You don't have enough identical items.";
		if (err != null) {
			player.sendSystemMessage(Msg.err(err));
			return null;
		}
		long fee = Eco.parseOr(c.auctionListingFee, 0);
		if (fee > 0) {
			Eco.Result r = Eco.withdraw(player, fee);
			if (!r.success()) {
				player.sendSystemMessage(Msg.err("Listing fee: " + Eco.format(fee) + ". " + r.message().getString()));
				return null;
			}
		}
		ItemStack item = template.copyWithCount(1);
		int removed = ItemUtil.remove(player, item, quantity);
		if (removed < quantity) { // should never happen: checked above
			ItemUtil.give(player, item, removed);
			if (fee > 0) Eco.deposit(player.getUUID(), player.getPlainTextName(), fee, "auction fee refund");
			player.sendSystemMessage(Msg.err("You don't have enough identical items."));
			return null;
		}
		long now = System.currentTimeMillis();
		long id;
		try {
			id = Database.get().insertAuction(player.getUUID(), player.getPlainTextName(), item, quantity, startPrice, now, now + durationMillis);
		} catch (Database.DbException e) {
			EconomyMod.LOGGER.error("Auction creation failed", e);
			Mailbox.giveOrStore(player, item, quantity, "Auction not created");
			if (fee > 0) Eco.deposit(player.getUUID(), player.getPlainTextName(), fee, "auction fee refund");
			player.sendSystemMessage(Msg.err("Database error: auction cancelled, items returned."));
			return null;
		}
		Auction a = new Auction(id, player.getUUID(), player.getPlainTextName(), item, quantity, startPrice, 0, null, null, 0,
				now, now + durationMillis, Auction.Status.ACTIVE);
		active.put(id, a);
		Database.get().log("AUCTION_CREATE", player.getUUID(), player.getPlainTextName(), null, null, ItemUtil.id(item), quantity, startPrice);
		player.sendSystemMessage(Msg.ok("Auction #" + id + " created: " + ItemUtil.describe(item, quantity) + ", starting at "
				+ Eco.format(startPrice) + ", duration " + TimeUtil.format(durationMillis) + "."));
		if (c.auctionBroadcast) {
			Component msg = Msg.info(player.getPlainTextName() + " is auctioning " + ItemUtil.describe(item, quantity)
					+ " (starting at " + Eco.format(startPrice) + "). ").copy()
					.append(Msg.button("View", ChatFormatting.AQUA, "/ah view " + id, "Open auction #" + id));
			for (ServerPlayer p : player.level().getServer().getPlayerList().getPlayers()) {
				if (p != player) p.sendSystemMessage(msg);
			}
		}
		return a;
	}

	// ---------------------------------------------------------------- bids

	public static boolean bid(ServerPlayer player, Auction a, long amount) {
		if (!isActive(a) || a.remaining() <= 0) {
			player.sendSystemMessage(Msg.err("This auction has ended."));
			return false;
		}
		if (a.seller.equals(player.getUUID())) {
			player.sendSystemMessage(Msg.err("You can't bid on your own auction."));
			return false;
		}
		if (player.getUUID().equals(a.bidder)) {
			player.sendSystemMessage(Msg.err("You are already the highest bidder."));
			return false;
		}
		long min = minNextBid(a);
		if (amount < min) {
			player.sendSystemMessage(Msg.err("The minimum bid is " + Eco.format(min) + "."));
			return false;
		}
		Eco.Result r = Eco.withdraw(player, amount);
		if (!r.success()) {
			player.sendSystemMessage(Msg.err(r.message().getString()));
			return false;
		}
		UUID prevBidder = a.bidder;
		String prevName = a.bidderName;
		long prevBid = a.currentBid;
		long prevEnd = a.endsAt;

		a.currentBid = amount;
		a.bidder = player.getUUID();
		a.bidderName = player.getPlainTextName();
		a.bids++;
		int snipe = ModConfig.get().auctionAntiSnipeSeconds;
		boolean extended = false;
		if (snipe > 0 && a.remaining() < snipe * 1000L) {
			a.endsAt = System.currentTimeMillis() + snipe * 1000L;
			extended = true;
		}
		try {
			Database.get().updateAuction(a);
		} catch (Database.DbException e) {
			a.currentBid = prevBid;
			a.bidder = prevBidder;
			a.bidderName = prevName;
			a.bids--;
			a.endsAt = prevEnd;
			Eco.deposit(player.getUUID(), player.getPlainTextName(), amount, "bid refund");
			EconomyMod.LOGGER.error("Bid failed", e);
			player.sendSystemMessage(Msg.err("Database error: bid cancelled and refunded."));
			return false;
		}
		// Refund the outbid player
		if (prevBidder != null) {
			Eco.deposit(prevBidder, prevName, prevBid, "refund auction #" + a.id);
			ServerPlayer prev = Mailbox.online(prevBidder);
			if (prev != null) {
				prev.sendSystemMessage(Msg.info("You were outbid on auction #" + a.id + " (" + ItemUtil.describe(a.item, a.quantity)
						+ "): " + Eco.format(amount) + ". Your " + Eco.format(prevBid) + " have been refunded. ").copy()
						.append(Msg.button("Bid again", ChatFormatting.GOLD, "/ah view " + a.id, "Open the auction")));
			}
		}
		Database.get().log("AUCTION_BID", player.getUUID(), player.getPlainTextName(), a.seller, a.sellerName,
				ItemUtil.id(a.item), a.quantity, amount);
		player.sendSystemMessage(Msg.ok("Bid of " + Eco.format(amount) + " on auction #" + a.id + " placed."
				+ (extended ? " The auction was extended by " + snipe + "s." : "")));
		ServerPlayer seller = Mailbox.online(a.seller);
		if (seller != null) {
			seller.sendSystemMessage(Msg.info("New bid on your auction #" + a.id + ": " + Eco.format(amount)
					+ " by " + player.getPlainTextName() + "."));
		}
		return true;
	}

	// ---------------------------------------------------------------- cancellation and ending

	public static boolean cancel(ServerPlayer actor, Auction a) {
		if (!isActive(a)) {
			actor.sendSystemMessage(Msg.err("This auction is no longer active."));
			return false;
		}
		boolean mod = isModerator(actor);
		if (!a.seller.equals(actor.getUUID()) && !mod) {
			actor.sendSystemMessage(Msg.err("This is not your auction."));
			return false;
		}
		if (a.hasBids() && !mod) {
			actor.sendSystemMessage(Msg.err("You can't cancel an auction that already has bids."));
			return false;
		}
		a.status = Auction.Status.CANCELLED;
		Database.get().transaction(() -> {
			Database.get().updateAuction(a);
			Database.get().insertCollection(a.seller, a.item, a.quantity, "Auction #" + a.id + " cancelled");
		});
		active.remove(a.id);
		if (a.hasBids()) {
			Eco.deposit(a.bidder, a.bidderName, a.currentBid, "refund cancelled auction #" + a.id);
			ServerPlayer b = Mailbox.online(a.bidder);
			if (b != null) b.sendSystemMessage(Msg.info("Auction #" + a.id + " was cancelled: your " + Eco.format(a.currentBid) + " have been refunded."));
		}
		Database.get().log("AUCTION_CANCEL", actor.getUUID(), actor.getPlainTextName(), a.seller, a.sellerName,
				ItemUtil.id(a.item), a.quantity, 0);
		actor.sendSystemMessage(Msg.ok("Auction #" + a.id + " cancelled. The items are in /collect."));
		ServerPlayer seller = Mailbox.online(a.seller);
		if (seller != null) {
			if (seller != actor) seller.sendSystemMessage(Msg.info("Your auction #" + a.id + " was cancelled by a moderator."));
			Mailbox.notifyPending(seller);
		}
		return true;
	}

	/** Ends expired auctions (called every second). */
	public static void tick(MinecraftServer server) {
		if (active.isEmpty()) return;
		long now = System.currentTimeMillis();
		List<Auction> ended = new ArrayList<>();
		for (Auction a : active.values()) if (a.endsAt <= now) ended.add(a);
		for (Auction a : ended) {
			try {
				finish(a);
			} catch (Exception e) {
				EconomyMod.LOGGER.error("Error while ending auction {}", a.id, e);
			}
		}
	}

	private static void finish(Auction a) {
		String what = ItemUtil.describe(a.item, a.quantity);
		if (a.hasBids()) {
			a.status = Auction.Status.SOLD;
			Database.get().transaction(() -> {
				Database.get().updateAuction(a);
				Database.get().insertCollection(a.bidder, a.item, a.quantity, "Won auction #" + a.id);
			});
			active.remove(a.id);
			long tax = Eco.tax(a.currentBid, ModConfig.get().auctionTaxPercent);
			Eco.deposit(a.seller, a.sellerName, a.currentBid - tax, "auction #" + a.id + " sold");
			Database.get().log("AUCTION_SOLD", a.bidder, a.bidderName, a.seller, a.sellerName, ItemUtil.id(a.item), a.quantity, a.currentBid);
			ServerPlayer winner = Mailbox.online(a.bidder);
			if (winner != null) {
				winner.sendSystemMessage(Msg.ok("You won auction #" + a.id + ": " + what + " for " + Eco.format(a.currentBid) + "!"));
				Mailbox.notifyPending(winner);
			}
			ServerPlayer seller = Mailbox.online(a.seller);
			if (seller != null) {
				seller.sendSystemMessage(Msg.ok("Your auction #" + a.id + " (" + what + ") was won by " + a.bidderName
						+ " for " + Eco.format(a.currentBid) + ": +" + Eco.format(a.currentBid - tax)
						+ (tax > 0 ? " (tax " + Eco.format(tax) + ")" : "") + "."));
			}
		} else {
			a.status = Auction.Status.EXPIRED;
			Database.get().transaction(() -> {
				Database.get().updateAuction(a);
				Database.get().insertCollection(a.seller, a.item, a.quantity, "Auction #" + a.id + " expired with no bids");
			});
			active.remove(a.id);
			Database.get().log("AUCTION_EXPIRED", a.seller, a.sellerName, null, null, ItemUtil.id(a.item), a.quantity, 0);
			ServerPlayer seller = Mailbox.online(a.seller);
			if (seller != null) {
				seller.sendSystemMessage(Msg.info("Your auction #" + a.id + " (" + what + ") expired with no bids."));
				Mailbox.notifyPending(seller);
			}
		}
	}
}
