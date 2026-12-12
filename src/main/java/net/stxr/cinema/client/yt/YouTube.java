package net.stxr.cinema.client.yt;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.util.FeedParser;
import net.stxr.cinema.util.Video;

/** Everything the mod asks YouTube, through yt-dlp on this PC with the player's own sign-in. */
public final class YouTube {
	public static final ExecutorService WORKER = Executors.newCachedThreadPool(r -> {
		Thread t = new Thread(r, "Cinema worker");
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		return t;
	});

	private YouTube() {}

	public enum Feed {
		HOME("Home", ":ytrec"),
		SEARCH("Search", null),
		SUBSCRIPTIONS("Subscriptions", ":ytsubs"),
		LIKED("Liked", ":ytfav"),
		WATCH_LATER("Watch Later", ":ytwatchlater"),
		HISTORY("History", ":ythistory");

		public final String label;
		final String source;

		Feed(String label, String source) {
			this.label = label;
			this.source = source;
		}
	}

	/** A problem worth showing the player, already in plain words. */
	public static final class Problem extends RuntimeException {
		public final boolean signIn;

		public Problem(String message, boolean signIn) {
			super(message, null, false, false);
			this.signIn = signIn;
		}
	}

	/** A video ready to play: where its picture and sound streams are, and what the player must send with them. */
	public record Stream(Video video, String videoUrl, String audioUrl, Map<String, String> headers, int width, int height, double fps, boolean live) {}

	private record Cached<T>(T value, long at) {}

	private static final Map<String, Cached<List<Video>>> feeds = new ConcurrentHashMap<>();
	private static final Map<String, Cached<Stream>> streams = new ConcurrentHashMap<>();

	public static CompletableFuture<List<Video>> feed(Feed feed, String query) {
		return feed(feed, query, 40);
	}

	public static CompletableFuture<List<Video>> feed(Feed feed, String query, int count) {
		String source = feed == Feed.SEARCH ? "ytsearch" + count + ":" + query : feed.source;
		String key = source + "#" + count;
		Cached<List<Video>> c = feeds.get(key);
		if (c != null && System.currentTimeMillis() - c.at() < 120_000) return CompletableFuture.completedFuture(c.value());
		return Tools.ensure().thenApplyAsync(ok -> {
			needTools(ok);
			List<String> args = new ArrayList<>(List.of("--flat-playlist", "-J", "--playlist-end", String.valueOf(count)));
			Result r = run(args, source, 90);
			if (r.json() == null) throw new Problem(explain(r.error(), "Couldn't load " + feed.label + "."), isSignIn(r.error()));
			List<Video> list = FeedParser.parse(r.json());
			feeds.put(key, new Cached<>(list, System.currentTimeMillis()));
			return list;
		}, WORKER);
	}

	/** Forgets cached feeds (after signing in or out). */
	public static void forget() {
		feeds.clear();
		streams.clear();
	}

	/** Looks up a video's streams at no more than {@code height} lines. */
	public static CompletableFuture<Stream> stream(String id, int height) {
		String key = id + "@" + height;
		Cached<Stream> c = streams.get(key);
		if (c != null && System.currentTimeMillis() - c.at() < 4 * 3600_000L) return CompletableFuture.completedFuture(c.value());
		return Tools.ensure().thenApplyAsync(ok -> {
			needTools(ok);
			List<String> args = new ArrayList<>(List.of("--no-playlist", "-J", "-f", "bv*+ba/b", "-S", "res:" + height + ",fps,vcodec:vp9,acodec:opus",
					"--remote-components", "ejs:github"));
			if (Tools.deno != null) args.addAll(List.of("--js-runtimes", "deno:" + Tools.deno));
			Result r = run(args, "https://www.youtube.com/watch?v=" + id, 120);
			if (r.json() == null) throw new Problem(explain(r.error(), "Couldn't load that video."), isSignIn(r.error()));
			Stream s = parseStream(id, r.json());
			streams.put(key, new Cached<>(s, System.currentTimeMillis()));
			return s;
		}, WORKER);
	}

	static Stream parseStream(String id, String json) {
		JsonObject o = JsonParser.parseString(json).getAsJsonObject();
		String title = str(o, "title", "YouTube video"), channel = str(o, "channel", str(o, "uploader", ""));
		double duration = o.has("duration") && o.get("duration").isJsonPrimitive() ? o.get("duration").getAsDouble() : 0;
		boolean live = o.has("is_live") && o.get("is_live").isJsonPrimitive() && o.get("is_live").getAsBoolean();
		String v = null, a = null;
		int w = 1920, h = 1080;
		double fps = 30;
		Map<String, String> headers = new LinkedHashMap<>();
		List<JsonObject> parts = new ArrayList<>();
		if (o.has("requested_formats") && o.get("requested_formats").isJsonArray()) {
			for (JsonElement e : o.getAsJsonArray("requested_formats")) parts.add(e.getAsJsonObject());
		} else {
			parts.add(o);
		}
		for (JsonObject f : parts) {
			String url = str(f, "url", null);
			if (url == null) continue;
			boolean hasVideo = !"none".equals(str(f, "vcodec", "none")) || parts.size() == 1;
			boolean hasAudio = !"none".equals(str(f, "acodec", "none")) || parts.size() == 1;
			if (hasVideo && v == null) {
				v = url;
				if (f.has("width") && f.get("width").isJsonPrimitive()) w = f.get("width").getAsInt();
				if (f.has("height") && f.get("height").isJsonPrimitive()) h = f.get("height").getAsInt();
				if (f.has("fps") && f.get("fps").isJsonPrimitive()) fps = f.get("fps").getAsDouble();
			}
			if (hasAudio && a == null) a = url;
			if (f.has("http_headers") && f.get("http_headers").isJsonObject()) {
				for (var e : f.getAsJsonObject("http_headers").entrySet()) headers.putIfAbsent(e.getKey(), e.getValue().getAsString());
			}
		}
		if (v == null && a == null) throw new Problem("YouTube didn't give a playable stream for that video.", false);
		return new Stream(new Video(id, title, channel, live ? 0 : duration), v, a, headers, w, h, fps, live);
	}

