package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.model.Auction;
import dev.economymod.service.AuctionService;
import dev.economymod.util.ChatInput;
import dev.economymod.util.Msg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/** Auction details: quick minimum bid, custom bid, cancellation. */
public final class AuctionMenu extends BaseMenu {
	private final long auctionId;
	private final AuctionHouseMenu.Filter filter;
	private final AuctionService.Sort sort;

	private AuctionMenu(int id, ServerPlayer player, long auctionId, AuctionHouseMenu.Filter filter, AuctionService.Sort sort) {
		super(id, player, 3);
		this.auctionId = auctionId;
		this.filter = filter;
		this.sort = sort;
	}

	public static void open(ServerPlayer player, long auctionId, AuctionHouseMenu.Filter filter, AuctionService.Sort sort) {
		Auction a = AuctionService.get(auctionId);
		if (a == null) {
			player.sendSystemMessage(Msg.err("Auction #" + auctionId + " is no longer active."));
			return;
		}
		BaseMenu.open(player, Component.literal("Auction #" + auctionId), id -> new AuctionMenu(id, player, auctionId, filter, sort));
	}

	public static void open(ServerPlayer player, long auctionId) {
		open(player, auctionId, AuctionHouseMenu.Filter.ALL, AuctionService.Sort.ENDING);
	}

	@Override
	protected void draw() {
		set(18, Icons.back(), c -> AuctionHouseMenu.open(player, filter, sort, 0));
		Auction a = AuctionService.get(auctionId);
		if (a == null) {
			set(13, Icons.of(Items.BARRIER, "Auction ended", ChatFormatting.RED));
			fill(0, 27);
			return;
		}
		set(13, Icons.withLore(a.item, a.quantity, AuctionHouseMenu.describe(a, player)));
		boolean own = a.seller.equals(player.getUUID());
		boolean leading = player.getUUID().equals(a.bidder);
		long min = AuctionService.minNextBid(a);

		if (!own && !leading) {
			set(11, Icons.of(Items.GOLD_NUGGET, "Bid " + Eco.format(min), ChatFormatting.GREEN,
					Icons.line("Minimum bid", ChatFormatting.GRAY),
					Icons.line("The money is held and refunded", ChatFormatting.DARK_GRAY),
					Icons.line("if someone outbids you.", ChatFormatting.DARK_GRAY)), c -> AuctionService.bid(player, a, min));
			set(15, Icons.of(Items.GOLD_INGOT, "Custom bid", ChatFormatting.GOLD,
					Icons.line("Type the amount in chat (min " + Eco.format(min) + ")", ChatFormatting.GRAY)), c ->
					ChatInput.request(player, "How much do you want to bid on auction #" + a.id + "? (minimum " + Eco.format(min) + ")", text -> {
						long v = Eco.parse(text);
						if (v <= 0) player.sendSystemMessage(Msg.err("Invalid amount."));
						else if (AuctionService.get(a.id) != null) AuctionService.bid(player, a, v);
						if (AuctionService.get(a.id) != null) open(player, a.id, filter, sort);
					}, () -> open(player, a.id, filter, sort)));
		} else if (leading) {
			set(11, Icons.of(Items.EMERALD, "You are the highest bidder!", ChatFormatting.GREEN,
					Icons.line("Your bid: " + Eco.format(a.currentBid), ChatFormatting.GRAY)));
		} else {
			set(11, Icons.of(Items.PAPER, "This is your auction", ChatFormatting.AQUA,
					Icons.line(a.hasBids() ? "Bids received: " + a.bids : "No bids yet", ChatFormatting.GRAY)));
		}
		boolean mod = AuctionService.isModerator(player);
		if ((own && !a.hasBids()) || mod) {
			set(26, Icons.of(Items.REDSTONE_BLOCK, "Cancel auction", ChatFormatting.RED,
					Icons.line(a.hasBids() ? "The bidder will be refunded" : "The items will go to your collection box", ChatFormatting.GRAY)),
					c -> ConfirmMenu.open(player, a.item.copyWithCount(1), "Cancel auction #" + a.id + "?", p -> {
						AuctionService.cancel(p, a);
						AuctionHouseMenu.open(p, filter, sort, 0);
					}, p -> open(p, a.id, filter, sort)));
		}
		fill(0, 27);
	}

	@Override
	protected void onSecond() {
		redraw();
	}
}
