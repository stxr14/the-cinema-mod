package net.stxr.cinema.client.play;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.VideoMode;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.block.Screen;
import net.stxr.cinema.block.ScreenState;
import net.stxr.cinema.client.Chat;
import net.stxr.cinema.client.ClientControl;
import net.stxr.cinema.client.Settings;
import net.stxr.cinema.client.yt.Login;
import net.stxr.cinema.client.yt.Tools;
import net.stxr.cinema.client.yt.YouTube;
import org.lwjgl.system.MemoryUtil;

/**
 * One screen playing on this PC. ffmpeg streams the video straight from YouTube: one process turns the picture into
 * raw pixels at the screen's own resolution, another turns the sound into samples. The sound card is the clock: each
 * picture goes up when the sound reaching the speakers gets to it, so they can't drift apart. If streaming fails, the
 * video is downloaded first and played from the file.
 * <p>
 * Pausing only holds the sound card: ffmpeg waits where it is, so playing again is instant. Seeking (and changing the
 * quality) starts ffmpeg again from the new spot.
 * <p>
 * Made and driven on the client thread; textures are filled on the render thread (the same thread in 26.4).
 */
public final class Playback {
	/** How far away a screen is still heard, in blocks. */
	static final double HEARING = 48;
	private static final int MAX_SIDE = 4096;

	public final BlockPos anchor;
	private Screen screen;
	private int applied = Integer.MIN_VALUE;
	private String videoId = "";
	private volatile String title = "", status = "", error;
	private volatile double progress;
	private volatile YouTube.Stream stream;
	private volatile Path file; // set when streaming failed and the video was downloaded instead
	private boolean fallbackTried;
	private int volume = 80;
	private boolean wantPaused, gamePaused;
	private double holdAt;
	/** The position and pause the screen's state had when last acted on, and positions this PC saved itself. */
	private double appliedPosition = -1;
	private boolean appliedPaused;
	private final double[] saved = new double[4];
	private int savedNext;

	private VideoTexture tex;
	private Identifier texId;
	private int pw, ph;
	private volatile Frames pictures;
	private int drawn;
	private double outFps;
	private int shownThisSecond, shownFps;
	private long secondStart;
	private volatile int dropped;

	private VideoTexture cardTex;
	private Identifier cardId;
	private volatile BufferedImage cardImg;
	private volatile BufferedImage thumb;
	private BufferedImage cardShown;
	private volatile boolean cardPainting;
	private long cardPainted;
	private String cardKey = "";

	private Process video, audio, downloader;
	private volatile int run;
	private volatile boolean running;
	/** Paused without stopping ffmpeg (see the class comment). */
	private volatile boolean held;
	private volatile long heldSince, heldNanos;
	private volatile double startedAt;
	private volatile long startedWhen, firstPictureWhen;
	private volatile SourceDataLine speaker;
	private volatile boolean silent, ended, closed;
	private volatile float ll, rl, lr, rr;
	private volatile int frames;
	private static int serial;
	private final int number = ++serial;

	public Playback(BlockPos anchor, Screen screen) {
		this.anchor = anchor;
		this.screen = screen;
	}

	// ------------------------------------------------------------------ what to play

	/** Client thread, every tick: follows the screen's saved state (a new video, pause, seek, volume). */
	public void sync(ScreenState s, Screen geometry) {
		volume = s.volume;
		if (!geometry.equals(screen)) {
			boolean shape = geometry.w() * screen.h() != screen.w() * geometry.h();
			screen = geometry;
			if (shape && running) start(clock(), held); // the screen's shape changed: re-fit the picture
		}
		if (s.revision == applied && s.videoId.equals(videoId)) return;
		applied = s.revision;
		if (!s.hasVideo()) {
			stopAll();
			videoId = "";
			return;
		}
		if (!s.title.isEmpty()) title = s.title;
		if (!s.videoId.equals(videoId)) {
			open(s.videoId, s.position, s.paused);
			return;
		}
		// Only a new position or pause matters here: the volume, queue and autoplay need nothing restarted.
		boolean moved = s.position != appliedPosition && !savedHere(s.position);
		if (!moved && s.paused == appliedPaused) return;
		appliedPosition = s.position;
		appliedPaused = s.paused;
		wantPaused = s.paused;
		double at = clock();
		boolean seek = moved && Math.abs(s.position - at) > 0.75;
		if (!playable()) {
			if (seek) holdAt = s.position;
			return;
		}
		boolean hold = s.paused || gamePaused;
		if (seek || !running) start(seek ? s.position : at, hold); // a paused seek shows the picture at the new spot
		else if (hold) hold();
		else resume();
	}

