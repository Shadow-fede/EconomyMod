package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

/** Offerta di un negozio giocatore: vende {@code amount} oggetti a {@code price}, prelevandoli dalla scorta. */
public final class ShopListing {
	public final long id;
	public final long shopId;
	/** Oggetto venduto (quantità 1, con tutti i componenti). */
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

	/** Lotti disponibili. */
	public long lots() {
		return amount <= 0 ? 0 : stock / amount;
	}
}
