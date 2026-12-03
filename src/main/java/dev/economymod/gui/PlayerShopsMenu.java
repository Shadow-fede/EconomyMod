package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.model.PlayerShop;
import dev.economymod.model.ShopListing;
import dev.economymod.service.ShopService;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** List of player shops (optionally filtered by owner). */
public final class PlayerShopsMenu extends PagedMenu<PlayerShop> {
	private final String ownerFilter;

	private PlayerShopsMenu(int id, ServerPlayer player, String ownerFilter, int page) {
		super(id, player, page);
		this.ownerFilter = ownerFilter;
	}

	public static void open(ServerPlayer player, String ownerFilter, int page) {
		String title = ownerFilter == null ? "Player shops" : ownerFilter + "'s shops";
		BaseMenu.open(player, Component.literal(title), id -> new PlayerShopsMenu(id, player, ownerFilter, page));
	}

	@Override
	protected List<PlayerShop> entries() {
		List<PlayerShop> all = ownerFilter == null ? ShopService.all() : ShopService.byOwnerName(ownerFilter);
		// Shops with nothing for sale go last
		List<PlayerShop> sorted = new ArrayList<>(all);
		sorted.sort((a, b) -> Boolean.compare(!hasStock(a), !hasStock(b)));
		return sorted;
	}

	private static boolean hasStock(PlayerShop s) {
		for (ShopListing l : s.listings) if (l.lots() > 0) return true;
		return false;
	}

	@Override
	protected String emptyText() {
		return "No open shops";
	}

	@Override
	protected ItemStack icon(PlayerShop s) {
		ItemStack base = s.icon != null ? s.icon : new ItemStack(Items.CHEST);
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line("Owner: " + s.ownerName, ChatFormatting.GRAY));
		long available = s.listings.stream().filter(l -> l.lots() > 0).count();
		lore.add(Icons.line("Listings: " + s.listings.size() + " (" + available + " in stock)", ChatFormatting.GRAY));
		if (!s.listings.isEmpty()) {
			lore.add(Component.empty());
			int shown = 0;
			for (ShopListing l : s.listings) {
				if (l.lots() <= 0) continue;
				if (shown++ >= 5) {
					lore.add(Icons.line("…and more", ChatFormatting.DARK_GRAY));
					break;
				}
				lore.add(Icons.line(" " + l.amount + "x " + l.item.getHoverName().getString() + " - " + Eco.format(l.price), ChatFormatting.DARK_AQUA));
			}
		}
		lore.add(Component.empty());
		lore.add(Icons.line("Click to enter", ChatFormatting.YELLOW));
		if (ShopService.canManage(player, s)) lore.add(Icons.line("Shift + right click: manage", ChatFormatting.LIGHT_PURPLE));
		return Icons.of(base.copyWithCount(1), s.name, ChatFormatting.AQUA, lore);
	}

	@Override
	protected void onEntryClick(PlayerShop s, Click click) {
		if (click == Click.SHIFT_RIGHT && ShopService.canManage(player, s)) ShopManageMenu.open(player, s.id, 0);
		else ShopViewMenu.open(player, s.id, 0);
	}

	@Override
	protected void drawControls() {
		set(48, Icons.back(), c -> MarketMenu.open(player));
		set(50, Icons.of(Items.BARREL, "My shops", ChatFormatting.AQUA), c -> MyShopsMenu.open(player));
	}
}