	/** Playbacks saves where the video got to now and then: those saves come back in the state, and aren't seeks. */
	public void markSaved(double position) {
		saved[savedNext++ % saved.length] = position;
	}

	private boolean savedHere(double position) {
		for (double d : saved) if (d == position && d != 0) return true;
		return false;
	}

	private boolean playable() {
		return stream != null || file != null;
	}

	private void open(String id, double from, boolean paused) {
		stopAll();
		videoId = id;
		error = null;
		ended = false;
		fallbackTried = false;
		holdAt = from;
		wantPaused = paused;
		appliedPosition = from;
		appliedPaused = paused;
		drawn = 0;
		progress = 0;
		thumb = null;
		String forThumb = id;
		net.stxr.cinema.client.ui.Thumbs.picture(id).thenAccept(img -> {
			if (forThumb.equals(videoId)) thumb = img;
		});
		if (!Login.signedIn()) {
			error = "Sign in to YouTube first: type /tv signin";
			return;
		}
		status = Tools.needsConsent() ? "Waiting for the video tools..." : "Finding the best quality for this screen...";
		String want = id;
		YouTube.stream(id, Settings.effectiveQuality()).whenComplete((st, t) -> Minecraft.getInstance().execute(() -> {
			if (closed || !want.equals(videoId)) return;
			if (t != null) {
				error = YouTube.message(t);
				if (YouTube.wantsSignIn(t)) Chat.say(Chat.text("YouTube wants you signed in. ").append(Chat.button("Sign in", "/tv signin", "Use your browser's YouTube account")));
				return;
			}
			stream = st;
			title = st.video().title();
			ClientControl.describe(anchor, st.video());
			status = "Starting...";
			start(holdAt, wantPaused || gamePaused); // paused: shows the picture where it stopped, ready to go on
		}));
	}

	/** Seconds into the video being heard (and so shown) right now. */
	public double clock() {
		if (!running) return holdAt;
		SourceDataLine line = speaker;
		if (line != null) return startedAt + line.getMicrosecondPosition() / 1e6;
		long first = firstPictureWhen;
		if (!silent || first == 0) return startedAt;
		long now = held ? Math.max(heldSince, first) : System.nanoTime();
		return startedAt + Math.max(0, now - first - heldNanos) / 1e9;
	}

	/** Moving right now (not paused, not stopped). */
	public boolean playing() {
		return running && !held;
	}

	/** What's on the screen, for the remote: "1920 x 1080 at 60 fps from 1080p60, showing 59 a second". */
	public String stats() {
		if (!running || drawn == 0) return "";
		YouTube.Stream s = stream;
		String from = s == null ? "" : " from " + s.height() + "p" + Math.round(s.fps());
		return pw + " x " + ph + " at " + Math.round(outFps) + " fps" + from + (held ? "" : ", showing " + shownFps + " a second");
	}

	public String videoId() {
		return videoId;
	}

	public String title() {
		return title;
	}

	public double duration() {
		YouTube.Stream s = stream;
		return s == null ? 0 : s.video().duration();
	}

	public String problem() {
		return error;
	}

	public boolean loading() {
		return error == null && !videoId.isEmpty() && drawn == 0;
	}

	// ------------------------------------------------------------------ playing

