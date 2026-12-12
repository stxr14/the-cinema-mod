package net.stxr.cinema.client.yt;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.client.Chat;
import net.stxr.cinema.client.Settings;

/**
 * The three programs the mod needs: ffmpeg (decodes video and sound), yt-dlp (talks to YouTube) and Deno (runs
 * YouTube's player scripts for yt-dlp). Uses installed copies when it finds them. Otherwise, only after the player
 * says yes, downloads the official builds into .minecraft/cinema/tools (yt-dlp and Deno from their GitHub releases,
 * ffmpeg from the BtbN builds linked by ffmpeg.org) and keeps that yt-dlp up to date.
 */
public final class Tools {
	private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
	private static final String ARCH = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
	static final boolean WINDOWS = OS.contains("win");
	private static final boolean ARM = ARCH.equals("aarch64") || ARCH.equals("arm64");
	private static final boolean LINUX = OS.contains("linux") && (ARM || ARCH.equals("amd64") || ARCH.equals("x86_64"));
	public static final boolean CAN_INSTALL = WINDOWS || LINUX;
	private static final String EXE = WINDOWS ? ".exe" : "";
	private static final String YT_DLP_URL = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/"
			+ (WINDOWS ? "yt-dlp.exe" : ARM ? "yt-dlp_linux_aarch64" : "yt-dlp_linux");
	private static final String FFMPEG_URL = "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-"
			+ (WINDOWS ? "win64-gpl.zip" : ARM ? "linuxarm64-gpl.tar.xz" : "linux64-gpl.tar.xz");
	private static final String DENO_URL = "https://github.com/denoland/deno/releases/latest/download/deno-"
			+ (WINDOWS ? "x86_64-pc-windows-msvc.zip" : ARM ? "aarch64-unknown-linux-gnu.zip" : "x86_64-unknown-linux-gnu.zip");

	public static volatile Path ffmpeg, ytDlp, deno;
	/** What is happening right now ("Getting ffmpeg..."), for the screens. Empty when nothing is. */
	public static volatile String status = "";
	private static CompletableFuture<Boolean> ready;
	private static long looked;

	private Tools() {}

	public static Path dir() {
		return Settings.folder().resolve("tools");
	}

	public static boolean ready() {
		return ffmpeg != null && ytDlp != null;
	}

	/** True when some tool is missing and the player hasn't said yes to downloading it yet. */
	public static boolean needsConsent() {
		look();
		return !ready() && CAN_INSTALL && !Settings.toolsAllowed();
	}

	/** Finds the tools that are already on this PC (cheap, no downloads). */
	public static synchronized void look() {
		if (ready() && deno != null) return;
		long now = System.nanoTime();
		if (looked != 0 && now - looked < 2_000_000_000L) return; // the screens ask every frame; the disk only needs checking now and then
		looked = now;
		if (ffmpeg == null) ffmpeg = find("ffmpeg" + EXE);
		if (ytDlp == null) ytDlp = find("yt-dlp" + EXE);
		if (deno == null) {
			deno = find("deno" + EXE);
			Path home = Path.of(System.getProperty("user.home", "."), ".deno", "bin", "deno" + EXE);
			if (deno == null && Files.isRegularFile(home)) deno = home;
		}
	}

	/** The player said yes: remember it and fetch what's missing. */
	public static synchronized CompletableFuture<Boolean> allowAndInstall() {
		Settings.set("tools.download", "true");
		if (ready != null && ready.isDone() && !ready.join()) ready = null; // an earlier try failed: try again
		return ensure();
	}

	/** Finds, or (if allowed) installs, the tools once. Completes with whether ffmpeg and yt-dlp are there. */
	public static synchronized CompletableFuture<Boolean> ensure() {
		look();
		if (ready != null) return ready;
		if (!ready() && CAN_INSTALL && !Settings.toolsAllowed()) return CompletableFuture.completedFuture(false);
		ready = CompletableFuture.supplyAsync(Tools::install);
		return ready;
	}

