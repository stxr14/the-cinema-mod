package net.stxr.cinema.client.yt;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * The sign-in window: the player's own Chromium browser (Chrome, Edge, Brave or Chromium) opened with a separate,
 * clean profile in .minecraft/cinema/browser, on YouTube's sign-in page. Once they close it, the profile is opened
 * again in the background and the browser itself hands over its cookies (DevTools "Storage.getCookies"), so neither
 * Windows' cookie encryption nor a locked, open browser gets in the way. Only this PC is involved.
 */
final class SignInWindow {
	static final String SIGN_IN_URL = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F";
	/** Cookies that only exist once someone is signed in to YouTube. */
	private static final Set<String> SIGNED_IN = Set.of("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID", "LOGIN_INFO");
	private static final long WAIT_LIMIT_MS = 20 * 60 * 1000;
	private static final boolean DEV = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment();

	record Cookie(String name, String value, String domain, String path, long expires, boolean secure) {}

	private SignInWindow() {}

	/** Chromium browsers installed on this PC, best first, by the name /tv signin takes. */
	static Map<String, Path> browsers() {
		Map<String, Path> out = new LinkedHashMap<>();
		if (Tools.WINDOWS) {
			String pf = System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files");
			String pf86 = System.getenv().getOrDefault("ProgramFiles(x86)", "C:\\Program Files (x86)");
			String local = System.getenv().getOrDefault("LOCALAPPDATA", "");
			first(out, "chrome", Path.of(pf, "Google", "Chrome", "Application", "chrome.exe"), Path.of(pf86, "Google", "Chrome", "Application", "chrome.exe"),
					Path.of(local, "Google", "Chrome", "Application", "chrome.exe"));
			first(out, "edge", Path.of(pf86, "Microsoft", "Edge", "Application", "msedge.exe"), Path.of(pf, "Microsoft", "Edge", "Application", "msedge.exe"));
			first(out, "brave", Path.of(pf, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"),
					Path.of(local, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"));
			first(out, "chromium", Path.of(local, "Chromium", "Application", "chrome.exe"));
		} else {
			onPath(out, "chrome", "google-chrome", "google-chrome-stable");
			onPath(out, "chromium", "chromium", "chromium-browser");
			onPath(out, "edge", "microsoft-edge", "microsoft-edge-stable");
			onPath(out, "brave", "brave-browser", "brave");
		}
		return out;
	}

	private static void first(Map<String, Path> out, String name, Path... places) {
		for (Path p : places) {
			if (Files.isRegularFile(p)) {
				out.put(name, p);
				return;
			}
		}
	}

	private static void onPath(Map<String, Path> out, String name, String... commands) {
		for (String dir : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
			for (String c : commands) {
				if (dir.isBlank()) continue;
				Path p = Path.of(dir, c);
				if (Files.isRegularFile(p) && Files.isExecutable(p)) {
					out.put(name, p);
					return;
				}
			}
		}
	}

	private static List<String> command(Path exe, Path profile) {
		List<String> cmd = new ArrayList<>(List.of(exe.toString(), "--user-data-dir=" + profile, "--no-first-run", "--no-default-browser-check", "--new-window"));
		// the in-game test opens it out of sight (development runs only)
		if (DEV && Boolean.getBoolean("cinema.dev.hiddenSignIn")) cmd.add("--headless=new");
		cmd.add(SIGN_IN_URL);
		return cmd;
	}

	/** Opens the sign-in window as a program of the game's own. */
	static Process open(Path exe, Path profile) throws IOException {
		Files.createDirectories(profile);
		return new ProcessBuilder(command(exe, profile)).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
	}

	/**
	 * Opens the sign-in window through Windows itself, so it runs apart from the game. For launchers whose limits on
	 * the game's programs stop a browser from starting.
	 */
	static void openThroughWindows(Path exe, Path profile) throws IOException, InterruptedException {
		StringBuilder line = new StringBuilder();
		for (String a : command(exe, profile)) line.append(line.isEmpty() ? "" : " ").append('"').append(a.replace("\"", "")).append('"');
		String ps = "$r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{CommandLine='" + line.toString().replace("'", "''")
				+ "'}; exit [int]$r.ReturnValue";
		String encoded = java.util.Base64.getEncoder().encodeToString(ps.getBytes(StandardCharsets.UTF_16LE));
		Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).redirectErrorStream(true)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		if (!p.waitFor(30, TimeUnit.SECONDS)) {
			p.destroyForcibly();
			throw new IOException("Windows didn't start the browser in time");
		}
		if (p.exitValue() != 0) throw new IOException("Windows couldn't start the browser (" + p.exitValue() + ")");
	}

	/** Closes any browser still using the sign-in profile, wherever it was started from. Only those: never the user's own. */
	static void closeLeftovers(Path profile) {
		if (!inUse(profile)) return;
		String mark = "--user-data-dir=" + profile;
		try {
			if (Tools.WINDOWS) {
				String ps = "Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -and $_.CommandLine.Contains('" + mark.replace("'", "''")
						+ "') } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }";
				String encoded = java.util.Base64.getEncoder().encodeToString(ps.getBytes(StandardCharsets.UTF_16LE));
				Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).redirectErrorStream(true)
						.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
				if (!p.waitFor(20, TimeUnit.SECONDS)) p.destroyForcibly();
			} else {
				ProcessHandle.allProcesses().filter(h -> h.info().commandLine().map(c -> c.contains(mark)).orElse(false)).forEach(ProcessHandle::destroy);
			}
			for (int i = 0; i < 20 && inUse(profile); i++) Thread.sleep(250);
		} catch (IOException e) {
			net.stxr.cinema.CinemaMod.LOG.warn("Couldn't close the old sign-in window", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Waits until a browser has the profile open: the window really is there. */
	static boolean waitOpened(Path profile, long ms, BooleanSupplier cancelled) throws InterruptedException {
		long until = System.currentTimeMillis() + ms;
		while (System.currentTimeMillis() < until) {
			if (cancelled.getAsBoolean()) return false;
			if (inUse(profile)) return true;
			Thread.sleep(250);
		}
		return false;
	}

	/** Waits until the browser has let go of its profile: the window was closed. False when cancelled or too slow. */
	static boolean waitClosed(Path profile, BooleanSupplier cancelled) throws InterruptedException {
		long until = System.currentTimeMillis() + WAIT_LIMIT_MS;
		while (inUse(profile)) {
			if (cancelled.getAsBoolean() || System.currentTimeMillis() > until) return false;
			Thread.sleep(500);
		}
		return !cancelled.getAsBoolean();
	}

	/** Whether a browser still has this profile open. */
	static boolean inUse(Path profile) {
		if (Tools.WINDOWS) {
			Path lock = profile.resolve("lockfile");
			if (!Files.exists(lock)) return false;
			try {
				Files.delete(lock); // only possible once the browser has closed it
				return false;
			} catch (IOException held) {
				return true;
			}
		}
		return Files.exists(profile.resolve("SingletonLock"), LinkOption.NOFOLLOW_LINKS);
	}

	/** Opens the profile in the background and asks the browser for every cookie in it. */
	static List<Cookie> readCookies(Path exe, Path profile) throws IOException, InterruptedException {
		Path portFile = profile.resolve("DevToolsActivePort");
		Files.deleteIfExists(portFile);
		Process p = new ProcessBuilder(exe.toString(), "--headless=new", "--remote-debugging-port=0", "--remote-allow-origins=*", "--user-data-dir=" + profile,
				"--no-first-run", "--no-default-browser-check", "about:blank").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		try {
			List<String> lines = List.of();
			for (int i = 0; i < 200 && lines.size() < 2; i++) {
				Thread.sleep(100);
				if (Files.isRegularFile(portFile)) lines = Files.readAllLines(portFile).stream().filter(l -> !l.isBlank()).toList();
			}
			if (lines.size() < 2) throw new IOException("the browser didn't start in the background");
			URI uri = URI.create("ws://127.0.0.1:" + lines.get(0).trim() + lines.get(1).trim());
			Inbox inbox = new Inbox();
			WebSocket ws = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build().newWebSocketBuilder().buildAsync(uri, inbox)
					.get(15, TimeUnit.SECONDS);
			try {
				JsonObject result = inbox.call(ws, 1, "Storage.getCookies");
				List<Cookie> out = new ArrayList<>();
				JsonArray cookies = result.has("cookies") ? result.getAsJsonArray("cookies") : new JsonArray();
				for (JsonElement e : cookies) {
					JsonObject c = e.getAsJsonObject();
					double expires = c.has("expires") ? c.get("expires").getAsDouble() : -1;
					out.add(new Cookie(c.get("name").getAsString(), c.get("value").getAsString(), c.get("domain").getAsString(),
							c.has("path") ? c.get("path").getAsString() : "/", expires > 0 ? (long) expires : 0, c.has("secure") && c.get("secure").getAsBoolean()));
				}
				try {
					inbox.call(ws, 2, "Browser.close");
				} catch (IOException closing) {
					// it may close before it answers
				}
				return out;
			} finally {
				ws.abort();
			}
		} catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
			throw new IOException("couldn't talk to the browser: " + e.getMessage(), e);
		} finally {
			if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroyForcibly();
		}
	}

	/** Whether these cookies hold a YouTube sign-in. */
	static boolean signedIn(List<Cookie> cookies) {
		for (Cookie c : cookies) if (c.domain().endsWith("youtube.com") && SIGNED_IN.contains(c.name())) return true;
		return false;
	}

	/** Saves the YouTube and Google cookies in the Netscape format yt-dlp reads, replacing the file in one step. */
	static void save(List<Cookie> cookies, Path file) throws IOException {
		StringBuilder b = new StringBuilder("# Netscape HTTP Cookie File\n# The Cinema Mod: your YouTube sign-in. Delete it (or /tv signout) to sign out.\n\n");
		for (Cookie c : cookies) {
			if (!(c.domain().endsWith("youtube.com") || c.domain().endsWith("google.com"))) continue;
			b.append(c.domain()).append('\t').append(c.domain().startsWith(".") ? "TRUE" : "FALSE").append('\t').append(c.path()).append('\t')
					.append(c.secure() ? "TRUE" : "FALSE").append('\t').append(c.expires()).append('\t').append(c.name()).append('\t').append(c.value()).append('\n');
		}
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(tmp, b.toString(), StandardCharsets.UTF_8);
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** Collects whole DevTools messages and hands back the answer to each request. */
	private static final class Inbox implements WebSocket.Listener {
		private final StringBuilder part = new StringBuilder();
		private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

		@Override
		public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
			part.append(data);
			if (last) {
				messages.add(part.toString());
				part.setLength(0);
			}
			ws.request(1);
			return null;
		}

		JsonObject call(WebSocket ws, int id, String method) throws IOException, InterruptedException {
			ws.sendText("{\"id\":" + id + ",\"method\":\"" + method + "\"}", true).join();
			long until = System.currentTimeMillis() + 15_000;
			while (System.currentTimeMillis() < until) {
				String m = messages.poll(500, TimeUnit.MILLISECONDS);
				if (m == null) continue;
				JsonObject o = JsonParser.parseString(m).getAsJsonObject();
				if (!o.has("id") || o.get("id").getAsInt() != id) continue;
				if (o.has("error")) throw new IOException(method + ": " + o.getAsJsonObject("error").get("message").getAsString());
				return o.has("result") ? o.getAsJsonObject("result") : new JsonObject();
			}
			throw new IOException(method + " got no answer");
		}
	}
}
