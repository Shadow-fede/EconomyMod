package dev.economymod.gui;

import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.model.Auction;
import dev.economymod.service.AuctionService;
import dev.economymod.service.Mailbox;
import dev.economymod.util.Perms;
import dev.economymod.util.TimeUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Auction house: active auctions with filters and sorting; time left refreshes every second. */
public final class AuctionHouseMenu extends PagedMenu<Auction> {
	public enum Filter {
		ALL("All auctions"), MINE("My auctions"), BIDS("My bids");

		final String label;

		Filter(String label) {
			this.label = label;
		}

		Filter next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	private Filter filter;
	private AuctionService.Sort sort;

	private AuctionHouseMenu(int id, ServerPlayer player, Filter filter, AuctionService.Sort sort, int page) {
		super(id, player, page);
		this.filter = filter;
		this.sort = sort;
	}

	public static void open(ServerPlayer player, Filter filter, AuctionService.Sort sort, int page) {
		BaseMenu.open(player, Component.literal("Auction house"), id -> new AuctionHouseMenu(id, player, filter, sort, page));
	}

	@Override
	protected List<Auction> entries() {
		return switch (filter) {
			case ALL -> AuctionService.list(sort, null);
			case MINE -> AuctionService.list(sort, player.getUUID());
			case BIDS -> AuctionService.list(sort, null).stream().filter(a -> player.getUUID().equals(a.bidder)).toList();
		};
	}

	@Override
	protected String emptyText() {
		return filter == Filter.ALL ? "No active auctions" : "No auctions";
	}

	/** Description lines of an auction (also used by the detail GUI). */
	static List<Component> describe(Auction a, ServerPlayer viewer) {
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line("Auction #" + a.id + " - seller: " + a.sellerName, ChatFormatting.GRAY));
		lore.add(Icons.line("Quantity: " + a.quantity, ChatFormatting.GRAY));
		if (a.hasBids()) {
			lore.add(Icons.line("Current bid: " + Eco.format(a.currentBid), ChatFormatting.GOLD));
			lore.add(Icons.line("Highest bidder: " + a.bidderName + " (" + a.bids + (a.bids == 1 ? " bid)" : " bids)"),
					viewer.getUUID().equals(a.bidder) ? ChatFormatting.GREEN : ChatFormatting.GRAY));
		} else {
			lore.add(Icons.line("Starting price: " + Eco.format(a.startPrice), ChatFormatting.GOLD));
			lore.add(Icons.line("No bids yet", ChatFormatting.GRAY));
		}
		lore.add(Icons.line("Minimum bid: " + Eco.format(AuctionService.minNextBid(a)), ChatFormatting.YELLOW));
		long left = a.remaining();
		lore.add(Icons.line("Ends in: " + TimeUtil.format(left), left < 60_000 ? ChatFormatting.RED : ChatFormatting.AQUA));
		return lore;
	}

	@Override
	protected ItemStack icon(Auction a) {
		List<Component> lore = describe(a, player);
		lore.add(Component.empty());
		lore.add(Icons.line("Click for details and bidding", ChatFormatting.YELLOW));
		ItemStack s = Icons.withLore(a.item, a.quantity, lore);
		return player.getUUID().equals(a.bidder) ? Icons.glow(s) : s;
	}

	@Override
	protected void onEntryClick(Auction a, Click click) {
		AuctionMenu.open(player, a.id, filter, sort);
	}

	@Override
	protected void drawControls() {
		set(46, Icons.of(Items.HOPPER, "Filter: " + filter.label, ChatFormatting.AQUA,
				Icons.line("Click to change", ChatFormatting.GRAY)), c -> {
			filter = filter.next();
			page = 0;
		});
		set(47, Icons.of(Items.COMPARATOR, "Sort: " + sort.label, ChatFormatting.AQUA,
				Icons.line("Click to change", ChatFormatting.GRAY)), c -> {
			sort = sort.next();
			page = 0;
		});
		set(48, Icons.back(), c -> MarketMenu.open(player));
		set(49, Icons.of(Items.SUNFLOWER, "Balance: " + Eco.format(Eco.balance(player)), ChatFormatting.GOLD));
		if (Perms.check(player, Perms.AUCTION_SELL, ModConfig.get().auctionSellPermissionLevel)) {
			int mine = AuctionService.activeCount(player.getUUID());
			set(50, Icons.of(Items.ANVIL, "Create an auction", ChatFormatting.GREEN,
					Icons.line("Active auctions: " + mine + "/" + AuctionService.limit(player), ChatFormatting.GRAY)), c -> AuctionCreate.open(player));
		}
		int pending = Mailbox.count(player.getUUID());
		set(51, Icons.of(Items.CHEST, "Collection box" + (pending > 0 ? " (" + pending + ")" : ""),
				pending > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY), c -> CollectionMenu.open(player, 0));
	}

	@Override
	protected void onSecond() {
		redraw(); // refresh time left and ended auctions
	}
}
