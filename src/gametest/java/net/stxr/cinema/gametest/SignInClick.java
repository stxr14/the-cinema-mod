package net.stxr.cinema.gametest;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.client.ui.RemoteScreen;
import net.stxr.cinema.client.yt.Login;

/**
 * gradlew runClientGameTest -Pclicktest: signed out, clicks the remote's buttons with the real mouse. The sign-in
 * window opens out of sight; closing it without signing in must explain itself in the remote, and Cancel must work.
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

			// 1. Sign in opens the window; closing it without signing in says so in the remote
			click(ctx, 1);
			ctx.waitFor(mc -> Login.phase() == Login.Phase.WINDOW, 20 * 10);
			check(Login.phase() == Login.Phase.WINDOW, "clicking Sign in opens the sign-in window (" + Login.using() + ")");
			ctx.waitTicks(20 * 4);
			ctx.takeScreenshot("click-2-window-open");
			closeBrowser();
			ctx.waitFor(mc -> Login.phase() == Login.Phase.IDLE, 20 * 60);
			ctx.waitTicks(10);
			check(Login.problem().startsWith("Didn't see a YouTube sign-in"), "closing it without signing in explains itself (" + Login.problem() + ")");
			check(!Login.signedIn(), "still signed out");
			ctx.takeScreenshot("click-3-not-signed-in");

			// 2. Cancel closes the window and stops
			click(ctx, 1);
			ctx.waitFor(mc -> Login.phase() == Login.Phase.WINDOW, 20 * 10);
			ctx.waitTicks(20 * 3);
			click(ctx, 2);
			ctx.waitFor(mc -> Login.phase() == Login.Phase.IDLE, 20 * 30);
			check(Login.phase() == Login.Phase.IDLE, "Cancel stops signing in");
			check(Login.problem().isEmpty(), "Cancel shows no error (" + Login.problem() + ")");
			ctx.takeScreenshot("click-4-cancelled");
			ctx.waitTicks(20 * 2);
			check(ProcessHandle.current().descendants().noneMatch(SignInClick::isBrowser), "Cancel closes the sign-in window");
		}
		System.out.println("[Cinema click] " + (results.stream().allMatch(r -> r.startsWith("PASS")) ? "ALL PASSED" : "SOME FAILED"));
	}

	/** Clicks the panel's Sign in (1) or Cancel (2) button. */
	private static void click(ClientGameTestContext ctx, int which) {
		double[] at = ctx.computeOnClient(mc -> {
			int[] b = ((RemoteScreen) mc.gui.screen()).signInButtonForTests();
			double scale = mc.getWindow().getGuiScale();
			return new double[] { b[0] * scale, b[which] * scale };
		});
		ctx.getInput().setCursorPos(at[0], at[1]);
		ctx.waitTicks(2);
		ctx.getInput().pressMouse(0);
		ctx.waitTicks(4);
	}

	private static boolean isBrowser(ProcessHandle p) {
		String cmd = p.info().command().orElse("").toLowerCase();
		return cmd.endsWith("chrome.exe") || cmd.endsWith("msedge.exe") || cmd.endsWith("brave.exe") || cmd.contains("chrom") || cmd.contains("edge");
	}

	/** Closes the out-of-sight sign-in window, as the player closing it would. */
	private static void closeBrowser() {
		ProcessHandle.current().descendants().filter(SignInClick::isBrowser).forEach(ProcessHandle::destroy);
	}
}
