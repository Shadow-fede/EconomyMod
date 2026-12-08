package dev.economymod.storage;

import dev.economymod.EconomyMod;
import dev.economymod.model.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;

/**
 * Persistenza su SQLite ({@code <mondo>/economymod/economy.db}).
 * <ul>
 *     <li>ogni modifica è scritta subito (write-through) in transazione: un crash del server non fa perdere
 *     né oggetti in custodia né offerte, a differenza dei dati salvati solo all'autosave del mondo;</li>
 *     <li>modalità WAL: scritture rapide (pochi ms) eseguite sul thread del server, senza problemi di concorrenza;</li>
 *     <li>gli oggetti sono salvati come NBT binario con DataVersion (vedi {@link ItemCodec});</li>
 *     <li>lo schema è versionato con {@code PRAGMA user_version} per le migrazioni future.</li>
 * </ul>
 * Tutti i metodi vanno chiamati dal thread del server.
 */
public final class Database {
	private static final int SCHEMA_VERSION = 2;
	private static Database instance;

	private final Connection conn;

	public record PendingPayment(long id, UUID owner, String ownerName, long amount, String reason) {}

	public record LogEntry(long time, String type, String actorName, String targetName, String item, long quantity, long amount) {}

	private Database(Path file) throws SQLException {
		SQLiteDataSource ds = new SQLiteDataSource();
		ds.setUrl("jdbc:sqlite:" + file.toAbsolutePath());
		conn = ds.getConnection();
		try (Statement st = conn.createStatement()) {
			st.execute("PRAGMA journal_mode=WAL");
			st.execute("PRAGMA synchronous=NORMAL");
			st.execute("PRAGMA foreign_keys=ON");
			st.execute("PRAGMA busy_timeout=5000");
		}
		migrate();
	}

	public static Database get() {
		if (instance == null) throw new IllegalStateException("Database not initialized");
		return instance;
	}

	public static void open(MinecraftServer server) {
		close();
		ItemCodec.init(server);
		try {
			Path dir = server.getWorldPath(LevelResource.ROOT).resolve("economymod");
			Files.createDirectories(dir);
			// Le librerie native di SQLite vengono estratte qui invece che nella cartella temporanea di sistema
			Path natives = dir.resolve("natives");
			Files.createDirectories(natives);
			System.setProperty("org.sqlite.tmpdir", natives.toAbsolutePath().toString());
			instance = new Database(dir.resolve("economy.db"));
			EconomyMod.LOGGER.info("Database opened: {}", dir.resolve("economy.db"));
		} catch (Exception e) {
			throw new IllegalStateException("Unable to open the EconomyMod database", e);
		}
	}

	public static void close() {
		if (instance != null) {
			try {
				instance.conn.close();
			} catch (SQLException e) {
				EconomyMod.LOGGER.error("Error while closing the database", e);
			}
			instance = null;
		}
	}

	// ---------------------------------------------------------------- schema

