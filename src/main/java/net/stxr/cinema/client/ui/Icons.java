package net.stxr.cinema.client.ui;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.client.play.VideoTexture;
import org.lwjgl.system.MemoryUtil;

/** The remote's line icons (white, tinted when drawn), smoothly scaled. Order matches tools/make_art.py. */
enum Icons {
	HOME, SEARCH, SUBS, LIKED, LATER, HISTORY, QUEUE, PLAY,
	PAUSE, STOP, NEXT, VOLUME, MUTE, AUTOPLAY, PLUS, USER,
	CLOSE, TV, CHECK, DOWNLOAD, GEAR, REFRESH;

	private static final int CELL = 32, COLS = 8;
	private static Identifier atlas;
	private static int aw, ah;

	void draw(GuiGraphicsExtractor g, int x, int y, int size, int argb) {
		Identifier id = atlas();
		if (id == null) return;
		int u = ordinal() % COLS * CELL, v = ordinal() / COLS * CELL;
		g.blit(GuiPipeline.TEXTURED, id, x, y, u, v, size, size, CELL, CELL, aw, ah, argb);
	}

	private static Identifier atlas() {
		if (atlas != null) return atlas;
		try (InputStream in = Icons.class.getResourceAsStream("/assets/cinema/textures/gui/icons.png"); NativeImage img = NativeImage.read(in)) {
			aw = img.getWidth();
			ah = img.getHeight();
			VideoTexture tex = new VideoTexture(aw, ah);
			MemoryUtil.memCopy(img.getPointer(), tex.pixels().getPointer(), (long) aw * ah * 4);
			tex.upload();
			atlas = CinemaMod.id("gui/icons_smooth");
			tex.register(atlas);
		} catch (Exception e) {
			CinemaMod.LOG.warn("Couldn't load the remote's icons", e);
		}
		return atlas;
	}
}
