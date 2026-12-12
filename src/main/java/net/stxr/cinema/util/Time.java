package net.stxr.cinema.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reading and writing video times: "1:23", "1:02:03", "90", "1m30s"; seeks may start with + or -. */
public final class Time {
	private static final Pattern UNITS = Pattern.compile("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?");

	private Time() {}

	public record Seek(double seconds, boolean relative) {}

	public static double parse(String text) {
		String s = text == null ? "" : text.trim().toLowerCase(java.util.Locale.ROOT);
		if (s.isEmpty()) throw new IllegalArgumentException("No time given");
		if (s.matches("\\d+(\\.\\d+)?")) return Double.parseDouble(s);
		if (s.matches("\\d+(:\\d{1,2}){1,2}")) {
			String[] p = s.split(":");
			double total = 0;
			for (int i = 0; i < p.length; i++) {
				int n = Integer.parseInt(p[i]);
				if (i > 0 && n >= 60) throw new IllegalArgumentException("Not a time: " + text);
				total = total * 60 + n;
			}
			return total;
		}
		Matcher m = UNITS.matcher(s);
		if (m.matches() && (m.group(1) != null || m.group(2) != null || m.group(3) != null)) {
			return num(m.group(1)) * 3600 + num(m.group(2)) * 60 + num(m.group(3));
		}
		throw new IllegalArgumentException("Not a time: " + text);
	}

	public static Seek seek(String text) {
		String s = text == null ? "" : text.trim();
		if (s.startsWith("+")) return new Seek(parse(s.substring(1)), true);
		if (s.startsWith("-")) return new Seek(-parse(s.substring(1)), true);
		return new Seek(parse(s), false);
	}

	public static String format(double seconds) {
		if (seconds < 0 || Double.isNaN(seconds)) return "--:--";
		long t = (long) seconds;
		long h = t / 3600, m = t / 60 % 60, s = t % 60;
		return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
	}

	private static int num(String g) {
		return g == null ? 0 : Integer.parseInt(g);
	}
}
