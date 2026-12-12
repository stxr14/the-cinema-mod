package net.stxr.cinema.client.yt;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import net.stxr.cinema.CinemaMod;

/**
 * Closes a browser that holds its sign-in locked, the way clicking its X would (so it saves its tabs), and opens it
 * again afterwards with those tabs. Windows only: that's where browsers lock their sign-in while open.
 */
final class BrowserClose {
	private BrowserClose() {}

	/** A running browser: its main process, and the program to open it again with. */
	record Running(ProcessHandle main, Path exe) {}

	/** Browsers whose sign-in yt-dlp can read once they're closed (newer Chrome and Edge lock theirs even then). */
	static boolean canClose(String key) {
		return Tools.WINDOWS && switch (key) {
			case "operagx", "opera", "brave", "vivaldi" -> true;
			default -> false;
		};
	}

	private static boolean isBrowser(String key, String command) {
		String c = command.toLowerCase(Locale.ROOT).replace('/', '\\');
		return switch (key) {
			case "operagx" -> c.endsWith("\\opera.exe") && c.contains("\\opera gx\\");
			case "opera" -> c.endsWith("\\opera.exe") && !c.contains("\\opera gx\\");
			case "brave" -> c.endsWith("\\brave.exe");
			case "vivaldi" -> c.endsWith("\\vivaldi.exe");
			default -> false;
		};
	}

	/** The browser's main process (the one the others hang off), if it's running. */
	static Optional<Running> find(String key) {
		if (!canClose(key)) return Optional.empty();
		return ProcessHandle.allProcesses()
				.filter(p -> p.info().command().map(c -> isBrowser(key, c)).orElse(false))
				.filter(p -> p.parent().flatMap(q -> q.info().command()).map(c -> !isBrowser(key, c)).orElse(true))
				.findFirst()
				.map(p -> new Running(p, Path.of(p.info().command().orElseThrow())));
	}

	/** Asks the browser to close, as its X button would: it saves its tabs. Doesn't wait. */
	static void close(Running r) throws IOException, InterruptedException {
		Process p = new ProcessBuilder("taskkill", "/PID", Long.toString(r.main().pid())).redirectErrorStream(true)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		if (!p.waitFor(15, TimeUnit.SECONDS)) p.destroyForcibly();
	}

	/**
	 * Opens the browser again with the tabs it had. Started through Windows, apart from the game, so it keeps running
	 * when Minecraft closes.
	 */
	static void reopen(Path exe) {
		try {
			String line = "\"" + exe + "\" --restore-last-session";
			String ps = "$r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{CommandLine='" + line.replace("'", "''")
					+ "'}; exit [int]$r.ReturnValue";
			String encoded = Base64.getEncoder().encodeToString(ps.getBytes(StandardCharsets.UTF_16LE));
			Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).redirectErrorStream(true)
					.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			if (p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0) return;
			p.destroyForcibly();
			CinemaMod.LOG.warn("Windows didn't reopen the browser; opening it from the game");
		} catch (IOException e) {
			CinemaMod.LOG.warn("Windows didn't reopen the browser; opening it from the game", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		try {
			if (Files.isRegularFile(exe)) new ProcessBuilder(exe.toString(), "--restore-last-session").redirectErrorStream(true)
					.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		} catch (IOException e) {
			CinemaMod.LOG.warn("Couldn't reopen the browser", e);
		}
	}
}
