package dev.economymod.service;

import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.model.PlayerShop;
import dev.economymod.model.ShopListing;
import dev.economymod.storage.Database;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import dev.economymod.util.Perms;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Player-created shops: in-memory cache, every change written to the database immediately. */
public final class ShopService {
	private ShopService() {}

	/** Upper bound for listings (5 pages of 45). */
	public static final int LISTINGS_CAP = 225;
	public static final int SHOPS_CAP = 100;

	private static final Map<Long, PlayerShop> shops = new LinkedHashMap<>();

	public static void load() {
		shops.clear();
		for (PlayerShop s : Database.get().loadPlayerShops()) shops.put(s.id, s);
		EconomyMod.LOGGER.info("Loaded {} player shops", shops.size());
	}

	public static PlayerShop get(long id) {
		return shops.get(id);
	}

	/** All shops, sorted by owner name and then shop name. */
	public static List<PlayerShop> all() {
		List<PlayerShop> list = new ArrayList<>(shops.values());
		list.sort(Comparator.comparing((PlayerShop s) -> s.ownerName.toLowerCase(Locale.ROOT))
				.thenComparing(s -> s.name.toLowerCase(Locale.ROOT)));
		return list;
	}

	public static List<PlayerShop> byOwner(UUID owner) {
		return all().stream().filter(s -> s.owner.equals(owner)).toList();
	}

	public static List<PlayerShop> byOwnerName(String name) {
		return all().stream().filter(s -> s.ownerName.equalsIgnoreCase(name)).toList();
	}

	public static PlayerShop find(UUID owner, String name) {
		for (PlayerShop s : shops.values()) if (s.owner.equals(owner) && s.name.equalsIgnoreCase(name)) return s;
		return null;
	}

	// ---------------------------------------------------------------- limits

	public static int shopLimit(ServerPlayer player) {
		ModConfig c = ModConfig.get();
		return Perms.limit(player, Perms.BYPASS_SHOP_LIMIT, c.bypassPermissionLevel, Perms.MAX_SHOPS_OPTION,
				Perms.SHOPS_NODE_PREFIX, c.maxShopsPerPlayer, SHOPS_CAP);
	}

	public static int listingLimit(ServerPlayer player) {
		ModConfig c = ModConfig.get();
		return Perms.limit(player, Perms.BYPASS_SHOP_LIMIT, c.bypassPermissionLevel, Perms.MAX_LISTINGS_OPTION,
				Perms.LISTINGS_NODE_PREFIX, c.maxListingsPerShop, LISTINGS_CAP);
	}

	public static boolean canManage(ServerPlayer player, PlayerShop shop) {
		return shop.owner.equals(player.getUUID()) || isModerator(player);
	}

	public static boolean isModerator(ServerPlayer player) {
		return Perms.check(player, Perms.SHOP_ADMIN, ModConfig.get().adminPermissionLevel);
	}

	// ---------------------------------------------------------------- shops

	public static String validateName(String name) {
		int max = ModConfig.get().shopNameMaxLength;
		if (name == null || name.isBlank()) return "The name can't be empty.";
		if (name.length() > max) return "Name too long (max " + max + " characters).";
		if (!name.matches("[\\p{L}0-9 _'\\-]+")) return "Invalid name: use letters, numbers, spaces, _ or -.";
		return null;
	}

	public static PlayerShop create(ServerPlayer player, String rawName) {
		String name = rawName.trim();
		String err = validateName(name);
		if (err != null) {
			player.sendSystemMessage(Msg.err(err));
			return null;
		}
		int limit = shopLimit(player);
		int owned = byOwner(player.getUUID()).size();
		if (owned >= limit) {
			player.sendSystemMessage(Msg.err("You have reached the limit of " + limit + (limit == 1 ? " shop." : " shops.")));
			return null;
		}
		if (find(player.getUUID(), name) != null) {
			player.sendSystemMessage(Msg.err("You already have a shop called '" + name + "'."));
			return null;
		}
		long cost = Eco.parseOr(ModConfig.get().shopCreationCost, 0);
		if (cost > 0) {
			Eco.Result r = Eco.withdraw(player, cost);
			if (!r.success()) {
				player.sendSystemMessage(Msg.err("Creating a shop costs " + Eco.format(cost) + ". " + r.message().getString()));
				return null;
			}
		}
		long now = System.currentTimeMillis();
		long id;
		try {
			id = Database.get().insertShop(player.getUUID(), player.getPlainTextName(), name, now);
		} catch (Database.DbException e) {
			EconomyMod.LOGGER.error("Shop creation failed", e);
			if (cost > 0) Eco.deposit(player.getUUID(), player.getPlainTextName(), cost, "shop creation refund");
			player.sendSystemMessage(Msg.err("Database error, please try again."));
			return null;
		}
		PlayerShop shop = new PlayerShop(id, player.getUUID(), player.getPlainTextName(), name, null, now);
		shops.put(id, shop);
		Database.get().log("SHOP_CREATE", player.getUUID(), player.getPlainTextName(), null, null, name, 0, cost);
		player.sendSystemMessage(Msg.ok("Shop '" + name + "' created" + (cost > 0 ? " (cost: " + Eco.format(cost) + ")" : "")
				+ ". (" + (owned + 1) + "/" + limit + ")"));
		return shop;
	}

