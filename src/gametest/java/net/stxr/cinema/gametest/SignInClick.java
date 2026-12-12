package net.stxr.cinema.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.client.ui.RemoteScreen;
import net.stxr.cinema.client.yt.Login;

/**
 * gradlew runClientGameTest -Pclicktest: signed out, clicks the remote's Sign in button with the left mouse button, as
 * Minecraft numbers it, while a test mixin swallows clicks the way Essential's overlays can. Signing in itself stops
 * at the request (cinema.dev.signInDryRun): the test never reads this PC's browsers.
 */
final class SignInClick {
	private SignInClick() {}

	private static final List<String> results = new ArrayList<>();

	private static void check(boolean ok, String what) {
		String line = (ok ? "PASS  " : "FAIL  ") + what;
		results.add(line);
		System.out.println("[Cinema click] " + line);
	}

	static void run(ClientGameTestContext ctx) {
		try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
			sp.getServer().runCommand("gamemode creative @a");
			sp.getServer().runCommand("fill 0 100 5 3 102 5 cinema:tv_block[facing=north]");
			sp.getServer().runCommand("tp @a 1.5 99 -2 0 -3");
			sp.getConnection().waitForChunksRender();
			BlockPos anchor = ctx.computeOnClient(mc -> Screens.at(mc.level, new BlockPos(0, 100, 5)).orElseThrow().anchor());
			ctx.runOnClient(mc -> RemoteScreen.open(anchor, null));
			ctx.waitForScreen(RemoteScreen.class);
			ctx.waitTicks(20);
			ctx.takeScreenshot("click-1-signed-out");

			int before = Login.requests();
			clickSignIn(ctx, InputConstants.MOUSE_BUTTON_RIGHT);
			check(Login.requests() == before, "a right click doesn't press Sign in");
			clickSignIn(ctx, InputConstants.MOUSE_BUTTON_LEFT);
			check(Login.requests() == before + 1, "a left click presses Sign in, with clicks being swallowed");
			check(ctx.computeOnClient(mc -> mc.gui.screen() instanceof RemoteScreen), "the remote stays open");
			ctx.takeScreenshot("click-2-after-sign-in");
		}
		System.out.println("[Cinema click] " + (results.stream().allMatch(r -> r.startsWith("PASS")) ? "ALL PASSED" : "SOME FAILED"));
	}

	private static void clickSignIn(ClientGameTestContext ctx, int button) {
		double[] at = ctx.computeOnClient(mc -> {
			int[] b = ((RemoteScreen) mc.gui.screen()).signInButtonForTests();
			double scale = mc.getWindow().getGuiScale();
			return new double[] { b[0] * scale, b[1] * scale };
		});
		ctx.getInput().setCursorPos(at[0], at[1]);
		ctx.waitTicks(2);
		ctx.getInput().pressMouse(button);
		ctx.waitTicks(6);
	}
}
