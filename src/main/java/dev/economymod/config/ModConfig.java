package dev.economymod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.economymod.EconomyMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Global configuration, saved in config/economymod.json.
 * Money amounts are strings in the currency's format (e.g. "10" or "2.50") and are
 * parsed by the currency itself, so they work with any Common Economy API provider.
 */
public class ModConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("economymod.json");

	// --- Economy ---
	/** Common Economy API provider id (Savs Common Economy = "savs_common_economy"). */
	public String economyProvider = "savs_common_economy";
	/** Id of the currency used. */
	public String currency = "savs_common_economy:dollar";

	// --- Player shops ---
	/** Shops per player. With LuckPerms: meta "economymod.max-shops" or nodes "economymod.shops.<n>". */
	public int maxShopsPerPlayer = 1;
	/** Listings per shop. With LuckPerms: meta "economymod.max-listings" or nodes "economymod.listings.<n>". */
	public int maxListingsPerShop = 27;
	/** Cost of creating a shop ("0" = free). */
	public String shopCreationCost = "0";
	/** Percentage withheld from player shop sales. */
	public double shopTaxPercent = 0.0;
	/** Maximum stock of items per listing. */
	public int maxStockPerListing = 100_000;
	public int shopNameMaxLength = 24;

	// --- Auctions ---
	/** Active auctions per player. With LuckPerms: meta "economymod.max-auctions" or nodes "economymod.auctions.<n>". */
	public int maxAuctionsPerPlayer = 3;
	/** Durations selectable in the creation GUI (in minutes). */
	public List<Integer> auctionDurationsMinutes = new ArrayList<>(List.of(30, 60, 180, 360, 720, 1440, 2880, 4320));
	public int auctionMinDurationMinutes = 10;
	public int auctionMaxDurationMinutes = 10_080;
	public String auctionMinStartPrice = "1";
	public String auctionMaxStartPrice = "100000000";
	/** Flat fee paid when creating an auction (non-refundable). */
	public String auctionListingFee = "0";
	/** Percentage withheld from the seller when the auction ends. */
	public double auctionTaxPercent = 5.0;
	/** Minimum bid increment: the greater of the percentage and the fixed amount. */
	public double auctionMinBidIncrementPercent = 5.0;
	public String auctionMinBidIncrement = "1";
	/** Anti-snipe: a bid in the last N seconds extends the auction to N seconds (0 = off). */
	public int auctionAntiSnipeSeconds = 30;
	/** Maximum number of items in a single auction. */
	public int auctionMaxQuantity = 2304;
	/** Announces new auctions in chat. */
	public boolean auctionBroadcast = true;

	// --- Trade between players ---
	/** Seconds before a trade request expires. */
	public int tradeRequestTimeoutSeconds = 60;
	/** Countdown (seconds) after both players are ready; any change stops it (0 = immediate). */
	public int tradeCountdownSeconds = 3;
	/** Maximum distance between the two players to start a trade (0 = unlimited, any dimension). */
	public double tradeMaxDistance = 0;
	/** Apply blacklistedItems to trades too. */
	public boolean tradeRespectBlacklist = true;

	// --- Website leaderboard ---
	/** Periodically writes the richest players to a JSON file read by the server website. */
	public boolean leaderboardExportEnabled = true;
	/** Output file; relative paths start from the server folder. */
	public String leaderboardExportPath = "web-data/leaderboard.json";
	/** Seconds between two exports (minimum 30). */
	public int leaderboardExportIntervalSeconds = 300;
	/** Number of players written to the file. */
	public int leaderboardSize = 10;
	/** Player names left out of the leaderboard (e.g. staff or test accounts). */
	public List<String> leaderboardExclude = new ArrayList<>();

	// --- General ---
	/** Items that can't be sold or auctioned (e.g. "minecraft:bedrock"). */
	public List<String> blacklistedItems = new ArrayList<>(List.of("minecraft:bedrock", "minecraft:barrier",
			"minecraft:command_block", "minecraft:structure_block", "minecraft:debug_stick"));
	/** Logs every transaction in the database (transactions table). */
	public boolean logTransactions = true;
	/** Seconds to answer a chat input request. */
	public int chatInputTimeoutSeconds = 60;

	// --- Permissions: fallback op levels (0=everyone, 1-4=op, 5=nobody), used when the node is not set ---
	public int marketPermissionLevel = 0;
	public int shopUsePermissionLevel = 0;
	public int shopCreatePermissionLevel = 0;
	public int adminShopUsePermissionLevel = 0;
	public int auctionUsePermissionLevel = 0;
	public int auctionSellPermissionLevel = 0;
	public int tradePermissionLevel = 0;
	/** Server shop management, shop/auction moderation, reload. */
	public int adminPermissionLevel = 3;
	/** Bypass of limits and taxes. */
	public int bypassPermissionLevel = 4;

	private static ModConfig instance = new ModConfig();

	public static ModConfig get() {
		return instance;
	}

	public static void load() {
		if (Files.exists(PATH)) {
			try (Reader r = Files.newBufferedReader(PATH)) {
				ModConfig loaded = GSON.fromJson(r, ModConfig.class);
				if (loaded != null) instance = loaded;
			} catch (Exception e) {
				EconomyMod.LOGGER.error("Unable to read {}, using defaults", PATH, e);
			}
		}
		if (instance.auctionDurationsMinutes == null || instance.auctionDurationsMinutes.isEmpty()) {
			instance.auctionDurationsMinutes = new ArrayList<>(List.of(60, 1440));
		}
		if (instance.blacklistedItems == null) instance.blacklistedItems = new ArrayList<>();
		if (instance.leaderboardExclude == null) instance.leaderboardExclude = new ArrayList<>();
		if (instance.leaderboardExportPath == null || instance.leaderboardExportPath.isBlank()) {
			instance.leaderboardExportPath = "web-data/leaderboard.json";
		}
		save(); // scrive eventuali nuove chiavi
	}

	public static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			try (Writer w = Files.newBufferedWriter(PATH)) {
				GSON.toJson(instance, w);
			}
		} catch (IOException e) {
			EconomyMod.LOGGER.error("Unable to save {}", PATH, e);
		}
	}
}
