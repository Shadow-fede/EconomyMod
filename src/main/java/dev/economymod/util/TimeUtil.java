package dev.economymod.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TimeUtil {
	private TimeUtil() {}

	private static final Pattern PART = Pattern.compile("(\\d+)(mo|w|d|h|m|s)");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

	/** Parses "1d12h", "30m", "2h", "90" (minutes) into milliseconds; -1 if invalid. */
	public static long parseDuration(String text) {
		String s = text.trim().toLowerCase(Locale.ROOT);
		if (s.matches("\\d+")) return Long.parseLong(s) * 60_000L;
		Matcher m = PART.matcher(s);
		long total = 0;
		int end = 0;
		while (m.find()) {
			if (m.start() != end) return -1;
			end = m.end();
			long n = Long.parseLong(m.group(1));
			total += switch (m.group(2)) {
				case "mo" -> n * 30L * 86_400_000L;
				case "w" -> n * 7L * 86_400_000L;
				case "d" -> n * 86_400_000L;
				case "h" -> n * 3_600_000L;
				case "m" -> n * 60_000L;
				default -> n * 1000L;
			};
		}
		return end == s.length() && end > 0 ? total : -1;
	}

	/** Human-readable duration: "1d 4h", "12m 30s". */
	public static String format(long millis) {
		if (millis <= 0) return "0s";
		long s = millis / 1000;
		long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60, sec = s % 60;
		if (d > 0) return d + "d " + h + "h";
		if (h > 0) return h + "h " + m + "m";
		if (m > 0) return m + "m " + sec + "s";
		return sec + "s";
	}

	/** Readable duration in minutes (for the auction options). */
	public static String formatMinutes(long minutes) {
		return format(minutes * 60_000L);
	}

	public static String date(long epochMillis) {
		return DATE.format(Instant.ofEpochMilli(epochMillis));
	}
}
