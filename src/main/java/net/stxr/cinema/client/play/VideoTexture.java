package net.stxr.cinema.client.play;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/**
 * A texture the mod fills itself: video pictures, loading cards, thumbnails. Keeps its pixels in memory and copies
 * them to the graphics card on {@link #upload()}. Drawn smoothly (linear filtering), like a video player, not crisp
 * like Minecraft's pixel art. Releasing its name in the texture manager frees it.
 */
public final class VideoTexture implements AutoCloseable {
	public final int width, height;
	private final NativeImage pixels;
	private final TextureResources gpu;
	private boolean closed;

	public VideoTexture(int width, int height) {
		this.width = width;
		this.height = height;
		pixels = new NativeImage(width, height, false);
		GpuDevice device = RenderSystem.getDevice();
		GpuTexture tex = device.createTexture(() -> "The Cinema Mod", 5, GpuFormat.RGBA8_UNORM, width, height, 1, 1); // 5: copy into + sample
		gpu = new TextureResources(tex, device.createTextureView(tex), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
	}

	public NativeImage pixels() {
		return pixels;
	}

	public void upload() {
		if (!closed) pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), gpu.texture());
	}

	public void register(Identifier id) {
		Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(gpu) {
			@Override
			public void releaseTexture(TextureHandle handle) {
				close();
			}
		});
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		pixels.close();
		gpu.close();
	}
}
