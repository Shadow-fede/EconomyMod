package dev.economymod.service;

import dev.economymod.economy.Eco;
import dev.economymod.model.CollectionEntry;
import dev.economymod.storage.Database;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * "Collection box": holds items that cannot be delivered right away
 * (won or expired auctions, stock of deleted shops, full inventory). Persisted in the database.
 */
public final class Mailbox {
	private Mailbox() {}

	/** Stores items in a player's collection box (works for offline players too). */
	public static void store(UUID owner, ItemStack template, long count, String source) {
		long left = count;
		while (left > 0) {
			int n = (int) Math.min(left, Integer.MAX_VALUE / 2);
			Database.get().insertCollection(owner, template, n, source);
			left -= n;
		}
		ServerPlayer online = online(owner);
		if (online != null) notifyPending(online);
	}

	/** Gives the items to the player; whatever doesn't fit goes to the collection box. */
	public static void giveOrStore(ServerPlayer player, ItemStack template, long count, String source) {
		int left = ItemUtil.give(player, template, count);
		if (left > 0) {
			Database.get().insertCollection(player.getUUID(), template, left, source);
			player.sendSystemMessage(Msg.info("Inventory full: " + left + " items were sent to your ")
					.copy().append(Msg.button("Collection box", ChatFormatting.AQUA, "/collect", "Open your collection box")));
		}
	}

	public static List<CollectionEntry> entries(UUID owner) {
		return Database.get().collection(owner);
	}

	public static int count(UUID owner) {
		return Database.get().collectionCount(owner);
	}

	/** Claims an entry: delivers as much as fits in the inventory. Returns the number of items delivered. */
	public static int claim(ServerPlayer player, CollectionEntry entry) {
		if (!entry.owner.equals(player.getUUID()) || entry.item.isEmpty()) return 0;
		int left = ItemUtil.give(player, entry.item, entry.count);
		int given = entry.count - left;
		if (given > 0) {
			entry.count = left;
			Database.get().updateCollectionCount(entry.id, left);
		}
		return given;
	}

	public static void notifyPending(ServerPlayer player) {
		int n = count(player.getUUID());
		if (n > 0) {
			player.sendSystemMessage(Msg.info("You have " + n + (n == 1 ? " entry" : " entries") + " to collect. ")
					.copy().append(Msg.button("Collect", ChatFormatting.AQUA, "/collect", "Open your collection box")));
		}
	}

	static ServerPlayer online(UUID id) {
		return Eco.server() == null ? null : Eco.server().getPlayerList().getPlayer(id);
	}
}
