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
 * Configurazione globale, salvata in config/economymod.json.
 * Gli importi in denaro sono stringhe nel formato della valuta (es. "10" o "2.50") e vengono
 * convertiti dalla valuta stessa, così funzionano con qualsiasi provider della Common Economy API.
 */
public class ModConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("economymod.json");

	// --- Economia ---
	/** Id del provider della Common Economy API (Savs Common Economy = "savs_common_economy"). */
	public String economyProvider = "savs_common_economy";
	/** Id della valuta usata. */
	public String currency = "savs_common_economy:dollar";

	// --- Negozi dei giocatori ---
	/** Negozi per giocatore. Con LuckPerms: meta "economymod.max-shops" o nodi "economymod.shops.<n>". */
	public int maxShopsPerPlayer = 1;
	/** Offerte per negozio. Con LuckPerms: meta "economymod.max-listings" o nodi "economymod.listings.<n>". */
	public int maxListingsPerShop = 27;
	/** Costo di creazione di un negozio ("0" = gratis). */
	public String shopCreationCost = "0";
	/** Percentuale trattenuta sulle vendite dei negozi dei giocatori. */
	public double shopTaxPercent = 0.0;
	/** Scorta massima di oggetti per singola offerta. */
	public int maxStockPerListing = 100_000;
	public int shopNameMaxLength = 24;

	// --- Aste ---
	/** Aste attive per giocatore. Con LuckPerms: meta "economymod.max-auctions" o nodi "economymod.auctions.<n>". */
	public int maxAuctionsPerPlayer = 3;
	/** Durate selezionabili nella GUI di creazione (in minuti). */
	public List<Integer> auctionDurationsMinutes = new ArrayList<>(List.of(30, 60, 180, 360, 720, 1440, 2880, 4320));
	public int auctionMinDurationMinutes = 10;
	public int auctionMaxDurationMinutes = 10_080;
	public String auctionMinStartPrice = "1";
	public String auctionMaxStartPrice = "100000000";
	/** Tassa fissa pagata alla creazione dell'asta (non rimborsabile). */
	public String auctionListingFee = "0";
	/** Percentuale trattenuta al venditore alla chiusura dell'asta. */
	public double auctionTaxPercent = 5.0;
	/** Rilancio minimo: il maggiore tra la percentuale e l'importo fisso. */
	public double auctionMinBidIncrementPercent = 5.0;
	public String auctionMinBidIncrement = "1";
	/** Anti-cecchino: un'offerta negli ultimi N secondi estende l'asta a N secondi (0 = disattivo). */
	public int auctionAntiSnipeSeconds = 30;
	/** Quantità massima di oggetti in una singola asta. */
	public int auctionMaxQuantity = 2304;
	/** Annuncia in chat le nuove aste. */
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

	// --- Generale ---
	/** Oggetti che non si possono vendere né mettere all'asta (es. "minecraft:bedrock"). */
	public List<String> blacklistedItems = new ArrayList<>(List.of("minecraft:bedrock", "minecraft:barrier",
			"minecraft:command_block", "minecraft:structure_block", "minecraft:debug_stick"));
	/** Registra tutte le transazioni nel database (tabella transactions). */
	public boolean logTransactions = true;
	/** Secondi per rispondere a una richiesta di input in chat. */
	public int chatInputTimeoutSeconds = 60;

	// --- Permessi: livelli op di fallback (0=tutti, 1-4=op, 5=nessuno), usati se il nodo non è impostato ---
	public int marketPermissionLevel = 0;
	public int shopUsePermissionLevel = 0;
	public int shopCreatePermissionLevel = 0;
	public int adminShopUsePermissionLevel = 0;
	public int auctionUsePermissionLevel = 0;
	public int auctionSellPermissionLevel = 0;
	public int tradePermissionLevel = 0;
	/** Gestione negozi globali, moderazione negozi/aste, reload. */
	public int adminPermissionLevel = 3;
	/** Bypass dei limiti e delle tasse. */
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
