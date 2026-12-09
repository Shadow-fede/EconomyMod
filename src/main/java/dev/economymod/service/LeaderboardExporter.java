package dev.economymod.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Writes the richest players to a JSON file read by the server website:
 * <pre>
 * { "updated": "2026-12-09T18:30:00Z",
 *   "players": [ { "name": "Steve", "uuid": "…", "balance": 1234.5, "formatted": "$1,234.50" } ] }
 * </pre>
 * Balances are read through the Common Economy API, so it works with any Savs storage backend
 * (JSON, SQLite, MySQL). Players are those who have joined at least once ({@code world/playerdata})
 * with a known name ({@code usercache.json} or currently online).
 * <p>Balances are collected on the server thread; the file is written on a background thread,
 * to a temporary file that is then moved over the old one, so the website never reads a half-written file.
 */
public final class LeaderboardExporter {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final AtomicBoolean WRITING = new AtomicBoolean();
	/** First export a few seconds after startup, then every leaderboardExportIntervalSeconds. */
	private static int secondsUntilNext = 15;

	private LeaderboardExporter() {}

	private record Entry(UUID uuid, String name, long raw) {}

	public static void reset() {
		secondsUntilNext = 15;
	}

	/** Called once per second from the server thread. */
	public static void tick(MinecraftServer server) {
		ModConfig cfg = ModConfig.get();
		if (!cfg.leaderboardExportEnabled || --secondsUntilNext > 0) return;
		secondsUntilNext = Math.max(30, cfg.leaderboardExportIntervalSeconds);
		export(server);
	}

	/** Output file: relative paths start from the server folder. */
	public static Path outputPath() {
		Path p = Path.of(ModConfig.get().leaderboardExportPath);
		return p.isAbsolute() ? p : FabricLoader.getInstance().getGameDir().resolve(p).normalize();
	}

	/**
	 * Collects balances and writes the file asynchronously.
	 * @return the number of players written, or -1 if the economy is not available
	 */
	public static int export(MinecraftServer server) {
		if (!Eco.available()) return -1;
		ModConfig cfg = ModConfig.get();

		Set<String> excluded = new HashSet<>();
		for (String n : cfg.leaderboardExclude) excluded.add(n.toLowerCase(Locale.ROOT));

		List<Entry> entries = new ArrayList<>();
		for (Map.Entry<UUID, String> p : knownPlayers(server).entrySet()) {
			if (excluded.contains(p.getValue().toLowerCase(Locale.ROOT))) continue;
			long raw = Eco.balance(p.getKey(), p.getValue());
			if (raw > 0) entries.add(new Entry(p.getKey(), p.getValue(), raw));
		}
		entries.sort((a, b) -> Long.compare(b.raw, a.raw));
		if (entries.size() > cfg.leaderboardSize) entries = entries.subList(0, Math.max(1, cfg.leaderboardSize));

		long unit = Eco.unit();
		JsonArray players = new JsonArray();
		for (Entry e : entries) {
			JsonObject o = new JsonObject();
			o.addProperty("name", e.name);
			o.addProperty("uuid", e.uuid.toString());
			o.addProperty("balance", toUnits(e.raw, unit));
			o.addProperty("formatted", Eco.format(e.raw));
			players.add(o);
		}
		JsonObject root = new JsonObject();
		root.addProperty("updated", Instant.now().toString());
		root.add("players", players);

		String json = GSON.toJson(root);
		Path out = outputPath();
		if (WRITING.compareAndSet(false, true)) {
			CompletableFuture.runAsync(() -> {
				try {
					write(out, json);
				} catch (IOException ex) {
					EconomyMod.LOGGER.error("Unable to write the leaderboard to {}", out, ex);
				} finally {
					WRITING.set(false);
				}
			});
		}
		return players.size();
	}

	/** Raw amount (e.g. cents) to currency units, without float rounding errors. */
	private static BigDecimal toUnits(long raw, long unit) {
		if (unit <= 1) return BigDecimal.valueOf(raw);
		return BigDecimal.valueOf(raw).divide(BigDecimal.valueOf(unit), 2, RoundingMode.DOWN);
	}

	/** Players who have joined at least once, with their latest known name. */
	private static Map<UUID, String> knownPlayers(MinecraftServer server) {
		Map<UUID, String> names = new LinkedHashMap<>();

		Path cache = FabricLoader.getInstance().getGameDir().resolve("usercache.json");
		if (Files.isRegularFile(cache)) {
			try (Reader r = Files.newBufferedReader(cache, StandardCharsets.UTF_8)) {
				JsonElement el = JsonParser.parseReader(r);
				if (el.isJsonArray()) {
					for (JsonElement e : el.getAsJsonArray()) {
						if (!e.isJsonObject()) continue;
						JsonObject o = e.getAsJsonObject();
						if (!o.has("uuid") || !o.has("name")) continue;
						try {
							names.put(UUID.fromString(o.get("uuid").getAsString()), o.get("name").getAsString());
						} catch (IllegalArgumentException ignored) {
						}
					}
				}
			} catch (Exception e) {
				EconomyMod.LOGGER.warn("Unable to read {}: {}", cache, e.toString());
			}
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) names.put(p.getUUID(), p.getPlainTextName());

		// Only players with a save file (they really joined), when the folder is available
		Path playerData = server.getWorldPath(LevelResource.ROOT).resolve("playerdata");
		if (!Files.isDirectory(playerData)) return names;
		Set<UUID> joined = new HashSet<>();
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(playerData, "*.dat")) {
			for (Path f : ds) {
				String n = f.getFileName().toString();
				try {
					joined.add(UUID.fromString(n.substring(0, n.length() - 4)));
				} catch (IllegalArgumentException ignored) {
				}
			}
		} catch (IOException e) {
			EconomyMod.LOGGER.warn("Unable to list {}: {}", playerData, e.toString());
			return names;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) joined.add(p.getUUID());
		names.keySet().retainAll(joined);
		return names;
	}

	private static void write(Path out, String json) throws IOException {
		Path dir = out.getParent();
		if (dir != null) Files.createDirectories(dir);
		Path tmp = out.resolveSibling(out.getFileName() + ".tmp");
		Files.writeString(tmp, json, StandardCharsets.UTF_8);
		try {
			Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
