package net.stxr.cinema.client.yt;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.client.Chat;
import net.stxr.cinema.client.Settings;

/**
 * Signing in to YouTube. The usual way is the sign-in window (see {@link SignInWindow}): the player signs in to
 * YouTube in a separate window of their own browser and closes it, and the mod keeps that sign-in in
 * .minecraft/cinema/youtube-login.txt. Firefox users can instead let yt-dlp read Firefox's sign-in directly.
 * Nothing leaves this PC except the requests to YouTube and Google themselves.
 */
public final class Login {
	/** Where a sign-in is up to, for the remote. */
	public enum Phase { IDLE, WINDOW, SAVING, CHECKING }

	private static final boolean DEV = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment();

	private static volatile Phase phase = Phase.IDLE;
	private static volatile String problem = "";
	private static volatile String using = "";
	private static volatile boolean cancelled;
	private static volatile Process window;

	private Login() {}

	public static Phase phase() {
		return phase;
	}

	public static boolean busy() {
		return phase != Phase.IDLE;
	}

	/** What went wrong with the last sign-in, for the remote ("" when nothing did). */
	public static String problem() {
		return problem;
	}

	/** The browser the sign-in in progress uses, as people write it ("Chrome"). */
	public static String using() {
		return nice(using);
	}

	static String nice(String browser) {
		return switch (browser) {
			case "chrome" -> "Chrome";
			case "edge" -> "Edge";
			case "brave" -> "Brave";
			case "chromium" -> "Chromium";
			case "firefox" -> "Firefox";
			default -> browser;
		};
	}

	/** Names /tv signin takes: each Chromium browser found (for the sign-in window), and Firefox when it's installed. */
	public static List<String> browsers() {
		List<String> out = new ArrayList<>(SignInWindow.browsers().keySet());
		if (hasFirefox()) out.add("firefox");
		return out;
	}

	public static boolean hasFirefox() {
		return firefoxDir() != null;
	}

	static Path jar() {
		return Settings.folder().resolve("youtube-login.txt");
	}

	private static Path profile() {
		return Settings.folder().resolve("browser");
	}

	public static String browserName() {
		return Settings.get("youtube.browser", "");
	}

	/** How the player signed in, for /tv account. */
	public static String how() {
		String b = browserName();
		return b.equals("firefox") ? "Firefox's sign-in" : "the " + nice(b) + " sign-in window";
	}

	public static String account() {
		return Settings.get("youtube.account", "");
	}

	/** Signed in and checked: the mod plays videos only then. */
	public static boolean signedIn() {
		// Development runs (gradlew runClient) can test playback without a real account; released jars always need one.
		if (DEV && Boolean.getBoolean("cinema.dev.noSignIn")) return true;
		return Boolean.parseBoolean(Settings.get("youtube.verified", "false")) && (firefoxSpec() != null || Files.isRegularFile(jar()));
	}

	/** The yt-dlp arguments that sign in. */
	public static List<String> args() {
		List<String> out = new ArrayList<>();
		String f = firefoxSpec();
		if (f != null) out.addAll(List.of("--cookies-from-browser", f));
		if (f != null || Files.isRegularFile(jar())) out.addAll(List.of("--cookies", jar().toString()));
		return out;
	}

	private static String firefoxDir() {
		String home = System.getProperty("user.home", "");
		List<Path> places = Tools.WINDOWS
				? List.of(Path.of(System.getenv().getOrDefault("APPDATA", ""), "Mozilla", "Firefox", "Profiles"))
				: List.of(Path.of(home, ".mozilla", "firefox"), Path.of(home, "snap", "firefox", "common", ".mozilla", "firefox"),
						Path.of(home, ".var", "app", "org.mozilla.firefox", ".mozilla", "firefox"));
		for (Path p : places) if (Files.isDirectory(p)) return p.toString();
		return null;
	}

	/** "firefox:<profiles>" when the player chose Firefox and it's still here. */
	private static String firefoxSpec() {
		if (!"firefox".equals(browserName())) return null;
		String dir = firefoxDir();
		return dir == null ? null : "firefox:" + dir;
	}