	/** Picture size: the video at no more than the chosen quality, inside the screen's shape (letterboxed). */
	private void fit() {
		YouTube.Stream s = stream;
		int vw = s == null ? 1920 : Math.max(16, s.width()), vh = s == null ? 1080 : Math.max(16, s.height());
		double scale = Math.min(1, Settings.effectiveQuality() / (double) vh);
		double dw = vw * scale, dh = vh * scale, aspect = screen.w() / (double) screen.h();
		double tw, th;
		if (aspect >= dw / dh) {
			th = dh;
			tw = dh * aspect;
		} else {
			tw = dw;
			th = dw / aspect;
		}
		double shrink = Math.min(1, MAX_SIDE / Math.max(tw, th));
		int w = Math.max(2, (int) (tw * shrink) & ~1), h = Math.max(2, (int) (th * shrink) & ~1);
		if (tex != null && (w != pw || h != ph)) {
			Minecraft.getInstance().getTextureManager().release(texId);
			tex = null;
		}
		pw = w;
		ph = h;
		if (tex == null) {
			tex = new VideoTexture(pw, ph, false);
			texId = CinemaMod.id("screen/" + number + "_" + pw + "x" + ph);
			tex.register(texId);
		}
	}

	/** Starts ffmpeg from a spot. With {@code hold} it shows the first picture there and waits. */
	private void start(double from, boolean hold) {
		stop();
		YouTube.Stream s = stream;
		Path f = file;
		if (s == null && f == null) return;
		if (Tools.ffmpeg == null) {
			error = "ffmpeg is missing. Type /tv tools.";
			return;
		}
		try {
			fit();
			boolean live = s != null && s.live();
			double fps = Math.min(s == null ? 30 : Math.max(5, s.fps()), refresh());
			if (Settings.fps() > 0) fps = Math.min(fps, Settings.fps());
			outFps = fps;
			double rateFps = fps;
			String videoIn = f != null ? f.toString() : s.videoUrl() != null ? s.videoUrl() : s.audioUrl();
			String audioIn = f != null ? f.toString() : s.audioUrl() != null ? s.audioUrl() : s.videoUrl();
			String rate = String.format(Locale.ROOT, "%.4f", fps);
			List<String> v = input(videoIn, from, live, f == null ? s.headers() : Map.of());
			v.addAll(List.of("-map", "0:v:0", "-an", "-sn", "-dn", "-filter_threads", "4", "-vf",
					"fps=" + rate + ",scale=" + pw + ":" + ph + ":force_original_aspect_ratio=decrease:force_divisible_by=2:flags=" + (pw * ph > 2_100_000 ? "bilinear" : "bicubic")
							+ ",pad=" + pw + ":" + ph + ":(ow-iw)/2:(oh-ih)/2:black",
					"-pix_fmt", "rgba", "-f", "rawvideo", "pipe:1"));
			List<String> a = input(audioIn, from, live, f == null ? s.headers() : Map.of());
			a.addAll(List.of("-map", "0:a:0?", "-vn", "-sn", "-dn", "-ac", "2", "-ar", "48000", "-f", "s16le", "pipe:1"));
			Process vp = process(v), ap = process(a);
			video = vp;
			audio = ap;
			startedAt = from;
			holdAt = from;
			startedWhen = System.nanoTime();
			firstPictureWhen = 0;
			speaker = null;
			silent = false;
			ended = false;
			frames = 0;
			dropped = 0;
			held = hold;
			heldSince = startedWhen;
			heldNanos = 0;
			running = true;
			int mine = ++run;
			Frames fr = new Frames(pw * ph * 4);
			pictures = fr;
			thread("Cinema picture", () -> showPictures(vp, rateFps, mine, fr));
			thread("Cinema sound", () -> playSound(ap, mine));
		} catch (IOException | RuntimeException e) {
			CinemaMod.LOG.warn("Couldn't play {}", videoId, e);
			error = "Couldn't start the video: " + e.getMessage();
			stop();
		}
	}

	private static List<String> input(String in, double from, boolean live, Map<String, String> headers) {
		List<String> c = new ArrayList<>(List.of(Tools.ffmpeg.toString(), "-nostdin", "-hide_banner", "-loglevel", "error", "-threads", "0"));
		if (in.startsWith("http")) {
			String ua = headers.getOrDefault("User-Agent", "Mozilla/5.0");
			StringBuilder h = new StringBuilder();
			for (var e : headers.entrySet()) if (!e.getKey().equalsIgnoreCase("User-Agent")) h.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
			c.addAll(List.of("-user_agent", ua, "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_on_network_error", "1", "-reconnect_delay_max", "5"));
			if (!h.isEmpty()) c.addAll(List.of("-headers", h.toString()));
		}
		if (!live && from > 0.05) c.addAll(List.of("-ss", String.format(Locale.ROOT, "%.3f", from)));
		c.addAll(List.of("-i", in));
		return c;
	}

