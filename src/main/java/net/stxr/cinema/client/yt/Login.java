package net.stxr.cinema.client.yt;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.client.Chat;
import net.stxr.cinema.client.Settings;

/**
 * Signing in to YouTube with the sign-in the player already has in their own browser, on their own PC. yt-dlp reads it
 * from the browser itself (--cookies-from-browser), and the mod keeps a copy in .minecraft/cinema/youtube-login.txt:
 * Chromium browsers lock their sign-in while they're open, and the copy is used then. Nothing leaves this PC except the
 * requests to YouTube themselves.
 */
public final class Login {
	/** Where a sign-in is up to, for the remote. */
	public enum Phase { IDLE, CLOSING, CHECKING }

	private static final boolean DEV = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment();

	/** A browser: yt-dlp's name for it, where its profile can be, and whether its sign-in is locked with the keyring (Linux). */
	private record Browser(String ytDlp, List<String> dirs, boolean keyring) {}

	private static final Map<String, Browser> BROWSERS = new LinkedHashMap<>();

	static {
		String home = System.getProperty("user.home", "");
		if (Tools.WINDOWS) {
			String appData = System.getenv().getOrDefault("APPDATA", home + "\\AppData\\Roaming");
			String local = System.getenv().getOrDefault("LOCALAPPDATA", home + "\\AppData\\Local");
			BROWSERS.put("operagx", new Browser("opera", List.of(Path.of(appData, "Opera Software", "Opera GX Stable").toString()), false));
			BROWSERS.put("opera", new Browser("opera", List.of(Path.of(appData, "Opera Software", "Opera Stable").toString()), false));
			BROWSERS.put("firefox", new Browser("firefox", List.of(Path.of(appData, "Mozilla", "Firefox", "Profiles").toString()), false));
			BROWSERS.put("edge", new Browser("edge", List.of(Path.of(local, "Microsoft", "Edge", "User Data").toString()), false));
			BROWSERS.put("chrome", new Browser("chrome", List.of(Path.of(local, "Google", "Chrome", "User Data").toString()), false));
			BROWSERS.put("brave", new Browser("brave", List.of(Path.of(local, "BraveSoftware", "Brave-Browser", "User Data").toString()), false));
			BROWSERS.put("vivaldi", new Browser("vivaldi", List.of(Path.of(local, "Vivaldi", "User Data").toString()), false));
		} else {
			// Flatpak installs first (that's how most Linux desktops ship browsers now), then normal ones.
			BROWSERS.put("operagx", linux(home, "opera", true, ".var/app/com.opera.opera-gx/config/opera-gx", ".config/opera-gx"));
			BROWSERS.put("opera", linux(home, "opera", true, ".var/app/com.opera.Opera/config/opera", ".config/opera"));
			BROWSERS.put("firefox", linux(home, "firefox", false, ".var/app/org.mozilla.firefox/.mozilla/firefox", ".mozilla/firefox", "snap/firefox/common/.mozilla/firefox"));
			BROWSERS.put("chrome", linux(home, "chrome", true, ".var/app/com.google.Chrome/config/google-chrome", ".config/google-chrome"));
			BROWSERS.put("chromium", linux(home, "chromium", true, ".var/app/org.chromium.Chromium/config/chromium", ".config/chromium"));
			BROWSERS.put("brave", linux(home, "brave", true, ".var/app/com.brave.Browser/config/BraveSoftware/Brave-Browser", ".config/BraveSoftware/Brave-Browser"));
			BROWSERS.put("edge", linux(home, "edge", true, ".var/app/com.microsoft.Edge/config/microsoft-edge", ".config/microsoft-edge"));
			BROWSERS.put("vivaldi", linux(home, "vivaldi", true, ".var/app/com.vivaldi.Vivaldi/config/vivaldi", ".config/vivaldi"));
		}
	}

	private static Browser linux(String home, String ytDlp, boolean keyring, String... dirs) {
		List<String> out = new ArrayList<>();
		for (String d : dirs) out.add(Path.of(home, d).toString());
		return new Browser(ytDlp, out, keyring);
	}

	private static volatile Phase phase = Phase.IDLE;
	private static volatile String problem = "";
	private static volatile int requests;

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

	/** How many times signing in was asked for (for the in-game test). */
	public static int requests() {
		return requests;
	}

	/** A browser's name as people write it ("Opera GX"). */
	public static String nice(String browser) {
		return switch (browser) {
			case "operagx" -> "Opera GX";
			case "opera" -> "Opera";
			case "firefox" -> "Firefox";
			case "edge" -> "Edge";
			case "chrome" -> "Chrome";
			case "brave" -> "Brave";
			case "vivaldi" -> "Vivaldi";
			case "chromium" -> "Chromium";
			default -> browser;
		};
	}

	/** The browsers found on this PC, most likely first: the names /tv signin takes. */
	public static List<String> browsers() {
		List<String> out = new ArrayList<>();
		for (Map.Entry<String, Browser> e : BROWSERS.entrySet()) if (found(e.getValue()) != null) out.add(e.getKey());
		return out;
	}

