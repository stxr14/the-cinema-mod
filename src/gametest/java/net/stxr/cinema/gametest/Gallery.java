package net.stxr.cinema.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.client.play.Playback;
import net.stxr.cinema.client.play.Playbacks;
import net.stxr.cinema.client.ui.RemoteScreen;

/** Builds two rooms, plays a video in each and takes the Modrinth gallery shots (run with -Pgallery). */
final class Gallery {
	private static final String VIDEO = "aqz-KE-bpKQ"; // Big Buck Bunny (Blender Foundation, CC BY 3.0)

	private Gallery() {}

	static void shoot(ClientGameTestContext ctx) {
		try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
			TestServerContext s = sp.getServer();
			for (String c : new String[] { "gamemode creative @a", "time set 6000", "weather clear", "gamerule advance_time false",
					"gamerule advance_weather false" })
				s.runCommand(c);

			// A home cinema: dark walls, red carpet, three rows of seats and a 16 x 9 screen on a little stage.
			cmd(s, "fill -14 99 -3 13 116 24 air");
			cmd(s, "fill -14 99 -3 13 99 24 dark_oak_planks");
			cmd(s, "fill -14 116 -3 13 116 24 black_concrete");
			cmd(s, "fill -14 100 -3 -14 115 24 black_concrete");
			cmd(s, "fill 13 100 -3 13 115 24 black_concrete");
			cmd(s, "fill -14 100 24 13 115 24 black_concrete");
			cmd(s, "fill -14 100 -3 13 115 -3 black_concrete");
			cmd(s, "fill -13 100 -2 12 100 23 red_carpet");
			cmd(s, "fill -11 100 18 10 101 23 dark_oak_planks");
			for (int z : new int[] { 5, 8, 11 }) {
				cmd(s, "fill -9 100 " + z + " -2 100 " + z + " crimson_stairs[facing=north]");
				cmd(s, "fill 1 100 " + z + " 8 100 " + z + " crimson_stairs[facing=north]");
			}
			for (int z : new int[] { 0, 7, 14, 21 }) {
				cmd(s, "setblock -14 105 " + z + " shroomlight");
				cmd(s, "setblock 13 105 " + z + " shroomlight");
			}
			for (int z = -1; z <= 17; z += 3) { // step lights along the floor
				cmd(s, "setblock -14 101 " + z + " shroomlight");
				cmd(s, "setblock 13 101 " + z + " shroomlight");
			}
			for (int z : new int[] { 5, 8, 11 }) { // and at the ends of each row
				cmd(s, "setblock -10 100 " + z + " shroomlight");
				cmd(s, "setblock 9 100 " + z + " shroomlight");
			}
			cmd(s, "fill -8 102 21 7 110 21 cinema:tv_block[facing=north]");

			// Cinema shots
			s.runCommand("tp @a 0.5 100 0.5 0 -4");
			sp.getConnection().waitForChunksRender();
			ctx.runOnClient(mc -> {
				if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle();
			});
			BlockPos cinema = ctx.computeOnClient(mc -> Screens.at(mc.level, new BlockPos(0, 105, 21)).orElseThrow().anchor());
			command(ctx, "tv play " + VIDEO);
			ctx.waitFor(mc -> { // the loading screen, once its card has been painted
				Playback p = Playbacks.get(cinema);
				return p != null && p.wheel() != null;
			}, 20 * 30);
			ctx.waitTicks(4);
			ctx.takeScreenshot("gallery-5-loading");
			waitPlaying(ctx, cinema);
			command(ctx, "tv seek 72");
			ctx.waitFor(mc -> {
				Playback p = Playbacks.get(cinema);
				return p != null && (p.problem() != null || p.clock() > 73);
			}, 20 * 90);
			ctx.waitTicks(40);
			ctx.takeScreenshot("gallery-1-cinema");
			ctx.runOnClient(mc -> {
				mc.options.guiScale().set(3);
				mc.resizeGui();
				RemoteScreen.open(cinema, "big buck bunny");
			});
			ctx.waitForScreen(RemoteScreen.class);
			ctx.waitTicks(20 * 10);
			ctx.getInput().setCursorPos(-10, -10);
			ctx.waitTicks(5);
			ctx.takeScreenshot("gallery-2-remote");
			ctx.runOnClient(mc -> ((RemoteScreen) mc.gui.screen()).showSettingsForTests());
			ctx.waitTicks(20);
			ctx.takeScreenshot("gallery-4-settings");
			ctx.setScreen(() -> null);
			command(ctx, "tv stop");

			// Living room shot (built after getting there: fill only works in loaded chunks)
			s.runCommand("tp @a 100.5 100 0.5 0 -2");
			sp.getConnection().waitForChunksRender();
			ctx.waitTicks(20);
			// A sunny living room far away: a 7 x 4 TV on a stand, a sofa and some plants.
			cmd(s, "fill 88 99 -4 114 112 16 air");
			cmd(s, "fill 88 99 -4 114 99 16 grass_block");
			cmd(s, "fill 92 99 -1 110 99 13 stripped_birch_log[axis=x]");
			cmd(s, "fill 92 100 13 110 106 13 white_concrete");
			cmd(s, "fill 92 100 -1 92 106 13 white_concrete");
			cmd(s, "fill 110 100 -1 110 106 13 white_concrete");
			cmd(s, "fill 95 100 12 105 100 12 spruce_slab");
			cmd(s, "fill 97 101 12 103 104 12 cinema:tv_block[facing=north]");
			cmd(s, "fill 97 100 5 103 100 5 smooth_quartz_stairs[facing=north]");
			cmd(s, "setblock 96 100 5 smooth_quartz_stairs[facing=east]");
			cmd(s, "setblock 104 100 5 smooth_quartz_stairs[facing=west]");
			cmd(s, "setblock 93 100 11 potted_bamboo");
			cmd(s, "setblock 109 100 11 flowering_azalea");
			cmd(s, "setblock 94 100 12 potted_fern");
			cmd(s, "setblock 106 100 12 flowering_azalea");
			cmd(s, "fill 98 100 7 102 100 9 white_carpet");

			s.runCommand("tp @a 100.5 100 0.5 0 -7");
			ctx.waitTicks(20);
			BlockPos living = ctx.computeOnClient(mc -> Screens.at(mc.level, new BlockPos(100, 102, 12)).orElseThrow().anchor());
			play(ctx, living, 365);
			ctx.waitTicks(40);
			ctx.takeScreenshot("gallery-3-living-room");
			command(ctx, "tv stop");
		}
	}

	private static void play(ClientGameTestContext ctx, BlockPos anchor, int seconds) {
		command(ctx, "tv play " + VIDEO);
		waitPlaying(ctx, anchor);
		command(ctx, "tv seek " + seconds);
		ctx.waitFor(mc -> { // pictures from the new spot are up once the sound clock has moved past it
			Playback p = Playbacks.get(anchor);
			return p != null && (p.problem() != null || p.clock() > seconds + 1);
		}, 20 * 90);
	}

	private static void waitPlaying(ClientGameTestContext ctx, BlockPos anchor) {
		ctx.waitFor(mc -> {
			Playback p = Playbacks.get(anchor);
			return p != null && (p.problem() != null || (!p.loading() && p.playing()));
		}, 20 * 90);
	}

	private static void cmd(TestServerContext s, String c) {
		s.runCommand(c);
	}

	private static void command(ClientGameTestContext ctx, String c) {
		ctx.runOnClient(mc -> mc.player.connection.sendCommand(c));
		ctx.waitTicks(4);
	}
}