	private static double refresh() {
		try {
			VideoMode mode = Minecraft.getInstance().getWindow().getActiveVideoMode();
			return mode == null || mode.getRefreshRate() < 20 ? 60 : Math.min(120, mode.getRefreshRate());
		} catch (RuntimeException e) {
			return 60;
		}
	}

	private static Process process(List<String> command) throws IOException {
		ProcessBuilder pb = new ProcessBuilder(command);
		pb.redirectError(ProcessBuilder.Redirect.DISCARD);
		Process p = pb.start();
		p.getOutputStream().close();
		return p;
	}

	private static void thread(String name, Runnable work) {
		Thread t = new Thread(work, name);
		t.setDaemon(true);
		t.start();
	}

	/** Reads pictures as fast as ffmpeg makes them and puts each one up when the sound reaches it. */
	private void showPictures(Process p, double fps, int mine, Frames fr) {
		try (ReadableByteChannel in = Channels.newChannel(p.getInputStream())) {
			ByteBuffer into = fr.back();
			for (long n = 0; run == mine; n++) {
				into.clear();
				while (into.hasRemaining()) if (in.read(into) < 0) return;
				double due = startedAt + n / fps;
				if (n > 0 && clock() - due > 1.5 / fps) { // behind: skip rather than fall further back
					dropped++;
					continue;
				}
				while (run == mine) {
					double wait = due - clock();
					if (wait <= 0) break;
					LockSupport.parkNanos((long) Math.min(wait * 1e9, 2_000_000));
				}
				if (run != mine) return;
				if (n == 0) firstPictureWhen = System.nanoTime(); // the sound starts now (see playSound)
				into = fr.publish(into);
				frames++;
			}
		} catch (IOException ignored) {
			// stopped
		} finally {
			if (run == mine && silent && frames > 0) ended = true;
			Minecraft.getInstance().execute(() -> {
				if (pictures == fr) pictures = null;
				fr.free();
			});
		}
	}

	private void playSound(Process p, int mine) {
		AudioFormat format = new AudioFormat(48000, 16, 2, true, false);
		boolean natural = false;
		try (InputStream in = p.getInputStream(); SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
			byte[] buf = new byte[3840];
			int n = in.readNBytes(buf, 0, buf.length);
			if (n <= 0) {
				silent = true; // no sound: the picture runs on the PC's clock
				return;
			}
			line.open(format, 19200);
			// Wait for the first picture before the sound starts: after a seek a big stream's picture can take seconds
			// longer than its sound, and a clock that ran ahead would make every picture late (a frozen screen).
			long waitFrom = System.nanoTime();
			while (run == mine && firstPictureWhen == 0 && System.nanoTime() - waitFrom < 20_000_000_000L) LockSupport.parkNanos(2_000_000);
			if (run != mine) return;
			speaker = line;
			boolean on = false;
			while (n > 0 && run == mine) {
				float l1 = ll, r1 = rl, l2 = lr, r2 = rr;
				for (int i = 0; i + 3 < n; i += 4) {
					int sl = (short) (buf[i] & 255 | buf[i + 1] << 8), sr = (short) (buf[i + 2] & 255 | buf[i + 3] << 8);
					int ol = Math.max(-32768, Math.min(32767, Math.round(sl * l1 + sr * r1)));
					int or = Math.max(-32768, Math.min(32767, Math.round(sl * l2 + sr * r2)));
					buf[i] = (byte) ol;
					buf[i + 1] = (byte) (ol >> 8);
					buf[i + 2] = (byte) or;
					buf[i + 3] = (byte) (or >> 8);
				}
				// Held (paused): the line stops where it is and ffmpeg waits behind it. A write cut short by the pause
				// carries on from where it stopped.
				for (int off = 0, len = n - n % 4; off < len && run == mine;) {
					if (held) {
						if (on) line.stop();
						on = false;
						LockSupport.parkNanos(3_000_000);
						continue;
					}
					if (!on) line.start();
					on = true;
					off += line.write(buf, off, len - off);
				}
				n = in.readNBytes(buf, 0, buf.length);
			}
			while (held && run == mine) LockSupport.parkNanos(5_000_000);
			if (run == mine) {
				line.drain();
				natural = true;
			}
		} catch (Exception e) {
			CinemaMod.LOG.warn("Sound stopped: {}", e.toString());
			silent = true;
		} finally {
			if (run == mine) {
				speaker = null;
				if (natural && frames > 0) ended = true;
			}
		}
	}

