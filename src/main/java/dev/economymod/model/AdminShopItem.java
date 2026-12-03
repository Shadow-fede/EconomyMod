package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

/**
 * Oggetto di un negozio globale. {@code buyPrice} = prezzo pagato dal giocatore per comprare un lotto,
 * {@code sellPrice} = importo ricevuto dal giocatore vendendo un lotto. 0 = operazione disattivata.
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
