package dev.economymod.model;

import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Auction. The items are held by the mod; the highest bid has already been withdrawn from the bidder. */
public final class Auction {
	public enum Status { ACTIVE, SOLD, EXPIRED, CANCELLED }

	public final long id;
	public final UUID seller;
	public final String sellerName;
	public final ItemStack item;
	public final int quantity;
	public final long startPrice;
	public long currentBid;
	public UUID bidder;
	public String bidderName;
	public int bids;
	public final long created;
	public long endsAt;
	public Status status;

	public Auction(long id, UUID seller, String sellerName, ItemStack item, int quantity, long startPrice, long currentBid,
				   UUID bidder, String bidderName, int bids, long created, long endsAt, Status status) {
		this.id = id;
		this.seller = seller;
		this.sellerName = sellerName;
		this.item = item;
		this.quantity = quantity;
		this.startPrice = startPrice;
		this.currentBid = currentBid;
		this.bidder = bidder;
		this.bidderName = bidderName;
		this.bids = bids;
		this.created = created;
		this.endsAt = endsAt;
		this.status = status;
	}

	public boolean hasBids() {
		return bidder != null;
	}

	public long remaining() {
		return Math.max(0, endsAt - System.currentTimeMillis());
	}
}