	/** Pauses without stopping ffmpeg. */
	private void hold() {
		if (!running || held) return;
		heldSince = System.nanoTime();
		held = true;
		SourceDataLine l = speaker;
		if (l != null) l.stop();
		holdAt = clock();
	}

	/** Plays on after {@link #hold()}: instant, unless it was held so long that YouTube may have let go. */
	private void resume() {
		if (!running) {
			if (playable()) start(holdAt, false);
			return;
		}
		if (!held) return;
		long now = System.nanoTime();
		if (now - heldSince > 10 * 60_000_000_000L) {
			start(clock(), false);
			return;
		}
		long first = firstPictureWhen;
		if (first != 0) heldNanos += now - Math.max(heldSince, first);
		held = false;
		SourceDataLine l = speaker;
		if (l != null) l.start();
	}

	/** Starts again at the same spot with the current quality and frame rate settings. */
	public void reload() {
		if (videoId.isEmpty()) return;
		double at = clock();
		boolean paused = wantPaused;
		String id = videoId;
		videoId = "";
		open(id, at, paused);
	}

	private void stop() {
		if (running) holdAt = clock();
		running = false;
		held = false;
		run++;
		SourceDataLine l = speaker;
		if (l != null) l.flush(); // a write waiting on a full line returns now
		speaker = null;
		for (Process p : new Process[] { video, audio }) if (p != null) p.destroyForcibly();
		video = audio = null;
	}

	private void stopAll() {
		stop();
		Process d = downloader;
		if (d != null) d.destroyForcibly();
		downloader = null;
		stream = null;
		forgetFile();
	}

	// ------------------------------------------------------------------ every tick

	/** Client thread, every tick. Returns true once, when the video has ended by itself. */
	public boolean tick(Minecraft mc, boolean paused) {
		if (paused != gamePaused) {
			gamePaused = paused;
			if (paused) hold();
			else if (!wantPaused && playable() && error == null) resume();
		}
		hear(mc);
		paintCard();
		// Streaming gave nothing for a while: download the video instead (once).
		if (running && !held && frames == 0 && stream != null && file == null && !fallbackTried && System.nanoTime() - startedWhen > 25_000_000_000L) {
			fallbackTried = true;
			download();
		}
		if (ended) {
			ended = false;
			running = false;
			return true;
		}
		return false;
	}

	/** 3D sound: the screen's left and right edges are its speakers, heard by distance and by which way you face. */
	private void hear(Minecraft mc) {
		var player = mc.player;
		if (player == null) {
			ll = rl = lr = rr = 0;
			return;
		}
		Vec3 ear = player.getEyePosition();
		Vec3 left = screen.edge(false), right = screen.edge(true);
		double yaw = Math.toRadians(player.getYRot());
		double rightX = -Math.cos(yaw), rightZ = -Math.sin(yaw);
		double lookX = -Math.sin(yaw), lookZ = Math.cos(yaw);
		float master = volume / 100f * mc.options.getSoundSourceVolume(SoundSource.MASTER) * mc.options.getSoundSourceVolume(SoundSource.RECORDS)
				* Float.parseFloat(Settings.get("volume", "1.0"));
		double a = 0, b = 0, c = 0, d = 0, energy = 0;
		double range = HEARING + Math.max(screen.w(), screen.h());
		for (int side = 0; side < 2; side++) {
			Vec3 s = side == 0 ? left : right;
			double dx = s.x - ear.x, dy = s.y - ear.y, dz = s.z - ear.z;
			double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
			double g = Math.pow(Math.max(0, 1 - dist / range), 1.4);
			if (g <= 0) continue;
			double pan = dist < 0.3 ? 0 : (dx * rightX + dz * rightZ) / dist;
			double front = dist < 0.3 ? 1 : (dx * lookX + dz * lookZ) / dist;
			if (front < 0) g *= 1 + front * 0.25;
			double gl = g * Math.sqrt((1 - pan) / 2), gr = g * Math.sqrt((1 + pan) / 2);
			if (side == 0) {
				a += gl;
				c += gr;
			} else {
				b += gl;
				d += gr;
			}
			energy += g * g;
		}
		double norm = energy > 1 ? 1 / Math.sqrt(energy) : 1;
		float k = (float) (norm * master * 1.4);
		ll = (float) a * k;
		rl = (float) b * k;
		lr = (float) c * k;
		rr = (float) d * k;
	}

