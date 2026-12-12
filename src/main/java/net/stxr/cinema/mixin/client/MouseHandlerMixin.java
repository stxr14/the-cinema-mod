package net.stxr.cinema.mixin.client;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.stxr.cinema.client.ui.RemoteScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands mouse buttons to the remote first. Some mods (Essential's overlays, for one) check every click before the
 * open screen gets it and can swallow it; the remote's buttons must always work. The remote ignores the same click
 * if it then arrives the usual way too. Nothing is cancelled, so the game's own mouse handling carries on as normal.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	public abstract double getScaledXPos(Window window);

	@Shadow
	public abstract double getScaledYPos(Window window);

	@Inject(method = "onButton", at = @At("HEAD"))
	private void cinema$remoteFirst(long handle, MouseButtonInfo button, int action, CallbackInfo ci) {
		Window window = minecraft.getWindow();
		if (action == 1 && minecraft.gui.screen() != null && !net.stxr.cinema.client.yt.Login.signedIn()) {
			// while signed out, say where each press goes: if a click ever goes missing again, the log shows why
			net.stxr.cinema.CinemaMod.LOG.info("Mouse press: our window {}, screen {}, overlay {}", handle == window.handle(),
					minecraft.gui.screen().getClass().getName(), minecraft.gui.overlay());
		}
		if (handle != window.handle() || minecraft.gui.overlay() != null) return;
		if (!(minecraft.gui.screen() instanceof RemoteScreen remote)) return;
		MouseButtonEvent e = new MouseButtonEvent(getScaledXPos(window), getScaledYPos(window), button);
		if (action == 1) remote.earlyMouseClicked(e);
		else if (action == 0) remote.earlyMouseReleased(e);
	}
}
