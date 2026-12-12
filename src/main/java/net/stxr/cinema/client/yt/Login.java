package net.stxr.cinema.client.yt;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.chat.MutableComponent;
import net.stxr.cinema.client.Chat;
import net.stxr.cinema.client.Settings;

/**
 * Signing in to YouTube with the account the player is already signed in to in their browser. yt-dlp reads that
 * sign-in from the browser on this PC; a copy is kept in .minecraft/cinema/youtube-login.txt so it still works while
 * a Chromium browser has its files locked. Nothing leaves this PC except yt-dlp's own requests to YouTube.
 */
public final class Login {
	private static final String SANDBOX = System.getenv("FLATPAK_ID");

	/** A browser: yt-dlp's name for it, where its profile can be, and whether Linux locks it with the keyring. */
	private record Browser(String ytDlp, List<String> dirs, boolean keyring) {}

	private static final Map<String, Browser> BROWSERS = new LinkedHashMap<>();

	static {
		String home = System.getProperty("user.home", "");
		if (Tools.WINDOWS) {
			String appData = System.getenv().getOrDefault("APPDATA", ""), local = System.getenv().getOrDefault("LOCALAPPDATA", "");
			BROWSERS.put("firefox", new Browser("firefox", List.of(Path.of(appData, "Mozilla", "Firefox", "Profiles").toString()), false));
			BROWSERS.put("operagx", new Browser("opera", List.of(Path.of(appData, "Opera Software", "Opera GX Stable").toString()), false));
			BROWSERS.put("opera", new Browser("opera", List.of(Path.of(appData, "Opera Software", "Opera Stable").toString()), false));
			BROWSERS.put("chrome", new Browser("chrome", List.of(Path.of(local, "Google", "Chrome", "User Data").toString()), false));
			BROWSERS.put("edge", new Browser("edge", List.of(Path.of(local, "Microsoft", "Edge", "User Data").toString()), false));
			BROWSERS.put("brave", new Browser("brave", List.of(Path.of(local, "BraveSoftware", "Brave-Browser", "User Data").toString()), false));
			BROWSERS.put("vivaldi", new Browser("vivaldi", List.of(Path.of(local, "Vivaldi", "User Data").toString()), false));
		} else {
			BROWSERS.put("firefox", linux(home, "firefox", false, ".var/app/org.mozilla.firefox/.mozilla/firefox", ".mozilla/firefox", "snap/firefox/common/.mozilla/firefox"));
			BROWSERS.put("chrome", linux(home, "chrome", true, ".var/app/com.google.Chrome/config/google-chrome", ".config/google-chrome"));
			BROWSERS.put("chromium", linux(home, "chromium", true, ".var/app/org.chromium.Chromium/config/chromium", ".config/chromium"));
			BROWSERS.put("brave", linux(home, "brave", true, ".var/app/com.brave.Browser/config/BraveSoftware/Brave-Browser", ".config/BraveSoftware/Brave-Browser"));
			BROWSERS.put("edge", linux(home, "edge", true, ".var/app/com.microsoft.Edge/config/microsoft-edge", ".config/microsoft-edge"));
			BROWSERS.put("operagx", linux(home, "opera", true, ".var/app/com.opera.opera-gx/config/opera-gx", ".config/opera-gx"));
			BROWSERS.put("opera", linux(home, "opera", true, ".var/app/com.opera.Opera/config/opera", ".config/opera"));
			BROWSERS.put("vivaldi", linux(home, "vivaldi", true, ".var/app/com.vivaldi.Vivaldi/config/vivaldi", ".config/vivaldi"));
		}
	}

	private static Browser linux(String home, String ytDlp, boolean keyring, String... dirs) {
		List<String> out = new ArrayList<>();
		for (String d : dirs) out.add(Path.of(home, d).toString());
		return new Browser(ytDlp, out, keyring);
	}

	private static final boolean DEV = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment();
	private static volatile boolean busy;

	private Login() {}

	public static List<String> browsers() {
		return List.copyOf(BROWSERS.keySet());
	}

	static Path jar() {
		return Settings.folder().resolve("youtube-login.txt");
	}

	public static String browserName() {
		return Settings.get("youtube.browser", "");
	}

	public static String account() {
		return Settings.get("youtube.account", "");
	}

	/** Signed in and checked: the mod plays videos only then. */
	public static boolean signedIn() {
		// Development runs (gradlew runClient) can test playback without a real account; released jars always need one.
		if (DEV && Boolean.getBoolean("cinema.dev.noSignIn")) return true;
		return Boolean.parseBoolean(Settings.get("youtube.verified", "false")) && (spec() != null || Files.isRegularFile(jar()));
	}

	public static boolean busy() {
		return busy;
	}

	private static String found(Browser b) {
		for (String d : b.dirs()) if (Files.isDirectory(Path.of(d))) return d;
		return null;
	}

