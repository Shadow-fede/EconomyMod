package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Negozio creato da un giocatore. Le offerte sono ordinate per posizione. */
public final class PlayerShop {
	public final long id;
	public final UUID owner;
	public String ownerName;
	public String name;
	/** Icona nella GUI (null = baule). */
	public ItemStack icon;
	public final long created;
	public final List<ShopListing> listings = new ArrayList<>();

	public PlayerShop(long id, UUID owner, String ownerName, String name, ItemStack icon, long created) {
		this.id = id;
		this.owner = owner;
		this.ownerName = ownerName;
		this.name = name;
		this.icon = icon;
		this.created = created;
	}

	public ShopListing listing(long listingId) {
		for (ShopListing l : listings) if (l.id == listingId) return l;
		return null;
	}
}
