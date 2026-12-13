package net.stxr.cinema.client.ui;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import javax.imageio.ImageIO;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.client.play.VideoTexture;
import org.lwjgl.system.MemoryUtil;

/** Video thumbnails for the remote, fetched in the background and kept (the most recent 256) as textures. */
public final class Thumbs {
	private static final int MAX = 256;
	private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
	private static final ExecutorService FETCH = Executors.newFixedThreadPool(4, r -> {
		Thread t = new Thread(r, "Cinema thumbnails");
		t.setDaemon(true);
		return t;
	});
	private static final Map<String, Identifier> ready = new LinkedHashMap<>(64, 0.75f, true);
	private static final Set<String> loading = new HashSet<>();
	private static int serial;

	private Thumbs() {}

	private static final Map<String, CompletableFuture<BufferedImage>> pictures = new LinkedHashMap<>(16, 0.75f, true);

	/** The thumbnail as a picture (for a screen's loading card), or null if there's none. Any thread. */
	public static synchronized CompletableFuture<BufferedImage> picture(String videoId) {
		CompletableFuture<BufferedImage> f = pictures.get(videoId);
		if (f != null) return f;
		f = CompletableFuture.supplyAsync(() -> {
			try {
				HttpResponse<byte[]> res = HTTP.send(HttpRequest.newBuilder(URI.create("https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg"))
						.timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofByteArray());
				return res.statusCode() == 200 ? ImageIO.read(new ByteArrayInputStream(res.body())) : null;
			} catch (Exception e) {
				return null;
			}
		}, FETCH);
		pictures.put(videoId, f);
		if (pictures.size() > 12) pictures.remove(pictures.keySet().iterator().next());
		return f;
	}

	/** The thumbnail's texture, or null while it loads. Client thread. */
	static Identifier get(String videoId) {
		if (videoId == null || videoId.isEmpty()) return null;
		Identifier id = ready.get(videoId);
		if (id != null || !loading.add(videoId)) return id;
		FETCH.execute(() -> {
			try {
				HttpResponse<byte[]> res = HTTP.send(HttpRequest.newBuilder(URI.create("https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg"))
						.timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofByteArray());
				if (res.statusCode() != 200) return;
				// YouTube thumbnails are JPEGs, which NativeImage can't read: decode with ImageIO, hand over RGBA bytes.
				BufferedImage img = ImageIO.read(new ByteArrayInputStream(res.body()));
				if (img == null) return;
				int w = img.getWidth(), h = img.getHeight();
				int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
				Minecraft.getInstance().execute(() -> {
					VideoTexture tex = new VideoTexture(w, h);
					long dst = tex.pixels().getPointer();
					for (int i = 0; i < argb.length; i++) {
						int c = argb[i];
						MemoryUtil.memPutInt(dst + i * 4L, 0xFF000000 | (c & 0x0000FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16);
					}
					tex.upload();
					Identifier name = CinemaMod.id("thumb/" + serial++);
					tex.register(name);
					ready.put(videoId, name);
					if (ready.size() > MAX) {
						var oldest = ready.entrySet().iterator().next();
						Minecraft.getInstance().getTextureManager().release(oldest.getValue());
						ready.remove(oldest.getKey());
						loading.remove(oldest.getKey());
					}
				});
			} catch (Exception e) {
				CinemaMod.LOG.debug("No thumbnail for {}", videoId, e);
			}
		});
		return null;
	}
}
