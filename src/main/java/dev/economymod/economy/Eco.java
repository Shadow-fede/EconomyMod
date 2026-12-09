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
 * Bridge to the currency (Savs Common Economy through the Common Economy API).
 * All internal amounts are {@code long} in the currency's raw unit (for Savs: cents);
 * conversion from/to text is done by the currency itself.
 */
public final class Eco {
	private Eco() {}

	/** Result of a withdrawal. */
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

	// ---------------- Formatting ----------------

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
	 * Normalizes an amount typed by the user or produced by {@link #format}: accepts "12,50", "12.50",
	 * "$1.234,56", "1,234.56". The decimal separator is the last of dot and comma; the other one separates thousands.
	 * Needed because Savs formats with a comma (Italian locale) but its parser drops it,
	 * turning "12,50" into 1250.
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
		// Several dots left (e.g. "1.234.567"): they are thousands separators
		if (s.indexOf('.') != s.lastIndexOf('.')) s = s.replace(".", "");
		return s;
	}

	/** Parses a text amount ("10", "2,50", "2.50") into the raw unit; -1 if invalid or not positive. */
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

	/** Like {@link #parse} but with a fallback value (for config values). */
	public static long parseOr(String text, long fallback) {
		long v = parse(text);
		return v < 0 ? fallback : v;
	}

	/** Raw value of "1" currency unit (for Savs: 100). */
	public static long unit() {
		long u = parse("1");
		return u > 0 ? u : 1;
	}

	// ---------------- Accounts ----------------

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

	/** Balance of any player, online or offline (raw unit). */
	public static long balance(UUID id, String name) {
		EconomyAccount a = account(id, name);
		if (a == null) return 0;
		try {
			BigInteger b = a.balance();
			return b.bitLength() > 62 ? Long.MAX_VALUE : b.longValue();
		} catch (Exception e) {
			EconomyMod.LOGGER.error("Unable to read the balance of {} ({})", name, id, e);
			return 0;
		}
	}

	public static boolean has(ServerPlayer player, long amount) {
		return balance(player) >= amount;
	}

	/** Withdraws money from an online player. */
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
	 * Deposits money to a player, even offline. If the provider refuses, the amount is saved as a
	 * pending payment and retried at the player's next login: money is never lost.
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

	/** Retries a player's pending payments (on login). */
	public static void flushPending(ServerPlayer player) {
		for (Database.PendingPayment p : Database.get().pendingPayments(player.getUUID())) {
			if (tryDeposit(player.getUUID(), player.getPlainTextName(), p.amount())) {
				Database.get().deletePendingPayment(p.id());
				player.sendSystemMessage(Msg.ok("Received " + format(p.amount()) + " (" + p.reason() + ")."));
			}
		}
	}

	/** Amount withheld as tax (rounded down). */
	public static long tax(long amount, double percent) {
		if (percent <= 0) return 0;
		return (long) Math.floor(amount * Math.min(percent, 100.0) / 100.0);
	}
}