	private boolean showsCard() {
		return !videoId.isEmpty() && (error != null || drawn == 0);
	}

	/** The loading wheel's centre and radius on the card, as fractions of its width, height and height; null when none. */
	public float[] wheel() {
		if (!showsCard() || error != null || cardTex == null || cardShown == null) return null;
		float[] w = Card.wheel(cardTex.width, cardTex.height);
		return new float[] { w[0] / cardTex.width, w[1] / cardTex.height, w[2] / cardTex.height };
	}

	private void paintCard() {
		if (!showsCard()) return;
		long now = System.currentTimeMillis();
		if (now - cardPainted < 100) return;
		int ch = 540, cw = (int) Math.min(1920, Math.round(ch * screen.w() / (double) screen.h())) & ~1;
		if (cw < 300) {
			cw = 540;
			ch = (int) Math.min(1920, Math.round(cw * screen.h() / (double) screen.w())) & ~1;
		}
		if (cardTex != null && (cardTex.width != cw || cardTex.height != ch)) {
			Minecraft.getInstance().getTextureManager().release(cardId);
			cardTex = null;
			cardKey = "";
		}
		if (cardTex == null) {
			cardTex = new VideoTexture(cw, ch);
			cardId = CinemaMod.id("card/" + number + "_" + cw + "x" + ch);
			cardTex.register(cardId);
			cardShown = null;
		}
		// painted again only when something on it changed: the wheel itself is drawn by ScreenRenderer every frame
		String st = error == null && !Tools.status.isEmpty() ? Tools.status : status;
		YouTube.Stream str = stream;
		String channel = str == null ? "" : str.video().channel();
		BufferedImage th = thumb;
		double p = Math.round(progress * 100) / 100.0;
		String key = cw + "x" + ch + "|" + title + "|" + channel + "|" + st + "|" + p + "|" + error + "|" + (th != null);
		if (!cardPainting && !key.equals(cardKey)) {
			cardPainting = true;
			cardKey = key;
			cardPainted = now;
			int w = cw, h = ch;
			String t = title, e = error;
			YouTube.WORKER.execute(() -> {
				try {
					cardImg = Card.paint(w, h, t, channel, st, p, e, th);
				} catch (RuntimeException ex) {
					CinemaMod.LOG.warn("Card failed", ex);
					cardKey = "";
				} finally {
					cardPainting = false;
				}
			});
		}
		BufferedImage img = cardImg;
		if (img == null || img == cardShown || img.getWidth() != cw || img.getHeight() != ch) return;
		cardShown = img;
		int[] all = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
		NativeImage px = cardTex.pixels();
		long dst = px.getPointer();
		for (int i = 0; i < all.length; i++) {
			int col = all[i]; // ARGB -> RGBA bytes
			MemoryUtil.memPutInt(dst + i * 4L, (col & 0xFF00FF00) | (col >> 16 & 0xFF) | (col & 0xFF) << 16);
		}
		cardTex.upload();
	}