	private void migrate() throws SQLException {
		int version;
		try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("PRAGMA user_version")) {
			version = rs.next() ? rs.getInt(1) : 0;
		}
		if (version >= SCHEMA_VERSION) return;
		transaction(() -> {
			if (version < 1) {
				exec("""
						CREATE TABLE IF NOT EXISTS player_shops (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  owner TEXT NOT NULL,
						  owner_name TEXT NOT NULL,
						  name TEXT NOT NULL,
						  icon BLOB,
						  created INTEGER NOT NULL)""");
				exec("CREATE UNIQUE INDEX IF NOT EXISTS idx_player_shops_name ON player_shops(owner, name COLLATE NOCASE)");
				exec("""
						CREATE TABLE IF NOT EXISTS shop_listings (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  shop_id INTEGER NOT NULL REFERENCES player_shops(id) ON DELETE CASCADE,
						  item BLOB NOT NULL,
						  amount INTEGER NOT NULL,
						  price INTEGER NOT NULL,
						  stock INTEGER NOT NULL DEFAULT 0,
						  position INTEGER NOT NULL)""");
				exec("CREATE INDEX IF NOT EXISTS idx_shop_listings_shop ON shop_listings(shop_id)");
				exec("""
						CREATE TABLE IF NOT EXISTS admin_shops (
						  id TEXT PRIMARY KEY,
						  display_name TEXT NOT NULL,
						  icon BLOB,
						  position INTEGER NOT NULL)""");
				exec("""
						CREATE TABLE IF NOT EXISTS admin_shop_items (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  shop_id TEXT NOT NULL REFERENCES admin_shops(id) ON DELETE CASCADE ON UPDATE CASCADE,
						  item BLOB NOT NULL,
						  amount INTEGER NOT NULL,
						  buy_price INTEGER NOT NULL,
						  sell_price INTEGER NOT NULL,
						  position INTEGER NOT NULL)""");
				exec("CREATE INDEX IF NOT EXISTS idx_admin_items_shop ON admin_shop_items(shop_id)");
				exec("""
						CREATE TABLE IF NOT EXISTS auctions (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  seller TEXT NOT NULL,
						  seller_name TEXT NOT NULL,
						  item BLOB NOT NULL,
						  quantity INTEGER NOT NULL,
						  start_price INTEGER NOT NULL,
						  current_bid INTEGER NOT NULL DEFAULT 0,
						  bidder TEXT,
						  bidder_name TEXT,
						  bids INTEGER NOT NULL DEFAULT 0,
						  created INTEGER NOT NULL,
						  ends_at INTEGER NOT NULL,
						  status TEXT NOT NULL)""");
				exec("CREATE INDEX IF NOT EXISTS idx_auctions_status ON auctions(status, ends_at)");
				exec("""
						CREATE TABLE IF NOT EXISTS collection (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  owner TEXT NOT NULL,
						  item BLOB NOT NULL,
						  count INTEGER NOT NULL,
						  source TEXT NOT NULL,
						  created INTEGER NOT NULL)""");
				exec("CREATE INDEX IF NOT EXISTS idx_collection_owner ON collection(owner)");
				exec("""
						CREATE TABLE IF NOT EXISTS pending_payments (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  owner TEXT NOT NULL,
						  owner_name TEXT NOT NULL,
						  amount INTEGER NOT NULL,
						  reason TEXT NOT NULL,
						  created INTEGER NOT NULL)""");
				exec("CREATE INDEX IF NOT EXISTS idx_pending_owner ON pending_payments(owner)");
				exec("""
						CREATE TABLE IF NOT EXISTS transactions (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  time INTEGER NOT NULL,
						  type TEXT NOT NULL,
						  actor TEXT,
						  actor_name TEXT,
						  target TEXT,
						  target_name TEXT,
						  item TEXT,
						  quantity INTEGER NOT NULL DEFAULT 0,
						  amount INTEGER NOT NULL DEFAULT 0)""");
				exec("CREATE INDEX IF NOT EXISTS idx_transactions_actor ON transactions(actor)");
				exec("CREATE INDEX IF NOT EXISTS idx_transactions_target ON transactions(target)");
			}
			if (version < 2) {
				// Items placed in an open trade: kept here until the trade ends, so a crash never loses them
				exec("""
						CREATE TABLE IF NOT EXISTS trade_escrow (
						  id INTEGER PRIMARY KEY AUTOINCREMENT,
						  owner TEXT NOT NULL,
						  item BLOB NOT NULL,
						  count INTEGER NOT NULL,
						  created INTEGER NOT NULL)""");
			}
			exec("PRAGMA user_version = " + SCHEMA_VERSION);
		});
	}

	// ---------------------------------------------------------------- utilità

	@FunctionalInterface
	public interface SqlAction {
		void run() throws SQLException;
	}

	/** Esegue più scritture in un'unica transazione (tutto o niente). */
	public void transaction(SqlAction action) {
		try {
			boolean auto = conn.getAutoCommit();
			conn.setAutoCommit(false);
			try {
				action.run();
				conn.commit();
			} catch (Exception e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(auto);
			}
		} catch (SQLException e) {
			throw new DbException(e);
		}
	}

	public static final class DbException extends RuntimeException {
		DbException(Throwable cause) {
			super(cause);
		}
	}

	private void exec(String sql) throws SQLException {
		try (Statement st = conn.createStatement()) {
			st.execute(sql);
		}
	}

	private PreparedStatement prepare(String sql, Object... params) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(sql);
		for (int i = 0; i < params.length; i++) {
			Object p = params[i];
			if (p instanceof UUID u) ps.setString(i + 1, u.toString());
			else if (p instanceof ItemStack s) ps.setBytes(i + 1, ItemCodec.encode(s));
			else ps.setObject(i + 1, p);
		}
		return ps;
	}

	private long insert(String sql, Object... params) {
		try (PreparedStatement ps = prepare(sql, params)) {
			ps.executeUpdate();
			try (Statement st = conn.createStatement(); ResultSet keys = st.executeQuery("SELECT last_insert_rowid()")) {
				return keys.next() ? keys.getLong(1) : -1;
			}
		} catch (SQLException e) {
			throw new DbException(e);
		}
	}

	private int update(String sql, Object... params) {
		try (PreparedStatement ps = prepare(sql, params)) {
			return ps.executeUpdate();
		} catch (SQLException e) {
			throw new DbException(e);
		}
	}

	private interface RowMapper<T> {
		T map(ResultSet rs) throws SQLException;
	}

	private <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
		try (PreparedStatement ps = prepare(sql, params); ResultSet rs = ps.executeQuery()) {
			List<T> out = new ArrayList<>();
			while (rs.next()) out.add(mapper.map(rs));
			return out;
		} catch (SQLException e) {
			throw new DbException(e);
		}
	}

	private static UUID uuid(String s) {
		return s == null ? null : UUID.fromString(s);
	}

	private static ItemStack item(ResultSet rs, String column) throws SQLException {
		return ItemCodec.decode(rs.getBytes(column));
	}

	// ---------------------------------------------------------------- negozi dei giocatori

	public List<PlayerShop> loadPlayerShops() {
		Map<Long, PlayerShop> shops = new LinkedHashMap<>();
		for (PlayerShop s : query("SELECT * FROM player_shops ORDER BY id", rs -> {
			byte[] icon = rs.getBytes("icon");
			return new PlayerShop(rs.getLong("id"), uuid(rs.getString("owner")), rs.getString("owner_name"),
					rs.getString("name"), icon == null ? null : ItemCodec.decode(icon), rs.getLong("created"));
		})) shops.put(s.id, s);
		for (ShopListing l : query("SELECT * FROM shop_listings ORDER BY shop_id, position, id", rs ->
				new ShopListing(rs.getLong("id"), rs.getLong("shop_id"), item(rs, "item"), rs.getInt("amount"),
						rs.getLong("price"), rs.getLong("stock"), rs.getInt("position")))) {
			PlayerShop s = shops.get(l.shopId);
			if (s == null) continue;
			if (l.item.isEmpty()) {
				EconomyMod.LOGGER.warn("Listing {} of shop {} has an item that is no longer valid: skipped", l.id, s.name);
				continue;
			}
			s.listings.add(l);
		}
		return new ArrayList<>(shops.values());
	}

	public long insertShop(UUID owner, String ownerName, String name, long created) {
		return insert("INSERT INTO player_shops(owner, owner_name, name, icon, created) VALUES (?,?,?,NULL,?)",
				owner, ownerName, name, created);
	}

	public void updateShop(PlayerShop s) {
		update("UPDATE player_shops SET owner_name=?, name=?, icon=? WHERE id=?",
				s.ownerName, s.name, s.icon == null ? null : ItemCodec.encode(s.icon), s.id);
	}

	public void deleteShop(long id) {
		update("DELETE FROM player_shops WHERE id=?", id);
	}

	public long insertListing(long shopId, ItemStack item, int amount, long price, long stock, int position) {
		return insert("INSERT INTO shop_listings(shop_id, item, amount, price, stock, position) VALUES (?,?,?,?,?,?)",
				shopId, item, amount, price, stock, position);
	}

	public void updateListing(ShopListing l) {
		update("UPDATE shop_listings SET amount=?, price=?, stock=?, position=? WHERE id=?",
				l.amount, l.price, l.stock, l.position, l.id);
	}

	public void deleteListing(long id) {
		update("DELETE FROM shop_listings WHERE id=?", id);
	}

	// ---------------------------------------------------------------- negozi globali

	public List<AdminShop> loadAdminShops() {
		Map<String, AdminShop> shops = new LinkedHashMap<>();
		for (AdminShop s : query("SELECT * FROM admin_shops ORDER BY position, id", rs -> {
			byte[] icon = rs.getBytes("icon");
			return new AdminShop(rs.getString("id"), rs.getString("display_name"),
					icon == null ? null : ItemCodec.decode(icon), rs.getInt("position"));
		})) shops.put(s.id, s);
		for (AdminShopItem i : query("SELECT * FROM admin_shop_items ORDER BY shop_id, position, id", rs ->
				new AdminShopItem(rs.getLong("id"), rs.getString("shop_id"), item(rs, "item"), rs.getInt("amount"),
						rs.getLong("buy_price"), rs.getLong("sell_price"), rs.getInt("position")))) {
			AdminShop s = shops.get(i.shopId);
			if (s != null && !i.item.isEmpty()) s.items.add(i);
		}
		return new ArrayList<>(shops.values());
	}

	public void insertAdminShop(AdminShop s) {
		update("INSERT INTO admin_shops(id, display_name, icon, position) VALUES (?,?,?,?)",
				s.id, s.displayName, s.icon == null ? null : ItemCodec.encode(s.icon), s.position);
	}

	public void updateAdminShop(AdminShop s) {
		update("UPDATE admin_shops SET display_name=?, icon=?, position=? WHERE id=?",
				s.displayName, s.icon == null ? null : ItemCodec.encode(s.icon), s.position, s.id);
	}

	public void deleteAdminShop(String id) {
		update("DELETE FROM admin_shops WHERE id=?", id);
	}

	public long insertAdminItem(String shopId, ItemStack item, int amount, long buy, long sell, int position) {
		return insert("INSERT INTO admin_shop_items(shop_id, item, amount, buy_price, sell_price, position) VALUES (?,?,?,?,?,?)",
				shopId, item, amount, buy, sell, position);
	}

	public void updateAdminItem(AdminShopItem i) {
		update("UPDATE admin_shop_items SET amount=?, buy_price=?, sell_price=?, position=? WHERE id=?",
				i.amount, i.buyPrice, i.sellPrice, i.position, i.id);
	}

	public void deleteAdminItem(long id) {
		update("DELETE FROM admin_shop_items WHERE id=?", id);
	}

	// ---------------------------------------------------------------- aste

	private static Auction auction(ResultSet rs) throws SQLException {
		return new Auction(rs.getLong("id"), uuid(rs.getString("seller")), rs.getString("seller_name"), item(rs, "item"),
				rs.getInt("quantity"), rs.getLong("start_price"), rs.getLong("current_bid"), uuid(rs.getString("bidder")),
				rs.getString("bidder_name"), rs.getInt("bids"), rs.getLong("created"), rs.getLong("ends_at"),
				Auction.Status.valueOf(rs.getString("status")));
	}

	public List<Auction> loadActiveAuctions() {
		return query("SELECT * FROM auctions WHERE status='ACTIVE' ORDER BY ends_at", Database::auction);
	}

	public long insertAuction(UUID seller, String sellerName, ItemStack item, int quantity, long startPrice, long created, long endsAt) {
		return insert("INSERT INTO auctions(seller, seller_name, item, quantity, start_price, created, ends_at, status) "
				+ "VALUES (?,?,?,?,?,?,?,'ACTIVE')", seller, sellerName, item, quantity, startPrice, created, endsAt);
	}

	public void updateAuction(Auction a) {
		update("UPDATE auctions SET current_bid=?, bidder=?, bidder_name=?, bids=?, ends_at=?, status=? WHERE id=?",
				a.currentBid, a.bidder == null ? null : a.bidder.toString(), a.bidderName, a.bids, a.endsAt, a.status.name(), a.id);
	}

	// ---------------------------------------------------------------- oggetti da ritirare

	public List<CollectionEntry> collection(UUID owner) {
		return query("SELECT * FROM collection WHERE owner=? ORDER BY id", rs -> new CollectionEntry(rs.getLong("id"),
				uuid(rs.getString("owner")), item(rs, "item"), rs.getInt("count"), rs.getString("source"), rs.getLong("created")), owner);
	}

	public int collectionCount(UUID owner) {
		return query("SELECT COUNT(*) FROM collection WHERE owner=?", rs -> rs.getInt(1), owner).getFirst();
	}

	public long insertCollection(UUID owner, ItemStack item, int count, String source) {
		return insert("INSERT INTO collection(owner, item, count, source, created) VALUES (?,?,?,?,?)",
				owner, item, count, source, System.currentTimeMillis());
	}

	public void updateCollectionCount(long id, int count) {
		if (count <= 0) update("DELETE FROM collection WHERE id=?", id);
		else update("UPDATE collection SET count=? WHERE id=?", count, id);
	}

	// ---------------------------------------------------------------- trade escrow

	public long insertEscrow(UUID owner, ItemStack item, int count) {
		return insert("INSERT INTO trade_escrow(owner, item, count, created) VALUES (?,?,?,?)",
				owner, item, count, System.currentTimeMillis());
	}

	public void updateEscrowCount(long id, int count) {
		if (count <= 0) update("DELETE FROM trade_escrow WHERE id=?", id);
		else update("UPDATE trade_escrow SET count=? WHERE id=?", count, id);
	}

	/**
	 * Moves leftover escrow rows (trades interrupted by a crash) to their owners' collection box.
	 * Returns the number of rows recovered.
	 */
	public int recoverEscrow(String source) {
		record Row(long id, UUID owner, ItemStack item, int count) {}
		List<Row> rows = query("SELECT * FROM trade_escrow ORDER BY id", rs -> new Row(rs.getLong("id"),
				uuid(rs.getString("owner")), item(rs, "item"), rs.getInt("count")));
		if (rows.isEmpty()) return 0;
		transaction(() -> {
			for (Row r : rows) {
				if (!r.item().isEmpty()) insertCollection(r.owner(), r.item(), r.count(), source);
				update("DELETE FROM trade_escrow WHERE id=?", r.id());
			}
		});
		return rows.size();
	}

	// ---------------------------------------------------------------- pagamenti in sospeso

	public void addPendingPayment(UUID owner, String ownerName, long amount, String reason) {
		insert("INSERT INTO pending_payments(owner, owner_name, amount, reason, created) VALUES (?,?,?,?,?)",
				owner, ownerName == null ? "" : ownerName, amount, reason, System.currentTimeMillis());
	}

	public List<PendingPayment> pendingPayments(UUID owner) {
		return query("SELECT * FROM pending_payments WHERE owner=? ORDER BY id", rs -> new PendingPayment(rs.getLong("id"),
				uuid(rs.getString("owner")), rs.getString("owner_name"), rs.getLong("amount"), rs.getString("reason")), owner);
	}

	public void deletePendingPayment(long id) {
		update("DELETE FROM pending_payments WHERE id=?", id);
	}

	// ---------------------------------------------------------------- registro transazioni

	public void log(String type, UUID actor, String actorName, UUID target, String targetName, String item, long quantity, long amount) {
		if (!dev.economymod.config.ModConfig.get().logTransactions) return;
		try {
			insert("INSERT INTO transactions(time, type, actor, actor_name, target, target_name, item, quantity, amount) "
							+ "VALUES (?,?,?,?,?,?,?,?,?)", System.currentTimeMillis(), type,
					actor == null ? null : actor.toString(), actorName, target == null ? null : target.toString(), targetName,
					item, quantity, amount);
		} catch (DbException e) {
			EconomyMod.LOGGER.error("Unable to log transaction {}", type, e);
		}
	}

	public List<LogEntry> recentLog(UUID player, int limit) {
		RowMapper<LogEntry> m = rs -> new LogEntry(rs.getLong("time"), rs.getString("type"), rs.getString("actor_name"),
				rs.getString("target_name"), rs.getString("item"), rs.getLong("quantity"), rs.getLong("amount"));
		if (player == null) return query("SELECT * FROM transactions ORDER BY id DESC LIMIT ?", m, limit);
		return query("SELECT * FROM transactions WHERE actor=? OR target=? ORDER BY id DESC LIMIT ?", m,
				player.toString(), player.toString(), limit);
	}
}
