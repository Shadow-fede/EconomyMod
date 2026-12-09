package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

/**
 * Item of a server shop. {@code buyPrice} = price paid by the player to buy one lot,
 * {@code sellPrice} = amount the player receives for selling one lot. 0 = disabled.
 */
public final class AdminShopItem {
	public final long id;
	public final String shopId;
	public final ItemStack item;
	public int amount;
	public long buyPrice;
	public long sellPrice;
	public int position;

	public AdminShopItem(long id, String shopId, ItemStack item, int amount, long buyPrice, long sellPrice, int position) {
		this.id = id;
		this.shopId = shopId;
		this.item = item;
		this.amount = amount;
		this.buyPrice = buyPrice;
		this.sellPrice = sellPrice;
		this.position = position;
	}
}
