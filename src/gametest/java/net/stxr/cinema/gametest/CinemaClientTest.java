package net.stxr.cinema.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.stxr.cinema.block.Screen;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.block.TvBlockEntity;
import net.stxr.cinema.client.TvCommands;
import net.stxr.cinema.client.play.Playback;
import net.stxr.cinema.client.play.Playbacks;
import net.stxr.cinema.client.ui.RemoteScreen;

/**
 * Plays a real video on a wall of TV Blocks in a fresh world: merging, /tv play, real frames, pause on Esc, the remote,
 * seeking, and that the screen remembers its video after the world is reloaded. Screenshots go to the run folder.
 * Run with: gradlew runClientGameTest
 */
public class CinemaClientTest implements FabricClientGameTest {
	private static final String VIDEO = "aqz-KE-bpKQ"; // Big Buck Bunny (Blender), 10 min, 4K60
	private static final BlockPos CORNER = new BlockPos(0, 100, 5); // the wall runs x 0..3, y 100..102
	private final List<String> report = new ArrayList<>();

	@Override
	public void runTest(ClientGameTestContext ctx) {
		if (Boolean.getBoolean("cinema.clicktest")) {
			SignInClick.run(ctx);
			return;
		}
		if (Boolean.getBoolean("cinema.gallery")) {
			Gallery.shoot(ctx);
			return;
		}
		try {
			run(ctx);
			note("ALL PASSED");
		} catch (Throwable t) {
			note("FAILED: " + t);
			throw t;
		} finally {
			try {
				Files.write(Path.of("cinema-test-report.txt"), report);
			} catch (Exception ignored) {
				// report only
			}
		}
	}

	private void run(ClientGameTestContext ctx) {
		BlockPos anchor;
		TestWorldSave save;
		try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
			save = sp.getWorldSave();
			var server = sp.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("time set noon");
			server.runCommand("weather clear");
			server.runCommand("fill -6 99 -6 10 112 12 air");
			server.runCommand("fill -6 98 -6 10 98 12 smooth_stone");
			server.runCommand("fill 0 100 5 3 102 5 cinema:tv_block[facing=north]");
			server.runCommand("tp @a 1.5 99 -2 0 -3");
			sp.getConnection().waitForChunksRender();
			ctx.waitTicks(20);

			Screen screen = ctx.computeOnClient(mc -> Screens.at(mc.level, CORNER).orElseThrow());
			check(screen.w() == 4 && screen.h() == 3, "12 TV Blocks merge into one 4 x 3 screen (got " + screen.w() + " x " + screen.h() + ")");
			anchor = screen.anchor();
			note("anchor " + anchor.toShortString());
			ctx.takeScreenshot("cinema-1-idle-wall");

			command(ctx, "tv play " + VIDEO);
			ctx.waitTicks(16);
			ctx.takeScreenshot("cinema-1b-tv-loading");
			ctx.waitFor(mc -> {
				Playback pb = Playbacks.get(anchor);
				return pb != null && (pb.problem() != null || (!pb.loading() && pb.playing()));
			}, 20 * 90);
			Playback pb = ctx.computeOnClient(mc -> Playbacks.get(anchor));
			check(pb.problem() == null, "the video plays without an error (" + pb.problem() + ")");
			ctx.waitTicks(60);
			double at = ctx.computeOnClient(mc -> pb.clock());
			check(at > 1, "the sound clock moves (" + at + " s)");
			String title = ctx.computeOnClient(mc -> be(mc, anchor).state.title);
			check(!title.isEmpty(), "the title was saved to the screen (" + title + ")");
			ctx.takeScreenshot("cinema-2-playing");

			ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
			ctx.waitTicks(10);
			check(!ctx.computeOnClient(mc -> pb.playing()), "Esc pauses the video");
			ctx.setScreen(() -> null);
			ctx.waitTicks(30);
			check(ctx.computeOnClient(mc -> pb.playing()), "closing the pause menu resumes it");

			// Pause, then play again: ffmpeg waits behind a held sound card, so it's instant and from the same spot.
			command(ctx, "tv pause");
			ctx.waitTicks(6);
			check(!ctx.computeOnClient(mc -> pb.playing()), "/tv pause pauses");
			double pausedAt = ctx.computeOnClient(mc -> pb.clock());
			ctx.waitTicks(40);
			double still = ctx.computeOnClient(mc -> pb.clock());
			check(Math.abs(still - pausedAt) < 0.05, "a paused video stays put (" + pausedAt + " -> " + still + ")");
			long asked = System.nanoTime();
			command(ctx, "tv resume");
			ctx.waitFor(mc -> pb.playing() && pb.clock() > still + 0.05, 20 * 15);
			double took = (System.nanoTime() - asked) / 1e9;
			double resumedAt = ctx.computeOnClient(mc -> pb.clock());
			check(took < 1.0, "playing again is instant (" + String.format("%.2f", took) + " s)");
			check(resumedAt - still < 1.5, "and carries on from the same spot (" + still + " -> " + resumedAt + ")");

			// The volume (like the queue) changes the screen's state, but mustn't restart the video.
			double before = ctx.computeOnClient(mc -> pb.clock());
			command(ctx, "tv volume 60");
			ctx.waitTicks(20);
			double after = ctx.computeOnClient(mc -> pb.clock());
			check(after > before + 0.6 && pb.playing(), "changing the volume doesn't restart the video (" + before + " -> " + after + ")");

			command(ctx, "tv seek 0:12");
			ctx.waitTicks(60);
			double seeked = ctx.computeOnClient(mc -> pb.clock());
			check(seeked >= 12 && seeked < 16, "/tv seek 0:12 jumps there (" + seeked + " s)");

			// A new quality applies straight away, from the same spot.
			double q0 = ctx.computeOnClient(mc -> pb.clock());
			ctx.runOnClient(mc -> TvCommands.setQuality(720));
			ctx.waitTicks(10);
			ctx.waitFor(mc -> pb.problem() != null || (!pb.loading() && pb.playing() && !pb.stats().isEmpty()), 20 * 90);
			String stats = ctx.computeOnClient(mc -> pb.stats());
			check(stats.startsWith("1280 x 960"), "/tv quality 720 applies straight away (" + stats + ")");
			check(ctx.computeOnClient(mc -> pb.clock()) >= q0, "from the same spot");
			ctx.runOnClient(mc -> TvCommands.setQuality(0));

			command(ctx, "tv queue " + VIDEO);
			ctx.waitTicks(5);
			int queued = ctx.computeOnClient(mc -> be(mc, anchor).state.queue.size());
			check(queued == 1, "/tv queue adds to the queue");

			ctx.runOnClient(mc -> RemoteScreen.open(anchor, "minecraft trailer"));
			ctx.waitForScreen(RemoteScreen.class);
			ctx.waitTicks(8);
			ctx.takeScreenshot("cinema-3a-remote-loading");
			ctx.waitTicks(20 * 12);
			ctx.takeScreenshot("cinema-3-remote-search");
			// A smaller GUI scale gives the remote the roomy layout (resizing the test window itself crashes 26.4's renderer).
			int scale = ctx.computeOnClient(mc -> mc.options.guiScale().get());
			ctx.runOnClient(mc -> {
				mc.options.guiScale().set(1);
				mc.resizeGui();
			});
			ctx.waitTicks(10);
			ctx.takeScreenshot("cinema-3b-remote-wide");
			ctx.runOnClient(mc -> ((RemoteScreen) mc.gui.screen()).showSettingsForTests());
			ctx.waitTicks(10);
			ctx.takeScreenshot("cinema-3c-remote-settings-wide");
			ctx.runOnClient(mc -> {
				mc.options.guiScale().set(scale);
				mc.resizeGui();
			});
			ctx.waitTicks(10);
			ctx.takeScreenshot("cinema-3d-remote-settings");
			ctx.runOnClient(mc -> {
				mc.options.guiScale().set(3); // a cramped remote: everything must still fit
				mc.resizeGui();
			});
			ctx.waitTicks(10);
			ctx.takeScreenshot("cinema-3e-remote-tiny");
			ctx.runOnClient(mc -> {
				mc.options.guiScale().set(scale);
				mc.resizeGui();
			});
			ctx.setScreen(() -> null);

			command(ctx, "tv pause");
			ctx.waitTicks(10);
			check(ctx.computeOnClient(mc -> be(mc, anchor).state.paused), "/tv pause saves paused");
		}
		ctx.waitTicks(20);