	/**
	 * Signs in: with no name, or a Chromium browser's name, opens the sign-in window; with "firefox", reads Firefox's
	 * sign-in. Progress shows in the remote and in chat.
	 */
	public static CompletableFuture<Boolean> signIn(String name) {
		String key = name == null ? "" : name.toLowerCase(Locale.ROOT).replace(" ", "");
		CinemaMod.LOG.info("Sign-in requested ({})", key.isEmpty() ? "default" : key);
		if (busy()) {
			if (phase == Phase.WINDOW) Chat.say("The sign-in window is open: sign in to YouTube there, then close it.");
			else Chat.say("Already signing in...");
			return CompletableFuture.completedFuture(false);
		}
		if (key.equals("firefox")) {
			if (!hasFirefox()) return failed("Couldn't find Firefox on this PC.");
			return withFirefox();
		}
		Map<String, Path> found = SignInWindow.browsers();
		if (!key.isEmpty() && !found.containsKey(key)) {
			return failed("Couldn't find " + key + " on this PC." + (found.isEmpty() ? "" : " Try: " + String.join(", ", found.keySet()) + "."));
		}
		if (found.isEmpty()) {
			if (hasFirefox()) return withFirefox();
			return failed("The sign-in window needs Chrome, Edge, Brave or Chromium, and none were found. Install one, or sign in with Firefox.");
		}
		String which = key.isEmpty() ? found.keySet().iterator().next() : key;
		return withWindow(which, found.get(which));
	}

	/** Closes the sign-in window and stops signing in. */
	public static void cancel() {
		if (phase != Phase.WINDOW) return;
		cancelled = true;
		problem = "";
		Process w = window;
		if (w != null) w.descendants().forEach(ProcessHandle::destroy);
		if (w != null) w.destroy();
		Thread.ofVirtual().start(() -> SignInWindow.closeLeftovers(profile())); // also one Windows opened for us
	}

	private static CompletableFuture<Boolean> failed(String message) {
		problem = message;
		CinemaMod.LOG.warn("Sign-in: {}", message);
		Chat.error(message);
		return CompletableFuture.completedFuture(false);
	}

	private static boolean fail(String message) {
		failed(message);
		return false;
	}

	private static CompletableFuture<Boolean> withWindow(String which, Path exe) {
		phase = Phase.WINDOW;
		problem = "";
		using = which;
		cancelled = false;
		CinemaMod.LOG.info("Opening the sign-in window with {} ({})", nice(which), exe);
		Chat.say(Chat.text("A " + nice(which) + " window opened. Sign in to YouTube there, then close the window.").append(Chat.gray(" (stays on this PC)")));
		return CompletableFuture.supplyAsync(() -> {
			try {
				Path profile = profile();
				SignInWindow.closeLeftovers(profile);
				long started = System.currentTimeMillis();
				// the in-game test can go straight to the fallback (development runs only)
				boolean skipDirect = DEV && Boolean.getBoolean("cinema.dev.openThroughWindows");
				window = skipDirect ? null : SignInWindow.open(exe, profile);
				boolean opened = !skipDirect && SignInWindow.waitOpened(profile, 12_000, () -> cancelled);
				if (!opened && !cancelled && Tools.WINDOWS) {
					Process w = window;
					CinemaMod.LOG.warn("{} didn't open from the game ({}); asking Windows to open it", nice(which),
							w == null ? "skipped for the test" : w.isAlive() ? "it is still starting" : "it quit with code " + w.exitValue());
					SignInWindow.openThroughWindows(exe, profile);
					opened = SignInWindow.waitOpened(profile, 15_000, () -> cancelled);
				}
				if (cancelled) {
					Chat.say("Sign-in cancelled.");
					return false;
				}
				if (!opened) return fail(nice(which) + " didn't open. Close it if it's stuck, then click Sign in again, or try /tv signin with another browser.");
				CinemaMod.LOG.info("The sign-in window is open (after {} ms)", System.currentTimeMillis() - started);
				boolean closed = SignInWindow.waitClosed(profile, () -> cancelled);
				window = null;
				if (!closed) {
					if (cancelled) Chat.say("Sign-in cancelled.");
					else fail("The sign-in window was open too long. Type /tv signin to try again.");
					return false;
				}
				phase = Phase.SAVING;
				List<SignInWindow.Cookie> cookies = SignInWindow.readCookies(exe, profile());
				CinemaMod.LOG.info("Sign-in window closed: {} cookies, signed in: {}", cookies.size(), SignInWindow.signedIn(cookies));
				if (!SignInWindow.signedIn(cookies)) return fail("Didn't see a YouTube sign-in in that window. Click Sign in, sign in to YouTube, then close the window.");
				SignInWindow.save(cookies, jar());
				return finish(which);
			} catch (Exception e) {
				CinemaMod.LOG.warn("The sign-in window failed", e);
				return fail("The sign-in window didn't work (" + e.getMessage() + "). Type /tv signin to try again.");
			} finally {
				window = null;
				phase = Phase.IDLE;
			}
		}, YouTube.WORKER);
	}