	/** The browser Sign in uses: the one chosen before, else the first found. "" when none is found. */
	public static String pick() {
		String chosen = browserName();
		if (BROWSERS.containsKey(chosen) && found(BROWSERS.get(chosen)) != null) return chosen;
		List<String> all = browsers();
		return all.isEmpty() ? "" : all.get(0);
	}

	static Path jar() {
		return Settings.folder().resolve("youtube-login.txt");
	}

	public static String browserName() {
		return Settings.get("youtube.browser", "");
	}

	/** How the player signed in, for /tv account. */
	public static String how() {
		return "your " + nice(browserName()) + " sign-in";
	}

	public static String account() {
		return Settings.get("youtube.account", "");
	}

	/** Signed in and checked: the mod plays videos only then. */
	public static boolean signedIn() {
		// Development runs (gradlew runClient) can test playback without a real account; released jars always need one.
		if (DEV && Boolean.getBoolean("cinema.dev.noSignIn")) return true;
		return Boolean.parseBoolean(Settings.get("youtube.verified", "false")) && spec() != null;
	}

	/** The first of a browser's profile folders this game can see, or null. */
	private static String found(Browser b) {
		for (String d : b.dirs()) if (Files.isDirectory(Path.of(d))) return d;
		return null;
	}

	/** The yt-dlp browser spec ("opera:C:\\...\\Opera GX Stable"), or null when no browser is chosen or it's gone. */
	private static String spec() {
		Browser b = BROWSERS.get(browserName());
		if (b == null) return null;
		String dir = found(b);
		if (dir == null) return null;
		String keyring = "";
		if (b.keyring() && !Tools.WINDOWS) {
			// Chromium browsers on Linux lock the sign-in with the desktop's keyring: KDE's wallet, or the Secret
			// Service (GNOME, COSMIC, Cinnamon, XFCE ... all use gnome-keyring).
			String desk = System.getenv().getOrDefault("XDG_CURRENT_DESKTOP", "").toUpperCase(Locale.ROOT);
			keyring = desk.contains("KDE") ? "" : "+gnomekeyring";
		}
		return b.ytDlp() + keyring + ":" + dir;
	}

	/**
	 * True while the browser holds its sign-in locked: Chromium browsers on Windows do while they're open, and yt-dlp
	 * can't read it then.
	 */
	private static boolean locked() {
		return locked(browserName());
	}

	private static boolean locked(String key) {
		Browser b = BROWSERS.get(key);
		if (b == null || !Tools.WINDOWS || b.ytDlp().equals("firefox")) return false;
		String dir = found(b);
		if (dir == null) return false;
		for (String f : new String[] { "Default/Network/Cookies", "Network/Cookies", "Default/Cookies", "Cookies" }) {
			Path p = Path.of(dir, f);
			if (!Files.isRegularFile(p)) continue;
			try (FileChannel c = FileChannel.open(p, StandardOpenOption.READ)) {
				return false;
			} catch (IOException held) {
				return true;
			}
		}
		return false;
	}

	/** Whether Sign in will close this browser for a moment (it's open, holding its sign-in, and there's no copy yet). */
	public static boolean willClose(String key) {
		return BrowserClose.canClose(key) && !Files.isRegularFile(jar()) && locked(key);
	}

	/** The yt-dlp arguments that sign in: from the browser, keeping the copy up to date; only the copy while it's locked. */
	public static List<String> args() {
		List<String> out = new ArrayList<>();
		String b = spec();
		if (b == null) return out;
		boolean copyOnly = locked() && Files.isRegularFile(jar());
		if (!copyOnly) out.addAll(List.of("--cookies-from-browser", b));
		out.addAll(List.of("--cookies", jar().toString()));
		return out;
	}

