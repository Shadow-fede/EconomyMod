package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Oggetti in attesa di essere ritirati (aste vinte/scadute, scorte dei negozi, inventario pieno). */
public final class CollectionEntry {
	public final long id;
	public final UUID owner;
	public final ItemStack item;
	public int count;
	public final String source;
	public final long created;

	public CollectionEntry(long id, UUID owner, ItemStack item, int count, String source, long created) {
		this.id = id;
		this.owner = owner;
		this.item = item;
		this.count = count;
		this.source = source;
		this.created = created;
	}
}