	/** Render thread: the texture to draw on the screen right now, or null for none (the screen looks off). */
	public Identifier texture() {
		if (videoId.isEmpty()) return null;
		Frames fr = pictures;
		ByteBuffer frame = fr == null ? null : fr.take();
		if (frame != null) {
			if (error == null && tex != null && fr.size == pw * ph * 4) {
				frame.clear();
				tex.upload(frame); // straight from ffmpeg's buffer to the graphics card
				drawn++;
				shownThisSecond++;
			}
			fr.done(frame);
		}
		long now = System.nanoTime();
		if (now - secondStart >= 1_000_000_000L) {
			shownFps = shownThisSecond;
			shownThisSecond = 0;
			secondStart = now;
		}
		if (showsCard()) return cardId;
		return texId;
	}


	// ------------------------------------------------------------------ fallback: download first

	private void download() {
		if (Tools.ytDlp == null) return;
		status = "Streaming was slow, downloading instead...";
		error = null;
		drawn = 0;
		String id = videoId;
		int q = Settings.effectiveQuality();
		stop();
		YouTube.WORKER.execute(() -> {
			try {
				Path dir = Settings.folder().resolve("cache");
				Files.createDirectories(dir);
				Path out = dir.resolve(id + "_" + q + ".mkv");
				if (!Files.isRegularFile(out)) {
					List<String> cmd = new ArrayList<>(List.of(Tools.ytDlp.toString(), "--ignore-config", "--no-playlist", "--no-warnings", "--newline",
							"--socket-timeout", "20", "--retries", "5", "-P", dir.toString(), "-o", id + "_" + q + ".%(ext)s",
							"--progress-template", "download:PROG\t%(progress._percent_str)s", "-f", "bv*+ba/b", "-S", "res:" + q + ",fps,vcodec:vp9,acodec:opus",
							"--merge-output-format", "mkv", "--remote-components", "ejs:github"));
					if (Tools.ffmpeg != null) cmd.addAll(List.of("--ffmpeg-location", Tools.ffmpeg.getParent().toString()));
					if (Tools.deno != null) cmd.addAll(List.of("--js-runtimes", "deno:" + Tools.deno));
					cmd.addAll(Login.args());
					cmd.addAll(List.of("--", "https://www.youtube.com/watch?v=" + id));
					ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
					pb.environment().put("PYTHONIOENCODING", "utf-8");
					Process p = pb.start();
					downloader = p;
					p.getOutputStream().close();
					int part = 0;
					double last = 0;
					try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
						for (String line; (line = in.readLine()) != null;) {
							if (closed || !id.equals(videoId)) {
								p.destroyForcibly();
								return;
							}
							if (!line.startsWith("PROG\t")) continue;
							try {
								double pct = Double.parseDouble(line.substring(5).replace("%", "").trim()) / 100;
								if (pct < last - 0.5) part++;
								last = pct;
								progress = part == 0 ? pct * 0.9 : 0.9 + pct * 0.1;
								status = part == 0 ? "Downloading the picture..." : "Downloading the sound...";
							} catch (RuntimeException ignored) {
								// not a number yet
							}
						}
					}
					p.waitFor();
				}
				Minecraft.getInstance().execute(() -> {
					if (closed || !id.equals(videoId)) return;
					if (!Files.isRegularFile(out)) {
						error = "Couldn't get that video. Try again in a moment.";
						return;
					}
					file = out;
					progress = 0;
					start(holdAt, wantPaused || gamePaused);
				});
			} catch (Exception e) {
				CinemaMod.LOG.warn("Download failed", e);
				error = "Couldn't download that video.";
			}
		});
	}


	private void forgetFile() {
		Path f = file;
		file = null;
		if (f == null) return;
		Thread t = new Thread(() -> {
			try {
				Thread.sleep(1500); // let ffmpeg let go of it
				Files.deleteIfExists(f);
			} catch (Exception ignored) {
				// in use: cleared on the next start
			}
		}, "Cinema tidy");
		t.setDaemon(true);
		t.start();
	}

	/** Client thread: stops everything and frees the textures. Returns where the video got to. */
	public double close() {
		double at = clock();
		closed = true;
		stopAll();
		var tm = Minecraft.getInstance().getTextureManager();
		if (tex != null) tm.release(texId);
		if (cardTex != null) tm.release(cardId);
		tex = null;
		cardTex = null;
		return at;
	}
}
