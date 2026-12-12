package net.stxr.cinema.client;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.stxr.cinema.block.Control;
import net.stxr.cinema.block.ScreenState;
import net.stxr.cinema.util.Video;

/** The client side asking the singleplayer world to change a screen (the remote, autoplay, saving where a video got to). */
public final class ClientControl {
	private ClientControl() {}

	public static boolean available() {
		Minecraft mc = Minecraft.getInstance();
		return mc.hasSingleplayerServer() && mc.level != null;
	}

	private static void onServer(Consumer<ServerLevel> work) {
		Minecraft mc = Minecraft.getInstance();
		var server = mc.getSingleplayerServer();
		if (server == null || mc.level == null) return;
		ResourceKey<Level> dim = mc.level.dimension();
		server.execute(() -> {
			ServerLevel level = server.getLevel(dim);
			if (level != null) work.accept(level);
		});
	}

	public static void change(BlockPos anchor, Consumer<ScreenState> change) {
		onServer(level -> Control.change(level, anchor, change));
	}

	public static void savePosition(BlockPos anchor, double seconds) {
		onServer(level -> Control.savePosition(level, anchor, seconds));
	}

	public static void describe(BlockPos anchor, Video v) {
		onServer(level -> Control.describe(level, anchor, v));
	}

	public static void next(BlockPos anchor, boolean asked) {
		onServer(level -> Control.next(level, anchor, asked));
	}
}
