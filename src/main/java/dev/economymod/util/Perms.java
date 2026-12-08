package dev.economymod.util;

import net.fabricmc.fabric.api.util.TriState;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionSet;

import java.util.Optional;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * Controllo permessi: prima chiede a LuckPerms (tramite fabric-permissions-api, se installata);
 * se il nodo non è impostato usa il livello op di fallback dalla config
 * (0 = tutti, 1-4 = livelli op, 5 = nessuno).
 */
public final class Perms {
	private Perms() {}

	// --- Nodi ---
	public static final String MARKET = "economymod.market";
	public static final String SHOP_USE = "economymod.shop.use";
	public static final String SHOP_CREATE = "economymod.shop.create";
	public static final String SHOP_ADMIN = "economymod.shop.admin";
	public static final String ADMINSHOP_USE = "economymod.adminshop.use";
	public static final String ADMINSHOP_MANAGE = "economymod.adminshop.manage";
	public static final String AUCTION_USE = "economymod.auction.use";
	public static final String AUCTION_SELL = "economymod.auction.sell";
	public static final String AUCTION_ADMIN = "economymod.auction.admin";
	public static final String TRADE = "economymod.trade";
	public static final String ADMIN = "economymod.admin";
	public static final String BYPASS_SHOP_LIMIT = "economymod.bypass.shoplimit";
	public static final String BYPASS_AUCTION_LIMIT = "economymod.bypass.auctionlimit";

	// --- Limiti (meta LuckPerms e nodi numerici) ---
	public static final String MAX_SHOPS_OPTION = "economymod.max-shops";
	public static final String SHOPS_NODE_PREFIX = "economymod.shops.";
	public static final String MAX_AUCTIONS_OPTION = "economymod.max-auctions";
	public static final String AUCTIONS_NODE_PREFIX = "economymod.auctions.";
	public static final String MAX_LISTINGS_OPTION = "economymod.max-listings";
	public static final String LISTINGS_NODE_PREFIX = "economymod.listings.";

	/** true se fabric-permissions-api è caricata (di solito fornita da LuckPerms). */
	public static final boolean API_PRESENT = FabricLoader.getInstance().isModLoaded("fabric-permissions-api-v0");

	public static boolean hasLevel(PermissionSet set, int level) {
		if (level <= 0) return true;
		if (level > 4) return false;
		Permission p = switch (level) {
			case 1 -> net.minecraft.server.permissions.Permissions.COMMANDS_MODERATOR;
			case 2 -> net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER;
			case 3 -> net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN;
			default -> net.minecraft.server.permissions.Permissions.COMMANDS_OWNER;
		};
		return set.hasPermission(p);
	}

	public static boolean check(CommandSourceStack src, String node, int fallbackLevel) {
		TriState v = API_PRESENT ? PermissionBridge.value(src, node) : TriState.DEFAULT;
		return v != TriState.DEFAULT ? v.get() : hasLevel(src.permissions(), fallbackLevel);
	}

	public static boolean check(ServerPlayer player, String node, int fallbackLevel) {
		TriState v = value(player, node);
		return v != TriState.DEFAULT ? v.get() : hasLevel(player.permissions(), fallbackLevel);
	}

	/** Valore esplicito del nodo (TRUE/FALSE) o DEFAULT se non impostato. */
	public static TriState value(ServerPlayer player, String node) {
		return API_PRESENT ? PermissionBridge.value(player, node) : TriState.DEFAULT;
	}

	/** Opzione/meta del gestore permessi (es. meta LuckPerms), vuota se non impostata. */
	public static Optional<String> option(ServerPlayer player, String key) {
		return API_PRESENT ? PermissionBridge.option(player, key) : Optional.empty();
	}

	/** Predicato valutato ogni volta, così i cambi di config/permessi hanno effetto subito. */
	public static Predicate<CommandSourceStack> require(String node, IntSupplier fallbackLevel) {
		return src -> check(src, node, fallbackLevel.getAsInt());
	}

	/**
	 * Limite numerico configurabile da LuckPerms. Ordine di priorità:
	 * nodo di bypass → meta {@code optionKey} → nodo {@code nodePrefix<n>} più alto a true → valore della config.
	 */
	public static int limit(ServerPlayer player, String bypassNode, int bypassLevel, String optionKey,
							String nodePrefix, int configValue, int cap) {
		if (check(player, bypassNode, bypassLevel)) return cap;
		Optional<Integer> meta = option(player, optionKey).map(v -> {
			try {
				return Math.clamp(Integer.parseInt(v.trim()), 0, cap);
			} catch (NumberFormatException e) {
				return null; // valore non numerico: ignorato
			}
		});
		if (meta.isPresent()) return meta.get();
		if (API_PRESENT) {
			for (int n = cap; n >= 0; n--) {
				if (value(player, nodePrefix + n) == TriState.TRUE) return n;
			}
		}
		return Math.clamp(configValue, 0, cap);
	}
}
