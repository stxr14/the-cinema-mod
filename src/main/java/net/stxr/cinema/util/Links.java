package net.stxr.cinema.util;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Turns what a player types or pastes into a YouTube video id (and start time), when it is one. */
public final class Links {
	private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{11}");

	private Links() {}

	public record Target(String id, int start) {}

	public static boolean isId(String s) {
		return s != null && ID.matcher(s).matches();
	}

	public static Optional<Target> parse(String input) {
		if (input == null) return Optional.empty();
		String s = input.trim();
		// A bare id is 11 letters/digits/-/_ and, to tell it from a word, has a digit, a capital or a - / _ in it.
		if (isId(s) && !s.matches("[a-z]+")) return Optional.of(new Target(s, 0));
		if (s.contains(" ")) return Optional.empty();
		if (!s.contains("://")) s = "https://" + s;
		URI uri;
		try {
			uri = URI.create(s);
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
		String path = uri.getRawPath() == null ? "" : uri.getRawPath();
		String query = uri.getRawQuery() == null ? "" : uri.getRawQuery();
		String id = null;
		if (host.equals("youtu.be")) {
			id = first(path);
		} else if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtube-nocookie.com") || host.endsWith(".youtube-nocookie.com")) {
			if (path.equals("/watch")) id = param(query, "v");
			else for (String kind : new String[] { "/shorts/", "/live/", "/embed/", "/v/" }) if (path.startsWith(kind)) id = first(path.substring(kind.length() - 1));
		}
		if (!isId(id)) return Optional.empty();
		int start = 0;
		String t = param(query, "t");
		if (t == null) t = param(query, "start");
		if (t != null) {
			try {
				start = (int) Time.parse(t);
			} catch (IllegalArgumentException ignored) {
				// a start time we can't read: from the beginning
			}
		}
		return Optional.of(new Target(id, start));
	}

	private static String first(String path) {
		String p = path.startsWith("/") ? path.substring(1) : path;
		int slash = p.indexOf('/');
		return slash < 0 ? p : p.substring(0, slash);
	}

	private static String param(String query, String name) {
		for (String part : query.split("&")) {
			int eq = part.indexOf('=');
			if (eq > 0 && part.substring(0, eq).equals(name)) return part.substring(eq + 1);
		}
		return null;
	}
}
