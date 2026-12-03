package dev.economymod.economy;

import com.mojang.authlib.GameProfile;
import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import dev.economymod.storage.Database;
import dev.economymod.util.Msg;
import eu.pb4.common.economy.api.CommonEconomy;
import eu.pb4.common.economy.api.EconomyAccount;
import eu.pb4.common.economy.api.EconomyCurrency;
import eu.pb4.common.economy.api.EconomyProvider;
import eu.pb4.common.economy.api.EconomyTransaction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigInteger;
import java.util.UUID;

/**
 * Ponte verso la valuta (Savs Common Economy tramite la Common Economy API).
 * Tutti gli importi interni sono {@code long} nell'unità grezza della valuta (per Savs: centesimi);
 * la conversione da/verso testo la fa la valuta stessa.
 */
public final class Eco {
	private Eco() {}

	/** Esito di un prelievo. */
	public record Result(boolean success, Component message) {
		static Result ok() {
			return new Result(true, Component.empty());
		}

		static Result fail(String text) {
			return new Result(false, Component.literal(text));
		}
	}

	private static MinecraftServer server;

	public static void init(MinecraftServer srv) {
		server = srv;
		EconomyCurrency c = currency();
		if (c == null) {
			EconomyMod.LOGGER.error("Currency '{}' of provider '{}' not found: make sure Savs Common Economy is installed "
					+ "and check 'economyProvider'/'currency' in config/economymod.json", ModConfig.get().currency, ModConfig.get().economyProvider);
		} else {
			EconomyMod.LOGGER.info("Using currency: {} ({})", c.id(), c.provider().id());
		}
	}

	public static MinecraftServer server() {
		return server;
	}

	public static EconomyProvider provider() {
		EconomyProvider p = null;
		try {
			p = CommonEconomy.getProvider(ModConfig.get().economyProvider);
		} catch (Exception ignored) {
		}
		if (p == null && !CommonEconomy.providers().isEmpty()) p = CommonEconomy.providers().iterator().next();
		return p;
	}

	public static EconomyCurrency currency() {
		if (server == null) return null;
		Identifier id = Identifier.tryParse(ModConfig.get().currency);
		EconomyCurrency c = id != null ? CommonEconomy.getCurrency(server, id) : null;
		if (c == null) {
			EconomyProvider p = provider();
			if (p != null && !p.getCurrencies(server).isEmpty()) c = p.getCurrencies(server).iterator().next();
		}
		return c;
	}

	public static boolean available() {
		return currency() != null;
	}

	// ---------------- Formattazione ----------------

	public static String format(long amount) {
		EconomyCurrency c = currency();
		if (c == null) return String.valueOf(amount);
		try {
			return c.formatValue(BigInteger.valueOf(amount), true);
		} catch (Exception e) {
			return String.valueOf(amount);
		}
	}

	/**
	 * Normalizza un importo scritto dall'utente o prodotto da {@link #format}: accetta "12,50", "12.50",
	 * "$1.234,56", "1,234.56". Il separatore decimale è l'ultimo tra punto e virgola; l'altro è delle migliaia.
	 * Necessario perché Savs formatta con la virgola (locale italiano) ma il suo parser la scarta,
	 * trasformando "12,50" in 1250.
	 */
	static String normalize(String text) {
		String s = text.trim().replaceAll("[^0-9.,\\-]", "");
		int dot = s.lastIndexOf('.'), comma = s.lastIndexOf(',');
		if (dot >= 0 && comma >= 0) {
			if (comma > dot) s = s.replace(".", "").replace(',', '.');
			else s = s.replace(",", "");
		} else if (comma >= 0) {
			s = s.replace(',', '.');
		}
		// Più punti rimasti (es. "1.234.567"): sono separatori delle migliaia
		if (s.indexOf('.') != s.lastIndexOf('.')) s = s.replace(".", "");
		return s;
	}

