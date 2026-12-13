package net.stxr.cinema.client.play;

import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import org.lwjgl.system.MemoryUtil;

/**
 * Three picture buffers passed between the thread reading ffmpeg and the render thread, so a picture goes from
 * ffmpeg to the graphics card without being copied on the way, and neither side ever waits for the other.
 */
final class Frames {
	final int size;
	private final ByteBuffer[] all = new ByteBuffer[3];
	private final ConcurrentLinkedQueue<ByteBuffer> free = new ConcurrentLinkedQueue<>();
	private final AtomicReference<ByteBuffer> ready = new AtomicReference<>();
	private boolean freed;

	Frames(int size) {
		this.size = size;
		for (int i = 0; i < all.length; i++) {
			all[i] = MemoryUtil.memAlloc(size);
			free.add(all[i]);
		}
	}

	/** Reader thread: a buffer to fill. */
	ByteBuffer back() {
		ByteBuffer b = free.poll();
		if (b == null) throw new IllegalStateException("no free picture buffer"); // can't happen with three
		return b;
	}

	/** Reader thread: the filled buffer is the newest picture. Returns the next buffer to fill. */
	ByteBuffer publish(ByteBuffer filled) {
		ByteBuffer old = ready.getAndSet(filled);
		return old != null ? old : back(); // a picture nobody took is simply overwritten
	}

	/** Render thread: the newest picture, or null if there's none since the last one. Hand it back with {@link #done}. */
	ByteBuffer take() {
		return freed ? null : ready.getAndSet(null);
	}

	void done(ByteBuffer b) {
		free.add(b);
	}

	/** Render thread, once the reader has stopped. */
	void free() {
		if (freed) return;
		freed = true;
		for (ByteBuffer b : all) MemoryUtil.memFree(b);
	}
}