	private static boolean install() {
		try {
			if (CAN_INSTALL && Settings.toolsAllowed() && deno == null) {
				try {
					status = "Getting Deno...";
					Files.createDirectories(dir());
					Path zip = dir().resolve("deno.zip");
					download(DENO_URL, zip);
					unzipNamed(zip, dir(), "deno" + EXE);
					Files.deleteIfExists(zip);
					Path d = dir().resolve("deno" + EXE);
					if (Files.isRegularFile(d)) deno = runnable(d);
				} catch (Exception e) {
					CinemaMod.LOG.warn("Couldn't get Deno", e);
				}
			}
			if (CAN_INSTALL && Settings.toolsAllowed() && !ready()) {
				Chat.say("Downloading the video tools (first time only, about 150 MB)...");
				Files.createDirectories(dir());
				if (ytDlp == null) {
					status = "Getting yt-dlp...";
					Path out = dir().resolve("yt-dlp" + EXE);
					download(YT_DLP_URL, out);
					ytDlp = runnable(out);
				}
				if (ffmpeg == null) {
					status = "Getting ffmpeg...";
					Path zip = dir().resolve(WINDOWS ? "ffmpeg.zip" : "ffmpeg.tar.xz");
					download(FFMPEG_URL, zip);
					if (WINDOWS) unzipBin(zip, dir());
					else untarBin(zip, dir());
					Files.deleteIfExists(zip);
					Path f = dir().resolve("ffmpeg" + EXE);
					if (Files.isRegularFile(f)) ffmpeg = runnable(f);
				}
				if (ready()) Chat.say("Video tools installed. You're ready to watch.");
				else Chat.error("Couldn't download the video tools. Check your internet, then type /tv tools.");
			}
			if (!ready()) {
				CinemaMod.LOG.warn("Missing {}{}", ffmpeg == null ? "ffmpeg " : "", ytDlp == null ? "yt-dlp" : "");
				if (!CAN_INSTALL) Chat.error("The Cinema Mod needs ffmpeg and yt-dlp. Install them with your package manager, then restart.");
			} else if (ytDlp.startsWith(dir())) {
				// YouTube changes often and old versions stop working: keep our own copy current.
				status = "Updating yt-dlp...";
				Process p = new ProcessBuilder(ytDlp.toString(), "-U").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
				if (!p.waitFor(60, TimeUnit.SECONDS)) p.destroyForcibly();
			}
		} catch (Exception e) {
			CinemaMod.LOG.warn("Couldn't set up the video tools", e);
			Chat.error("Couldn't set up the video tools (" + e.getMessage() + ").");
		} finally {
			status = "";
		}
		return ready();
	}

	private static Path find(String exe) {
		List<Path> dirs = new ArrayList<>();
		dirs.add(dir());
		for (String d : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
			try {
				if (!d.isBlank()) dirs.add(Path.of(d.replace("\"", "")));
			} catch (RuntimeException ignored) {
				// not a valid folder name
			}
		}
		Path home = Path.of(System.getProperty("user.home", "."));
		dirs.add(home.resolve("AppData/Local/Microsoft/WinGet/Links"));
		dirs.add(home.resolve("scoop/shims"));
		dirs.add(Path.of("C:/ProgramData/chocolatey/bin"));
		dirs.add(Path.of("/usr/local/bin"));
		dirs.add(Path.of("/opt/homebrew/bin"));
		for (Path d : dirs) {
			Path p = d.resolve(exe);
			if (Files.isRegularFile(p)) return p.toAbsolutePath();
		}
		return null;
	}

	private static void download(String url, Path to) throws IOException, InterruptedException {
		HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).connectTimeout(Duration.ofSeconds(20)).build();
		HttpResponse<InputStream> res = http.send(HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "TheCinemaMod").build(), HttpResponse.BodyHandlers.ofInputStream());
		if (res.statusCode() != 200) throw new IOException("download failed (" + res.statusCode() + ")");
		Path part = to.resolveSibling(to.getFileName() + ".part");
		try (InputStream in = res.body()) {
			Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
		}
		Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
	}

	private static void unzipNamed(Path zip, Path into, String wanted) throws IOException {
		try (ZipInputStream z = new ZipInputStream(Files.newInputStream(zip))) {
			for (ZipEntry e; (e = z.getNextEntry()) != null;) {
				String name = e.getName().replace('\\', '/');
				if (name.substring(name.lastIndexOf('/') + 1).equals(wanted)) Files.copy(z, into.resolve(wanted), StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	private static Path runnable(Path p) {
		if (!WINDOWS && !p.toFile().setExecutable(true, false)) CinemaMod.LOG.warn("Couldn't make {} runnable", p);
		return p;
	}

	/** ffmpeg out of the Linux build's .tar.xz (Java can't read .xz, so the system's tar does it). */
	private static void untarBin(Path archive, Path into) throws IOException, InterruptedException {
		Process p = new ProcessBuilder("tar", "-xJf", archive.toString(), "-C", into.toString(), "--strip-components=2", "--wildcards", "*/bin/ffmpeg")
				.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		if (!p.waitFor(5, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			throw new IOException("unpacking ffmpeg took too long");
		}
		if (p.exitValue() != 0) throw new IOException("couldn't unpack ffmpeg (tar exit " + p.exitValue() + ")");
	}

	/** ffmpeg.exe out of the Windows build's zip (it sits in a bin folder inside it). */
	private static void unzipBin(Path zip, Path into) throws IOException {
		try (ZipInputStream z = new ZipInputStream(Files.newInputStream(zip))) {
			for (ZipEntry e; (e = z.getNextEntry()) != null;) {
				String name = e.getName().replace('\\', '/');
				if (name.contains("/bin/") && name.endsWith("/ffmpeg.exe")) Files.copy(z, into.resolve("ffmpeg.exe"), StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}
}