	/** Deletes the shop; stock goes back to the owner (inventory if the owner deletes it, collection box otherwise). */
	public static void delete(ServerPlayer actor, PlayerShop shop) {
		Database.get().deleteShop(shop.id);
		shops.remove(shop.id);
		for (ShopListing l : shop.listings) returnStock(actor, shop, l, l.stock);
		Database.get().log("SHOP_DELETE", actor.getUUID(), actor.getPlainTextName(), shop.owner, shop.ownerName, shop.name, 0, 0);
		actor.sendSystemMessage(Msg.ok("Shop '" + shop.name + "' deleted."));
		if (!actor.getUUID().equals(shop.owner)) {
			ServerPlayer owner = Mailbox.online(shop.owner);
			if (owner != null) owner.sendSystemMessage(Msg.info("Your shop '" + shop.name + "' was deleted by a moderator. The stock is in /collect."));
		}
	}

	private static void returnStock(ServerPlayer actor, PlayerShop shop, ShopListing l, long amount) {
		if (amount <= 0) return;
		if (actor.getUUID().equals(shop.owner)) Mailbox.giveOrStore(actor, l.item, amount, "Stock of shop " + shop.name);
		else Mailbox.store(shop.owner, l.item, amount, "Stock of shop " + shop.name);
	}

	public static boolean rename(ServerPlayer player, PlayerShop shop, String rawName) {
		String name = rawName.trim();
		String err = validateName(name);
		if (err != null) {
			player.sendSystemMessage(Msg.err(err));
			return false;
		}
		PlayerShop other = find(shop.owner, name);
		if (other != null && other != shop) {
			player.sendSystemMessage(Msg.err("There is already a shop called '" + name + "'."));
			return false;
		}
		shop.name = name;
		Database.get().updateShop(shop);
		player.sendSystemMessage(Msg.ok("Shop renamed to '" + name + "'."));
		return true;
	}

	public static void setIcon(PlayerShop shop, ItemStack icon) {
		shop.icon = icon == null || icon.isEmpty() ? null : icon.copyWithCount(1);
		Database.get().updateShop(shop);
	}

	/** Updates the owner name if it changed (on join). */
	public static void refreshOwnerName(ServerPlayer player) {
		for (PlayerShop s : shops.values()) {
			if (s.owner.equals(player.getUUID()) && !s.ownerName.equals(player.getPlainTextName())) {
				s.ownerName = player.getPlainTextName();
				Database.get().updateShop(s);
			}
		}
	}

	// ---------------------------------------------------------------- listings

	/** Creates a listing with empty stock: stock is added afterwards with {@link #restock}. */
	public static ShopListing addListing(ServerPlayer player, PlayerShop shop, ItemStack template, int amount, long price) {
		if (template.isEmpty() || amount <= 0 || price <= 0) return null;
		if (ItemUtil.blacklisted(template)) {
			player.sendSystemMessage(Msg.err("This item can't be sold."));
			return null;
		}
		int limit = shop.owner.equals(player.getUUID()) ? listingLimit(player) : LISTINGS_CAP;
		if (shop.listings.size() >= limit) {
			player.sendSystemMessage(Msg.err("This shop has reached the limit of " + limit + " listings."));
			return null;
		}
		int pos = shop.listings.isEmpty() ? 0 : shop.listings.getLast().position + 1;
		ItemStack item = template.copyWithCount(1);
		long id = Database.get().insertListing(shop.id, item, amount, price, 0, pos);
		ShopListing l = new ShopListing(id, shop.id, item, amount, price, 0, pos);
		shop.listings.add(l);
		player.sendSystemMessage(Msg.ok("Listing created: " + ItemUtil.describe(item, amount) + " for " + Eco.format(price)
				+ ". Left-click the listing to add stock."));
		return l;
	}

	public static void editListing(ShopListing l, int amount, long price) {
		l.amount = Math.max(1, amount);
		l.price = Math.max(1, price);
		Database.get().updateListing(l);
	}

	public static void removeListing(ServerPlayer actor, PlayerShop shop, ShopListing l) {
		Database.get().deleteListing(l.id);
		shop.listings.remove(l);
		returnStock(actor, shop, l, l.stock);
		actor.sendSystemMessage(Msg.ok("Listing removed" + (l.stock > 0 ? ", " + l.stock + " items returned." : ".")));
	}

