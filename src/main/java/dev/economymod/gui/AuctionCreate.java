package dev.economymod.gui;

import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.service.AuctionService;
import dev.economymod.util.Msg;
import dev.economymod.util.Perms;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Creazione di un'asta tramite l'editor: si sceglie l'oggetto dall'inventario, la quantità,
 * il prezzo di partenza e la durata.
 */
public final class AuctionCreate {
	private AuctionCreate() {}

	public static void open(ServerPlayer player) {
		open(player, ItemStack.EMPTY, 0);
	}

	/** Apre l'editor, eventualmente con un oggetto già selezionato (es. quello in mano). */
	public static void open(ServerPlayer player, ItemStack preselected, int quantity) {
		ModConfig c = ModConfig.get();
		if (!Perms.check(player, Perms.AUCTION_SELL, c.auctionSellPermissionLevel)) {
			player.sendSystemMessage(Msg.err("You can't create auctions."));
			return;
		}
		String err = AuctionService.canCreate(player);
		if (err != null) {
			player.sendSystemMessage(Msg.err(err));
			return;
		}
		OfferEditorMenu.State st = new OfferEditorMenu.State();
		st.title = "New auction";
		st.itemSelectable = true;
		st.quantityFromInventory = true;
		st.quantityLabel = "Quantity";
		st.maxQuantity = Math.max(1, c.auctionMaxQuantity);
		if (!preselected.isEmpty()) {
			st.item = preselected.copyWithCount(1);
			st.quantity = Math.max(1, quantity);
		}
		st.prices.add(new OfferEditorMenu.Price("Starting price",
				Math.max(Eco.parseOr(c.auctionMinStartPrice, 1), Eco.unit()), false));
		List<Integer> durations = new ArrayList<>();
		for (int m : c.auctionDurationsMinutes) {
			if (m >= c.auctionMinDurationMinutes && m <= c.auctionMaxDurationMinutes) durations.add(m);
		}
		if (durations.isEmpty()) durations.add(Math.max(c.auctionMinDurationMinutes, 1));
		st.durations = durations;
		st.durationIndex = Math.min(durations.size() - 1, durations.indexOf(1440) >= 0 ? durations.indexOf(1440) : durations.size() / 2);
		st.confirmLabel = "Start auction";
		long fee = Eco.parseOr(c.auctionListingFee, 0);
		if (fee > 0) st.confirmLabel += " (fee " + Eco.format(fee) + ")";
		st.onConfirm = state -> {
			var a = AuctionService.create(player, state.item, state.quantity, state.prices.getFirst().value,
					state.durationMinutes() * 60_000L);
			if (a != null) AuctionMenu.open(player, a.id);
			return a != null;
		};
		st.onCancel = p -> AuctionHouseMenu.open(p, AuctionHouseMenu.Filter.ALL, AuctionService.Sort.ENDING, 0);
		OfferEditorMenu.open(player, st);
	}
}
