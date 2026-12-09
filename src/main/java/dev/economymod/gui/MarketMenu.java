package dev.economymod.gui;

import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.service.AuctionService;
import dev.economymod.service.Mailbox;
import dev.economymod.service.ShopService;
import dev.economymod.util.Perms;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/** Main menu (/market): access to every section. */
public final class MarketMenu extends BaseMenu {
	private MarketMenu(int id, ServerPlayer player) {
		super(id, player, 3);
	}

	public static void open(ServerPlayer player) {
		BaseMenu.open(player, Component.literal("Market"), id -> new MarketMenu(id, player));
	}

	@Override
	protected void draw() {
		ModConfig c = ModConfig.get();
		set(4, Icons.of(Items.SUNFLOWER, "Balance: " + Eco.format(Eco.balance(player)), ChatFormatting.GOLD));

		if (Perms.check(player, Perms.SHOP_USE, c.shopUsePermissionLevel)) {
			set(10, Icons.of(Items.CHEST, "Player shops", ChatFormatting.AQUA,
					Icons.line(ShopService.all().size() + " open shops", ChatFormatting.GRAY),
					Icons.line("Click to browse", ChatFormatting.YELLOW)), cl -> PlayerShopsMenu.open(player, null, 0));
		}
		if (Perms.check(player, Perms.SHOP_CREATE, c.shopCreatePermissionLevel)) {
			int owned = ShopService.byOwner(player.getUUID()).size();
			set(11, Icons.of(Items.BARREL, "My shops", ChatFormatting.AQUA,
					Icons.line(owned + "/" + ShopService.shopLimit(player) + " shops", ChatFormatting.GRAY),
					Icons.line("Create and manage your shops", ChatFormatting.YELLOW)), cl -> MyShopsMenu.open(player));
		}
		if (Perms.check(player, Perms.ADMINSHOP_USE, c.adminShopUsePermissionLevel)) {
			set(13, Icons.of(Items.EMERALD, "Server shop", ChatFormatting.GREEN,
					Icons.line("Buy from and sell to the server", ChatFormatting.GRAY),
					Icons.line("Click to open", ChatFormatting.YELLOW)), cl -> AdminShopsMenu.open(player, 0));
		}
		if (Perms.check(player, Perms.AUCTION_USE, c.auctionUsePermissionLevel)) {
			set(15, Icons.of(Items.GOLD_INGOT, "Auction house", ChatFormatting.GOLD,
					Icons.line(AuctionService.list(AuctionService.Sort.ENDING, null).size() + " active auctions", ChatFormatting.GRAY),
					Icons.line("Click to open", ChatFormatting.YELLOW)), cl -> AuctionHouseMenu.open(player, AuctionHouseMenu.Filter.ALL, AuctionService.Sort.ENDING, 0));
		}
		if (Perms.check(player, Perms.AUCTION_SELL, c.auctionSellPermissionLevel)) {
			set(16, Icons.of(Items.ANVIL, "Create an auction", ChatFormatting.GOLD,
					Icons.line("Auction an item from your inventory", ChatFormatting.GRAY)), cl -> AuctionCreate.open(player));
		}
		if (Perms.check(player, Perms.TRADE, c.tradePermissionLevel)) {
			set(20, Icons.of(Items.EMERALD_BLOCK, "Trade with a player", ChatFormatting.GREEN,
					Icons.line("Exchange items and money safely", ChatFormatting.GRAY),
					Icons.line("Click to choose a player", ChatFormatting.YELLOW)), cl -> TradePlayersMenu.open(player, 0));
		}
		int pending = Mailbox.count(player.getUUID());
		set(22, Icons.of(Items.HOPPER, "Collection box" + (pending > 0 ? " (" + pending + ")" : ""),
				pending > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY,
				Icons.line("Won auctions, returned items, stock", ChatFormatting.GRAY)), cl -> CollectionMenu.open(player, 0));
		fill(0, 27);
	}
}