	private static String str(JsonObject o, String key, String fallback) {
		JsonElement e = o.get(key);
		return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
	}

	private static void needTools(Boolean ok) {
		if (ok == null || !ok) {
			throw new Problem(Tools.needsConsent() ? "The video tools aren't installed yet. Type /tv tools to install them." : "The video tools (ffmpeg, yt-dlp) are missing.", false);
		}
	}

	record Result(String json, String error) {}

	/** Runs yt-dlp with the player's sign-in. Returns its JSON output, or the error it gave. */
	static Result run(List<String> args, String target, int timeoutSeconds) {
		List<String> cmd = new ArrayList<>(List.of(Tools.ytDlp.toString(), "--ignore-config", "--no-warnings", "--socket-timeout", "20"));
		cmd.addAll(args);
		cmd.addAll(Login.args());
		cmd.addAll(List.of("--", target));
		try {
			ProcessBuilder pb = new ProcessBuilder(cmd);
			pb.environment().put("PYTHONIOENCODING", "utf-8");
			Path err = Files.createTempFile("cinema-ytdlp", ".log");
			pb.redirectError(err.toFile());
			Process p = pb.start();
			p.getOutputStream().close();
			StringBuilder out = new StringBuilder();
			CompletableFuture<Void> reader = CompletableFuture.runAsync(() -> {
				try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
					char[] buf = new char[65536];
					for (int n; (n = in.read(buf)) > 0;) out.append(buf, 0, n);
				} catch (Exception ignored) {
					// stopped
				}
			}, WORKER);
			if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return new Result(null, "timed out");
			}
			reader.join();
			String error = null;
			for (String line : Files.readAllLines(err, StandardCharsets.UTF_8)) if (line.startsWith("ERROR:")) error = line.substring(6).trim();
			Files.deleteIfExists(err);
			String json = out.toString().trim();
			return new Result(p.exitValue() == 0 && json.startsWith("{") ? json : null, error == null && p.exitValue() != 0 ? "yt-dlp stopped (" + p.exitValue() + ")" : error);
		} catch (Exception e) {
			CinemaMod.LOG.warn("yt-dlp failed", e);
			return new Result(null, e.getMessage());
		}
	}

	static boolean isSignIn(String error) {
		if (error == null) return false;
		String e = error.toLowerCase();
		return e.contains("sign in") || e.contains("not a bot") || e.contains("cookie") || e.contains("login") || e.contains("logged");
	}

	/** Turns a yt-dlp error into a sentence for the player. */
	static String explain(String error, String fallback) {
		if (error == null || error.isBlank()) return fallback;
		String e = error.replaceFirst("^\\[[^\\]]*\\]\\s*", "").replaceFirst("^[A-Za-z0-9_-]{11}:\\s*", "");
		String low = e.toLowerCase();
		if (low.contains("dpapi") || low.contains("decrypt")) return "Couldn't read your browser's YouTube sign-in. Close the browser completely and type /tv signin again, or sign in with Firefox.";
		if (low.contains("could not find") && low.contains("cookies")) return "Couldn't find that browser's sign-in. Open it once, sign in to YouTube, then type /tv signin again.";
		if (low.contains("cookie")) return "Your YouTube sign-in couldn't be read. Type /tv signin again.";
		if (low.contains("not a bot") || low.contains("sign in to confirm") || low.contains("login required") || low.contains("logged in")) {
			return "YouTube wants you signed in. Type /tv signin.";
		}
		if (low.contains("private video")) return "That video is private.";
		if (low.contains("members-only") || low.contains("join this channel")) return "That video is for channel members only.";
		if (low.contains("age")) return "That video is age-restricted.";
		if (low.contains("unavailable") || low.contains("removed")) return "That video isn't available.";
		if (low.contains("timed out") || low.contains("unable to download") || low.contains("getaddrinfo")) return "Couldn't reach YouTube. Check your internet.";
		int cut = e.indexOf(". ");
		return "YouTube said: " + (cut > 0 ? e.substring(0, cut + 1) : e);
	}

	public static String message(Throwable t) {
		Throwable c = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
		return c instanceof Problem ? c.getMessage() : "Something went wrong: " + c.getMessage();
	}

	public static boolean wantsSignIn(Throwable t) {
		Throwable c = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
		return c instanceof Problem p && p.signIn;
	}
}
