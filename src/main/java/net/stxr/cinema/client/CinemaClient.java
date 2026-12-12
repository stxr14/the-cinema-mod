package net.stxr.cinema.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.block.Control;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.block.TvBlock;
import net.stxr.cinema.client.play.Playbacks;
import net.stxr.cinema.client.play.ScreenRenderer;
import net.stxr.cinema.client.ui.RemoteScreen;
import net.stxr.cinema.client.yt.Login;
import net.stxr.cinema.client.yt.Tools;

public final class CinemaClient implements ClientModInitializer {
	private static boolean greeted;

	@Override
	public void onInitializeClient() {
		Settings.load();
		Tools.look();
		clearCache();

		TvBlock.openRemote = pos -> {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) return;
			Screens.at(mc.level, pos).ifPresent(s -> RemoteScreen.open(s.anchor(), null));
		};
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> TvCommands.register(dispatcher));

		LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
			try {
				ScreenRenderer.render(ctx.levelState().cameraRenderState.pos, ctx.submitNodeCollector(), ctx.poseStack());
			} catch (RuntimeException e) {
				CinemaMod.LOG.warn("Drawing screens failed", e);
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(Playbacks::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(Playbacks::closeAll));
		// Save where every playing video got to before the world is written to disk.
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> Playbacks.LIVE.forEach((spot, at) -> {
			var level = server.getLevel(spot.dimension());
			if (level != null) Control.savePosition(level, spot.anchor(), at);
		}));
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
			if (!client.hasSingleplayerServer() || greeted) return;
			greeted = true;
			if (!Login.signedIn()) {
				Chat.say(Chat.text("Place a TV Block, then ").append(Chat.button("sign in to YouTube", "/tv signin", "Sign in to YouTube in a window of your browser (stays on this PC)"))
						.append(Chat.text(" to start watching.")));
			}
		}));
	}

	/** Videos downloaded when streaming failed are never kept between game starts. */
	private static void clearCache() {
		Thread t = new Thread(() -> {
			Path dir = Settings.folder().resolve("cache");
			if (!Files.isDirectory(dir)) return;
			try (var all = Files.walk(dir)) {
				for (Path p : all.sorted(Comparator.reverseOrder()).toList()) if (!p.equals(dir)) Files.deleteIfExists(p);
			} catch (Exception ignored) {
				// in use: next time
			}
		}, "Cinema tidy");
		t.setDaemon(true);
		t.start();
	}
}