	/** The sign-in is saved: marks it signed in and, when the video tools are there, finds the account's name. */
	private static boolean finish(String which) {
		phase = Phase.CHECKING;
		Settings.set("youtube.browser", which);
		Settings.set("youtube.account", "");
		Settings.set("youtube.verified", "true");
		YouTube.forget();
		String who = Tools.ready() ? whoAmI() : "";
		if (who == null) {
			Settings.set("youtube.verified", "false");
			return false; // whoAmI said why
		}
		Settings.set("youtube.account", who);
		Chat.say(Chat.text("Signed in" + (who.isEmpty() ? "" : " as " + who) + ". ").append(Chat.gray("Right-click a TV Block to open the remote.")));
		return true;
	}

	/** The account's name ("" if YouTube doesn't say), or null when YouTube turns the sign-in down. */
	private static String whoAmI() {
		YouTube.Result r = YouTube.run(List.of("--flat-playlist", "-J", "--playlist-end", "1"), ":ytfav", 90);
		if (r.json() == null) {
			String low = r.error() == null ? "" : r.error().toLowerCase(Locale.ROOT);
			if (low.contains("sign in") || low.contains("cookie") || low.contains("login")) {
				fail(YouTube.explain(r.error(), "YouTube didn't accept that sign-in. Type /tv signin to try again."));
				return null;
			}
			CinemaMod.LOG.warn("Couldn't read the account name: {}", r.error());
			return ""; // signed in; the name can wait
		}
		try {
			JsonObject o = JsonParser.parseString(r.json()).getAsJsonObject();
			for (String f : new String[] { "channel", "uploader" }) if (o.has(f) && o.get(f).isJsonPrimitive()) return o.get(f).getAsString();
		} catch (RuntimeException ignored) {
			// no name: fine
		}
		return "";
	}

	private static CompletableFuture<Boolean> withFirefox() {
		phase = Phase.CHECKING;
		problem = "";
		using = "firefox";
		CinemaMod.LOG.info("Signing in with Firefox's sign-in");
		Chat.say(Chat.text("Signing in with your Firefox YouTube account...").append(Chat.gray(" (stays on this PC)")));
		Settings.set("youtube.browser", "firefox");
		Settings.set("youtube.verified", "false");
		return Tools.ensure().thenApplyAsync(ok -> {
			try {
				if (ok == null || !ok) {
					Chat.say(Chat.text("First, the mod needs its video tools. ").append(Chat.button("Install tools", "/tv tools install", "Download ffmpeg, yt-dlp and Deno (about 150 MB)")));
					return fail("Signing in with Firefox needs the video tools first.");
				}
				YouTube.Result r = YouTube.run(List.of("--flat-playlist", "-J", "--playlist-end", "1"), ":ytfav", 90);
				if (r.json() == null) return fail(YouTube.explain(r.error(), "Couldn't sign in. Make sure you're signed in to YouTube in Firefox, then try again."));
				return finish("firefox");
			} finally {
				phase = Phase.IDLE;
			}
		}, YouTube.WORKER);
	}

	/** Forgets the sign-in: the saved copy and the sign-in window's profile. */
	public static void signOut() {
		cancel();
		Settings.set("youtube.browser", null);
		Settings.set("youtube.account", null);
		Settings.set("youtube.verified", null);
		problem = "";
		try {
			Files.deleteIfExists(jar());
			deleteTree(profile());
		} catch (IOException e) {
			CinemaMod.LOG.warn("Couldn't delete all of the sign-in", e);
		}
		YouTube.forget();
		Chat.say("Signed out. Your sign-in on this PC was deleted.");
	}

	private static void deleteTree(Path dir) throws IOException {
		if (!Files.exists(dir)) return;
		try (Stream<Path> all = Files.walk(dir)) {
			for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
		}
	}
}
