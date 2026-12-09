package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

/** Player shop listing: sells {@code amount} items for {@code price}, taking them from stock. */
public final class ShopListing {
	public final long id;
	public final long shopId;
	/** Item sold (count 1, with all its components). */
	public final ItemStack item;
	public int amount;
	public long price;
	public long stock;
	public int position;

	public ShopListing(long id, long shopId, ItemStack item, int amount, long price, long stock, int position) {
		this.id = id;
		this.shopId = shopId;
		this.item = item;
		this.amount = amount;
		this.price = price;
		this.stock = stock;
		this.position = position;
	}

	/** Available lots. */
	public long lots() {
		return amount <= 0 ? 0 : stock / amount;
	}
}
