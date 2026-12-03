package dev.economymod.gui;

import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.model.PlayerShop;
import dev.economymod.service.ShopService;
import dev.economymod.util.ChatInput;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** The player's own shops: create, open management, delete. */
public final class MyShopsMenu extends PagedMenu<PlayerShop> {
	private MyShopsMenu(int id, ServerPlayer player) {
		super(id, player, 0);
	}

	public static void open(ServerPlayer player) {
		BaseMenu.open(player, Component.literal("My shops"), id -> new MyShopsMenu(id, player));
	}

	@Override
	protected List<PlayerShop> entries() {
		return ShopService.byOwner(player.getUUID());
	}

	@Override
	protected String emptyText() {
		return "You don't have any shops yet";
	}

	@Override
	protected ItemStack icon(PlayerShop s) {
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line("Listings: " + s.listings.size() + "/" + ShopService.listingLimit(player), ChatFormatting.GRAY));
		long empty = s.listings.stream().filter(l -> l.lots() == 0).count();
		if (empty > 0) lore.add(Icons.line(empty + (empty == 1 ? " listing out of stock" : " listings out of stock"), ChatFormatting.RED));
		lore.add(Component.empty());
		lore.add(Icons.line("Click: manage", ChatFormatting.YELLOW));
		lore.add(Icons.line("Shift + right click: delete", ChatFormatting.RED));
		return Icons.of((s.icon != null ? s.icon : new ItemStack(Items.CHEST)).copyWithCount(1), s.name, ChatFormatting.AQUA, lore);
	}

	@Override
	protected void onEntryClick(PlayerShop s, Click click) {
		if (click == Click.SHIFT_RIGHT) {
			ConfirmMenu.open(player, new ItemStack(Items.CHEST), "Delete shop '" + s.name + "'? Its stock will be returned to you.",
					p -> {
						if (ShopService.get(s.id) != null) ShopService.delete(p, s);
						open(p);
					}, MyShopsMenu::open);
		} else {
			ShopManageMenu.open(player, s.id, 0);
		}
	}

	@Override
	protected void drawControls() {
		set(48, Icons.back(), c -> MarketMenu.open(player));
		int owned = ShopService.byOwner(player.getUUID()).size();
		int limit = ShopService.shopLimit(player);
		long cost = Eco.parseOr(ModConfig.get().shopCreationCost, 0);
		if (owned < limit) {
			set(49, Icons.of(Items.EMERALD, "Create a new shop", ChatFormatting.GREEN,
					Icons.line("Shops: " + owned + "/" + limit, ChatFormatting.GRAY),
					Icons.line("Cost: " + (cost > 0 ? Eco.format(cost) : "free"), ChatFormatting.GRAY),
					Icons.line("Click and type the name in chat", ChatFormatting.YELLOW)), c -> ChatInput.request(player,
					"Type the name of the new shop:", name -> {
						PlayerShop s = ShopService.create(player, name);
						if (s != null) ShopManageMenu.open(player, s.id, 0);
						else open(player);
					}, () -> open(player)));
		} else {
			set(49, Icons.of(Items.BARRIER, "Shop limit reached (" + owned + "/" + limit + ")", ChatFormatting.RED));
		}
		set(50, Icons.of(Items.CHEST, "All shops", ChatFormatting.AQUA), c -> PlayerShopsMenu.open(player, null, 0));
	}
}