	/** yt-dlp's browser spec ("firefox:/path"), or null. */
	private static String spec() {
		Browser b = BROWSERS.get(browserName());
		if (b == null) return null;
		String dir = found(b);
		if (dir == null) return null;
		String keyring = "";
		if (b.keyring() && !Tools.WINDOWS) {
			String desk = System.getenv().getOrDefault("XDG_CURRENT_DESKTOP", "").toUpperCase(Locale.ROOT);
			keyring = desk.contains("KDE") ? "" : "+gnomekeyring";
		}
		return b.ytDlp() + keyring + ":" + dir;
	}

	/** The yt-dlp arguments that sign in. */
	public static List<String> args() {
		List<String> out = new ArrayList<>();
		String b = spec();
		if (b != null) out.addAll(List.of("--cookies-from-browser", b));
		if (b != null || Files.isRegularFile(jar())) out.addAll(List.of("--cookies", jar().toString()));
		return out;
	}

	private static String detect() {
		for (Map.Entry<String, Browser> e : BROWSERS.entrySet()) if (found(e.getValue()) != null) return e.getKey();
		return null;
	}

	/** Chooses a browser and checks the sign-in works by reading one Liked video. Messages go to chat. */
	public static CompletableFuture<Boolean> signIn(String name) {
		String key = name == null || name.isBlank() ? detect() : name.toLowerCase(Locale.ROOT).replace(" ", "");
		if (key == null || !BROWSERS.containsKey(key)) {
			MutableComponent m = Chat.text(key == null ? "Couldn't find a browser. Pick the one you use YouTube in: " : "Pick the browser you use YouTube in: ");
			for (String b : BROWSERS.keySet()) m.append(Chat.button(b, "/tv signin " + b, "Sign in with your " + b + " YouTube account")).append(" ");
			Chat.say(m);
			return CompletableFuture.completedFuture(false);
		}
		Browser b = BROWSERS.get(key);
		if (found(b) == null) {
			if (SANDBOX != null) {
				StringBuilder cmd = new StringBuilder("flatpak override --user");
				for (String d : b.dirs()) cmd.append(" --filesystem=").append(d).append(":ro");
				if (b.keyring()) cmd.append(" --talk-name=org.freedesktop.secrets");
				cmd.append(" ").append(SANDBOX);
				Chat.say(Chat.text("Your launcher keeps Minecraft in a sandbox, so it can't see " + key + ". Run this once in a terminal, restart, then sign in again: ")
						.append(Chat.gray(cmd.toString())));
			} else {
				Chat.error("Couldn't find " + key + " on this PC. Is it installed, and have you opened it once?");
			}
			return CompletableFuture.completedFuture(false);
		}
		if (busy) {
			Chat.say("Already signing in...");
			return CompletableFuture.completedFuture(false);
		}
		busy = true;
		Settings.set("youtube.browser", key);
		Settings.set("youtube.verified", "false");
		Chat.say(Chat.text("Signing in with your " + key + " YouTube account...").append(Chat.gray(" (stays on this PC)")));
		return Tools.ensure().thenApplyAsync(ok -> {
			try {
				if (ok == null || !ok) {
					Chat.say(Chat.text("First, the mod needs its video tools. ").append(Chat.button("Install tools", "/tv tools install", "Download ffmpeg, yt-dlp and Deno (about 150 MB)")));
					return false;
				}
				YouTube.Result r = YouTube.run(List.of("--flat-playlist", "-J", "--playlist-end", "1"), ":ytfav", 90);
				if (r.json() == null) {
					Chat.error(YouTube.explain(r.error(), "Couldn't sign in. Make sure you're signed in to YouTube in " + key + ", then try again."));
					if (!key.equals("firefox") && r.error() != null && r.error().toLowerCase().contains("decrypt")) {
						Chat.say(Chat.text("Tip: Firefox works best. ").append(Chat.button("Use Firefox", "/tv signin firefox", "Sign in with Firefox instead")));
					}
					return false;
				}
				String who = "";
				try {
					JsonObject o = JsonParser.parseString(r.json()).getAsJsonObject();
					for (String f : new String[] { "channel", "uploader" }) {
						if (who.isEmpty() && o.has(f) && o.get(f).isJsonPrimitive()) who = o.get(f).getAsString();
					}
				} catch (RuntimeException ignored) {
					// no name: fine
				}
				Settings.set("youtube.account", who);
				Settings.set("youtube.verified", "true");
				YouTube.forget();
				Chat.say(Chat.text("Signed in" + (who.isEmpty() ? "" : " as " + who) + ". ").append(Chat.gray("Right-click a TV Block to open the remote.")));
				return true;
			} finally {
				busy = false;
			}
		}, YouTube.WORKER);
	}

	public static void signOut() {
		Settings.set("youtube.browser", null);
		Settings.set("youtube.account", null);
		Settings.set("youtube.verified", null);
		try {
			Files.deleteIfExists(jar());
		} catch (Exception ignored) {
			// already gone
		}
		YouTube.forget();
		Chat.say("Signed out. Your sign-in copy on this PC was deleted.");
	}
}