	/** Converte un importo testuale ("10", "2,50", "2.50") nell'unità grezza; -1 se non valido o non positivo. */
	public static long parse(String text) {
		EconomyCurrency c = currency();
		if (c == null || text == null || text.isBlank()) return -1;
		String norm = normalize(text);
		if (!norm.matches("-?\\d+(\\.\\d+)?")) return -1;
		try {
			BigInteger v = c.parseValue(norm);
			if (v == null || v.signum() < 0 || v.bitLength() > 62) return -1;
			return v.longValue();
		} catch (Exception e) {
			return -1;
		}
	}

	/** Come {@link #parse} ma con un valore di riserva (per i valori della config). */
	public static long parseOr(String text, long fallback) {
		long v = parse(text);
		return v < 0 ? fallback : v;
	}

	/** Valore grezzo di "1" unità di valuta (per Savs: 100). */
	public static long unit() {
		long u = parse("1");
		return u > 0 ? u : 1;
	}

	// ---------------- Conti ----------------

	private static EconomyAccount account(UUID id, String name) {
		EconomyCurrency c = currency();
		if (c == null || server == null) return null;
		try {
			return c.provider().getDefaultAccount(server, new GameProfile(id, name == null ? "" : name), c);
		} catch (Exception e) {
			EconomyMod.LOGGER.error("Unable to get the account of {} ({})", name, id, e);
			return null;
		}
	}

	public static long balance(ServerPlayer player) {
		EconomyAccount a = account(player.getUUID(), player.getPlainTextName());
		if (a == null) return 0;
		BigInteger b = a.balance();
		return b.bitLength() > 62 ? Long.MAX_VALUE : b.longValue();
	}

	public static boolean has(ServerPlayer player, long amount) {
		return balance(player) >= amount;
	}

	/** Preleva denaro da un giocatore online. */
	public static Result withdraw(ServerPlayer player, long amount) {
		if (amount <= 0) return Result.ok();
		EconomyAccount a = account(player.getUUID(), player.getPlainTextName());
		if (a == null) return Result.fail("Economy system unavailable.");
		try {
			EconomyTransaction t = a.decreaseBalance(BigInteger.valueOf(amount));
			if (t.isSuccessful()) return Result.ok();
			return new Result(false, Component.literal("Insufficient funds: you need " + format(amount)
					+ ", you have " + format(balance(player)) + "."));
		} catch (Exception e) {
			EconomyMod.LOGGER.error("Withdrawal of {} from {} failed", amount, player.getPlainTextName(), e);
			return Result.fail("Economy system error.");
		}
	}

	/**
	 * Versa denaro a un giocatore, anche offline. Se il provider rifiuta, l'importo viene salvato come
	 * pagamento in sospeso e riprovato al prossimo accesso del giocatore: il denaro non si perde mai.
	 */
	public static boolean deposit(UUID id, String name, long amount, String reason) {
		if (amount <= 0) return true;
		if (tryDeposit(id, name, amount)) return true;
		Database.get().addPendingPayment(id, name, amount, reason);
		EconomyMod.LOGGER.warn("Deposit of {} to {} failed, saved as pending payment", amount, name);
		return false;
	}

	private static boolean tryDeposit(UUID id, String name, long amount) {
		EconomyAccount a = account(id, name);
		if (a == null) return false;
		try {
			return a.increaseBalance(BigInteger.valueOf(amount)).isSuccessful();
		} catch (Exception e) {
			EconomyMod.LOGGER.error("Deposit of {} to {} failed", amount, name, e);
			return false;
		}
	}

	/** Riprova i pagamenti in sospeso di un giocatore (all'accesso). */
	public static void flushPending(ServerPlayer player) {
		for (Database.PendingPayment p : Database.get().pendingPayments(player.getUUID())) {
			if (tryDeposit(player.getUUID(), player.getPlainTextName(), p.amount())) {
				Database.get().deletePendingPayment(p.id());
				player.sendSystemMessage(Msg.ok("Received " + format(p.amount()) + " (" + p.reason() + ")."));
			}
		}
	}

	/** Importo trattenuto come tassa (arrotondato per difetto). */
	public static long tax(long amount, double percent) {
		if (percent <= 0) return 0;
		return (long) Math.floor(amount * Math.min(percent, 100.0) / 100.0);
	}
}
