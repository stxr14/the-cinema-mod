package net.stxr.cinema.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.stxr.cinema.CinemaMod;

/** The mod's settings, in config/cinema.properties. */
public final class Settings {
	private static final Properties props = new Properties();

	private Settings() {}

	public static Path folder() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("cinema");
	}

	private static Path file() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("cinema.properties");
	}

	public static void load() {
		try (Reader r = Files.newBufferedReader(file())) {
			props.load(r);
		} catch (IOException ignored) {
			// first start: defaults
		}
	}

	private static synchronized void save() {
		try {
			Files.createDirectories(file().getParent());
			try (Writer w = Files.newBufferedWriter(file())) {
				props.store(w, "The Cinema Mod");
			}
		} catch (IOException e) {
			CinemaMod.LOG.warn("Couldn't save the settings", e);
		}
	}

	public static synchronized String get(String key, String fallback) {
		return props.getProperty(key, fallback);
	}

	public static synchronized void set(String key, String value) {
		if (value == null) props.remove(key);
		else props.setProperty(key, value);
		save();
	}

	/** The picture heights the player can pick (0 is auto). */
	public static final int[] QUALITIES = { 0, 480, 720, 1080, 1440, 2160 };
	/** The frame rates the player can pick (0 is auto: the video's own, up to the monitor's). */
	public static final int[] FRAME_RATES = { 0, 24, 30, 60 };

	private static int number(String key) {
		try {
			return Integer.parseInt(get(key, "0"));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	/** Tallest picture to decode: 0 means auto (the monitor's height, from 720 up to 1080). */
	public static int quality() {
		return number("quality");
	}

	public static int effectiveQuality() {
		int q = quality();
		if (q > 0) return q;
		try {
			var mode = Minecraft.getInstance().getWindow().getActiveVideoMode();
			if (mode != null) return Math.max(720, Math.min(1080, mode.getHeight()));
		} catch (RuntimeException ignored) {
			// no monitor info
		}
		return 1080;
	}

	/** Most pictures a second to show: 0 means auto. */
	public static int fps() {
		return number("fps");
	}

	/** "1080p", "4K", "Auto"... */
	public static String qualityName(int q) {
		return q == 0 ? "Auto" : q == 2160 ? "4K" : q + "p";
	}

	public static boolean toolsAllowed() {
		return Boolean.parseBoolean(get("tools.download", "false"));
	}
}
