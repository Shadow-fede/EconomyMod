package dev.economymod.service;

import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.model.AdminShop;
import dev.economymod.model.AdminShopItem;
import dev.economymod.storage.Database;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import dev.economymod.util.Perms;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Global server shops: infinite stock, buy and sell prices set by admins. */
public final class AdminShopService {
	private AdminShopService() {}

	public static final int ITEMS_CAP = 225;

	private static final Map<String, AdminShop> shops = new LinkedHashMap<>();

	public static void load() {
		shops.clear();
		for (AdminShop s : Database.get().loadAdminShops()) shops.put(s.id, s);
		EconomyMod.LOGGER.info("Loaded {} server shops", shops.size());
	}

	public static List<AdminShop> all() {
		List<AdminShop> list = new ArrayList<>(shops.values());
		list.sort(Comparator.comparingInt((AdminShop s) -> s.position).thenComparing(s -> s.id));
		return list;
	}

	public static AdminShop get(String id) {
		return id == null ? null : shops.get(id.toLowerCase(Locale.ROOT));
	}

	public static boolean canManage(ServerPlayer player) {
		return Perms.check(player, Perms.ADMINSHOP_MANAGE, ModConfig.get().adminPermissionLevel);
	}

	// ---------------------------------------------------------------- shop management

	public static AdminShop create(String rawId, String displayName) {
		String id = rawId.toLowerCase(Locale.ROOT);
		if (!id.matches("[a-z0-9_\\-]{1,32}") || shops.containsKey(id)) return null;
		int pos = shops.values().stream().mapToInt(s -> s.position).max().orElse(-1) + 1;
		AdminShop s = new AdminShop(id, displayName == null || displayName.isBlank() ? rawId : displayName, null, pos);
		Database.get().insertAdminShop(s);
		shops.put(id, s);
		return s;
	}

	public static void delete(AdminShop s) {
		Database.get().deleteAdminShop(s.id);
		shops.remove(s.id);
	}

	public static void update(AdminShop s) {
		Database.get().updateAdminShop(s);
	}

	public static void move(AdminShop s, int direction) {
		List<AdminShop> list = all();
		int i = list.indexOf(s), j = i + direction;
		if (i < 0 || j < 0 || j >= list.size()) return;
		Collections.swap(list, i, j);
		Database.get().transaction(() -> {
			for (int k = 0; k < list.size(); k++) {
				list.get(k).position = k;
				Database.get().updateAdminShop(list.get(k));
			}
		});
	}

	// ---------------------------------------------------------------- items

	public static AdminShopItem addItem(AdminShop shop, ItemStack template, int amount, long buy, long sell) {
		if (shop.items.size() >= ITEMS_CAP) return null;
		int pos = shop.items.isEmpty() ? 0 : shop.items.getLast().position + 1;
		ItemStack item = template.copyWithCount(1);
		long id = Database.get().insertAdminItem(shop.id, item, amount, buy, sell, pos);
		AdminShopItem i = new AdminShopItem(id, shop.id, item, amount, buy, sell, pos);
		shop.items.add(i);
		return i;
	}

	/**
	 * Adds the item or, if the shop already sells the same item (same components) in the same lot size,
	 * updates its prices. Returns null if the shop is full.
	 */
	public static AdminShopItem upsertItem(AdminShop shop, ItemStack template, int amount, long buy, long sell) {
		for (AdminShopItem i : shop.items) {
			if (i.amount == amount && ItemUtil.same(i.item, template)) {
				i.buyPrice = buy;
				i.sellPrice = sell;
				updateItem(i);
				return i;
			}
		}
		return addItem(shop, template, amount, buy, sell);
	}

	public static void updateItem(AdminShopItem i) {
		Database.get().updateAdminItem(i);
	}

	public static void removeItem(AdminShop shop, AdminShopItem i) {
		Database.get().deleteAdminItem(i.id);
		shop.items.remove(i);
	}

	public static void moveItem(AdminShop shop, AdminShopItem item, int direction) {
		int i = shop.items.indexOf(item), j = i + direction;
		if (i < 0 || j < 0 || j >= shop.items.size()) return;
		Collections.swap(shop.items, i, j);
		Database.get().transaction(() -> {
			for (int k = 0; k < shop.items.size(); k++) {
				shop.items.get(k).position = k;
				Database.get().updateAdminItem(shop.items.get(k));
			}
		});
	}

	// ---------------------------------------------------------------- trading

	/** The player buys {@code lots} lots from the server. */
	public static boolean buy(ServerPlayer player, AdminShop shop, AdminShopItem i, long lots) {
		if (i.buyPrice <= 0) {
			player.sendSystemMessage(Msg.err("This item is not for sale."));
			return false;
		}
		if (lots <= 0) return false;
		long cost = Math.multiplyExact(i.buyPrice, lots);
		long items = Math.multiplyExact((long) i.amount, lots);
		Eco.Result r = Eco.withdraw(player, cost);
		if (!r.success()) {
			player.sendSystemMessage(Msg.err(r.message().getString()));
			return false;
		}
		Mailbox.giveOrStore(player, i.item, items, "Purchase from shop " + shop.displayName);
		Database.get().log("ADMIN_BUY", player.getUUID(), player.getPlainTextName(), null, shop.id, ItemUtil.id(i.item), items, cost);
		player.sendSystemMessage(Msg.ok("You bought " + ItemUtil.describe(i.item, items) + " for " + Eco.format(cost) + "."));
		return true;
	}

	/** How many lots the player can sell with what is in their inventory. */
	public static int sellableLots(ServerPlayer player, AdminShopItem i) {
		return i.amount <= 0 ? 0 : ItemUtil.count(player, i.item) / i.amount;
	}

	/** The player sells {@code lots} lots to the server (capped to what they own). */
	public static boolean sell(ServerPlayer player, AdminShop shop, AdminShopItem i, int lots) {
		if (i.sellPrice <= 0) {
			player.sendSystemMessage(Msg.err("The server doesn't buy this item."));
			return false;
		}
		lots = Math.min(lots, sellableLots(player, i));
		if (lots <= 0) {
			player.sendSystemMessage(Msg.err("You need at least " + ItemUtil.describe(i.item, i.amount) + " (identical)."));
			return false;
		}
		int removed = ItemUtil.remove(player, i.item, lots * i.amount);
		lots = removed / i.amount;
		int extra = removed - lots * i.amount;
		if (extra > 0) ItemUtil.give(player, i.item, extra); // should never happen
		if (lots <= 0) return false;
		long earned = Math.multiplyExact(i.sellPrice, (long) lots);
		Eco.deposit(player.getUUID(), player.getPlainTextName(), earned, "sale to shop " + shop.displayName);
		Database.get().log("ADMIN_SELL", player.getUUID(), player.getPlainTextName(), null, shop.id, ItemUtil.id(i.item),
				(long) lots * i.amount, earned);
		player.sendSystemMessage(Msg.ok("You sold " + ItemUtil.describe(i.item, (long) lots * i.amount) + " for "
				+ Eco.format(earned) + "."));
		return true;
	}
}