	/** Moves a listing by one position (direction -1 = back, +1 = forward). */
	public static void moveListing(PlayerShop shop, ShopListing l, int direction) {
		int i = shop.listings.indexOf(l);
		int j = i + direction;
		if (i < 0 || j < 0 || j >= shop.listings.size()) return;
		Collections.swap(shop.listings, i, j);
		for (int k = 0; k < shop.listings.size(); k++) shop.listings.get(k).position = k;
		Database.get().transaction(() -> {
			for (ShopListing x : shop.listings) Database.get().updateListing(x);
		});
	}

	/** Moves every identical item from the owner's inventory into the listing's stock. */
	public static int restock(ServerPlayer player, ShopListing l) {
		long room = ModConfig.get().maxStockPerListing - l.stock;
		if (room <= 0) {
			player.sendSystemMessage(Msg.err("Stock is full (max " + ModConfig.get().maxStockPerListing + ")."));
			return 0;
		}
		int available = ItemUtil.count(player, l.item);
		if (available == 0) {
			player.sendSystemMessage(Msg.err("You have no identical " + ItemUtil.name(l.item) + " in your inventory."));
			return 0;
		}
		int moved = ItemUtil.remove(player, l.item, (int) Math.min(available, room));
		l.stock += moved;
		try {
			Database.get().updateListing(l);
		} catch (Database.DbException e) {
			l.stock -= moved;
			ItemUtil.give(player, l.item, moved);
			throw e;
		}
		player.sendSystemMessage(Msg.ok("Added " + moved + " items to stock (total: " + l.stock + ")."));
		return moved;
	}

	/** Takes up to {@code count} items out of stock (as many as fit in the inventory). */
	public static int unstock(ServerPlayer player, ShopListing l, int count) {
		int n = (int) Math.min(Math.min(count, l.stock), ItemUtil.space(player, l.item));
		if (n <= 0) {
			player.sendSystemMessage(Msg.err(l.stock == 0 ? "The stock is empty." : "Your inventory is full."));
			return 0;
		}
		l.stock -= n;
		Database.get().updateListing(l);
		ItemUtil.give(player, l.item, n);
		return n;
	}

	// ---------------------------------------------------------------- purchase

	/** Buys {@code lots} lots of the listing. */
	public static boolean buy(ServerPlayer player, PlayerShop shop, ShopListing l, long lots) {
		if (shops.get(shop.id) != shop || shop.listing(l.id) == null) {
			player.sendSystemMessage(Msg.err("This listing no longer exists."));
			return false;
		}
		if (shop.owner.equals(player.getUUID())) {
			player.sendSystemMessage(Msg.err("You can't buy from your own shop."));
			return false;
		}
		lots = Math.min(lots, l.lots());
		if (lots <= 0) {
			player.sendSystemMessage(Msg.err("Out of stock."));
			return false;
		}
		long cost, items;
		try {
			cost = Math.multiplyExact(l.price, lots);
			items = Math.multiplyExact((long) l.amount, lots);
		} catch (ArithmeticException e) {
			return false;
		}
		Eco.Result r = Eco.withdraw(player, cost);
		if (!r.success()) {
			player.sendSystemMessage(Msg.err(r.message().getString()));
			return false;
		}
		l.stock -= items;
		try {
			Database.get().updateListing(l);
		} catch (Database.DbException e) {
			l.stock += items;
			Eco.deposit(player.getUUID(), player.getPlainTextName(), cost, "purchase refund");
			EconomyMod.LOGGER.error("Purchase failed", e);
			player.sendSystemMessage(Msg.err("Database error: purchase cancelled and refunded."));
			return false;
		}
		long tax = Eco.tax(cost, ModConfig.get().shopTaxPercent);
		Eco.deposit(shop.owner, shop.ownerName, cost - tax, "sales of shop " + shop.name);
		Mailbox.giveOrStore(player, l.item, items, "Purchase from shop " + shop.name);
		Database.get().log("SHOP_BUY", player.getUUID(), player.getPlainTextName(), shop.owner, shop.ownerName,
				ItemUtil.id(l.item), items, cost);
		player.sendSystemMessage(Msg.ok("You bought " + ItemUtil.describe(l.item, items) + " for " + Eco.format(cost) + "."));
		ServerPlayer owner = Mailbox.online(shop.owner);
		if (owner != null) {
			owner.sendSystemMessage(Msg.info(player.getPlainTextName() + " bought " + ItemUtil.describe(l.item, items)
					+ " from your shop '" + shop.name + "': +" + Eco.format(cost - tax)
					+ (tax > 0 ? " (tax " + Eco.format(tax) + ")" : "") + "."));
		}
		return true;
	}
}
