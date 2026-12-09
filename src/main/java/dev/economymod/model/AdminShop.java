package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Global server shop (infinite stock), managed by admins. */
public final class AdminShop {
	/** Identifier used in commands (lowercase). */
	public final String id;
	public String displayName;
	public ItemStack icon;
	public int position;
	public final List<AdminShopItem> items = new ArrayList<>();

	public AdminShop(String id, String displayName, ItemStack icon, int position) {
		this.id = id;
		this.displayName = displayName;
		this.icon = icon;
		this.position = position;
	}

	public AdminShopItem item(long itemId) {
		for (AdminShopItem i : items) if (i.id == itemId) return i;
		return null;
	}
}
