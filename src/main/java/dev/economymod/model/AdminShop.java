package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Negozio globale del server (scorte infinite), gestito dagli admin. */
public final class AdminShop {
	/** Identificativo usato nei comandi (minuscolo). */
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