	/**
	 * Signs in with a browser's YouTube sign-in: the one named, else the one chosen before, else the first found.
	 * Progress shows in the remote and in chat.
	 */
	public static CompletableFuture<Boolean> signIn(String name) {
		requests++;
		String key = name == null ? "" : name.toLowerCase(Locale.ROOT).replace(" ", "");
		CinemaMod.LOG.info("Sign-in requested ({})", key.isEmpty() ? "default" : key);
		if (busy()) {
			Chat.say("Already signing in...");
			return CompletableFuture.completedFuture(false);
		}
		List<String> found = browsers();
		if (!key.isEmpty() && !BROWSERS.containsKey(key)) return failed("There's no browser called " + key + ". Try: " + String.join(", ", BROWSERS.keySet()) + ".");
		if (!key.isEmpty() && !found.contains(key)) return failed("Couldn't find " + nice(key) + " on this PC. Is it installed, and have you opened it once?");
		if (found.isEmpty()) return failed("Couldn't find a browser on this PC. Sign in to YouTube in Opera GX, Firefox, Edge, Chrome, Brave or Vivaldi first.");
		String which = key.isEmpty() ? pick() : key;
		if (DEV && Boolean.getBoolean("cinema.dev.signInDryRun")) return failed("Test run: would sign in with " + nice(which) + ".");
		phase = Phase.CHECKING;
		problem = "";
		Settings.set("youtube.browser", which);
		Settings.set("youtube.verified", "false");
		Settings.set("youtube.account", "");
		CinemaMod.LOG.info("Signing in with {}'s YouTube sign-in", nice(which));
		deleteOldWindowProfile();
		Chat.say(Chat.text("Signing in with your " + nice(which) + " YouTube account...").append(Chat.gray(" (stays on this PC)")));
		return Tools.ensure().thenApplyAsync(ok -> {
			Path reopen = null;
			try {
				if (ok == null || !ok) {
					Chat.say(Chat.text("First, the mod needs its video tools. ").append(Chat.button("Install tools", "/tv tools install", "Download ffmpeg, yt-dlp and Deno (about 150 MB)")));
					return fail("Signing in needs the video tools first.");
				}
				if (locked() && !Files.isRegularFile(jar())) {
					// the browser is open and holds its sign-in: close it for a moment, as its X button would
					BrowserClose.Running running = BrowserClose.find(which).orElse(null);
					if (running == null) {
						return fail(nice(which) + " locks its sign-in while it's open. Close " + nice(which) + " once, then click Sign in again (you can open it again after).");
					}
					phase = Phase.CLOSING;
					CinemaMod.LOG.info("Closing {} (process {}) to read its sign-in", nice(which), running.main().pid());
					Chat.say(Chat.text("Closing " + nice(which) + " for a moment to read your sign-in. It reopens with your tabs."));
					BrowserClose.close(running);
					long until = System.currentTimeMillis() + 30_000;
					while (locked() && System.currentTimeMillis() < until) Thread.sleep(250);
					if (locked()) {
						return fail(nice(which) + " didn't close. If it asked whether to close its tabs, say yes, or close it yourself, then click Sign in again.");
					}
					reopen = running.exe();
					phase = Phase.CHECKING;
				}
				String who = whoAmI();
				if (who == null) return false; // whoAmI said why
				return finish(who);
			} catch (IOException e) {
				CinemaMod.LOG.warn("Couldn't close the browser", e);
				return fail("Couldn't close " + nice(which) + ". Close it yourself, then click Sign in again.");
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			} finally {
				if (reopen != null) {
					CinemaMod.LOG.info("Reopening {} with its tabs", nice(which));
					BrowserClose.reopen(reopen);
				}
				phase = Phase.IDLE;
			}
		}, YouTube.WORKER);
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

	/** The sign-in works: marks it signed in and keeps the account's name. */
	private static boolean finish(String who) {
		Settings.set("youtube.account", who);
		Settings.set("youtube.verified", "true");
		YouTube.forget();
		Chat.say(Chat.text("Signed in" + (who.isEmpty() ? "" : " as " + who) + ". ").append(Chat.gray("Right-click a TV Block to open the remote.")));
		return true;
	}

	/** The account's name ("" if YouTube doesn't say), or null when YouTube turns the sign-in down. */
	private static String whoAmI() {
		YouTube.Result r = YouTube.run(List.of("--flat-playlist", "-J", "--playlist-end", "1"), ":ytfav", 90);
		if (r.json() == null) {
			String low = r.error() == null ? "" : r.error().toLowerCase(Locale.ROOT);
			String b = nice(browserName());
			CinemaMod.LOG.warn("Sign-in check with {}: {}", b, r.error());
			if (low.contains("could not copy") || low.contains("cookie database") || low.contains("permission denied")) {
				fail(b + " locks its sign-in while it's open. Close " + b + " once, then click Sign in again (you can open it again after).");
				return null;
			}
			if (low.contains("decrypt")) {
				fail("Couldn't read " + b + "'s sign-in: newer " + b + " keeps it locked to itself. Sign in to YouTube in Opera GX or Firefox, then type /tv signin operagx or /tv signin firefox.");
				return null;
			}
			if (low.contains("sign in") || low.contains("cookie") || low.contains("login")) {
				fail(YouTube.explain(r.error(), "YouTube didn't accept the sign-in from " + nice(browserName()) + ". Make sure you're signed in to YouTube there, then click Sign in again."));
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

	/** Earlier test versions kept a separate browser profile for a sign-in window; it isn't used any more. */
	private static void deleteOldWindowProfile() {
		Path old = Settings.folder().resolve("browser");
		if (!Files.isDirectory(old)) return;
		try (java.util.stream.Stream<Path> all = Files.walk(old)) {
			for (Path f : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(f);
		} catch (IOException | RuntimeException e) {
			CinemaMod.LOG.warn("Couldn't delete the old sign-in window profile", e);
		}
	}

	/** Forgets the sign-in: which browser, and the saved copy. Your browser itself stays signed in. */
	public static void signOut() {
		Settings.set("youtube.browser", null);
		Settings.set("youtube.account", null);
		Settings.set("youtube.verified", null);
		problem = "";
		try {
			Files.deleteIfExists(jar());
		} catch (IOException e) {
			CinemaMod.LOG.warn("Couldn't delete the saved sign-in", e);
		}
		YouTube.forget();
		Chat.say("Signed out. The mod's copy of your sign-in on this PC was deleted; your browser stays signed in.");
	}
}