		// Reload the world: the screen should remember its video and where it got to.
		try (TestSingleplayerContext sp = save.open()) {
			sp.getConnection().waitForChunksRender();
			ctx.waitTicks(40);
			var state = ctx.computeOnClient(mc -> be(mc, anchor).state);
			check(VIDEO.equals(state.videoId), "after a reload the screen still has its video");
			check(state.paused, "after a reload it is still paused");
			check(state.position >= 12, "after a reload it remembers the position (" + state.position + " s)");
			check(state.queue.size() == 1, "after a reload the queue is still there");
			command(ctx, "tv resume");
			ctx.waitFor(mc -> {
				Playback p = Playbacks.get(anchor);
				return p != null && (p.problem() != null || (!p.loading() && p.playing()));
			}, 20 * 90);
			Playback p = ctx.computeOnClient(mc -> Playbacks.get(anchor));
			check(p.problem() == null && p.clock() >= 12, "/tv resume carries on from there (" + p.clock() + " s)");
			ctx.takeScreenshot("cinema-4-after-reload");
			command(ctx, "tv stop");
			ctx.waitTicks(10);
			check(!ctx.computeOnClient(mc -> be(mc, anchor).state.hasVideo()), "/tv stop clears the screen");
		}
	}

	private static TvBlockEntity be(Minecraft mc, BlockPos pos) {
		return (TvBlockEntity) mc.level.getBlockEntity(pos);
	}

	private static void command(ClientGameTestContext ctx, String cmd) {
		ctx.runOnClient(mc -> mc.player.connection.sendCommand(cmd));
		ctx.waitTicks(4);
	}

	private void check(boolean ok, String what) {
		note((ok ? "PASS  " : "FAIL  ") + what);
		if (!ok) throw new AssertionError(what);
	}

	private void note(String line) {
		report.add(line);
		System.out.println("[Cinema test] " + line);
	}
}
