package net.stxr.cinema.gametest.mixin;

import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * For -Pclicktest: swallows every click just before the open screen would get it, the way Essential's overlays can.
 * Or swallows the whole mouse event. The remote must still work.
 */
@Mixin(MouseHandler.class)
public abstract class SwallowClicksMixin {
	/** Swallows the whole mouse event, before any other mod sees it. */
	@Inject(method = "onButton", at = @At("HEAD"), cancellable = true, order = 100)
	private void cinemaTest$swallowAll(long handle, MouseButtonInfo button, int action, CallbackInfo ci) {
		if (Boolean.getBoolean("cinema.test.swallowAll")) ci.cancel();
	}

	@Inject(method = "onButton", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/Screen;mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z"), cancellable = true)
	private void cinemaTest$swallow(long handle, MouseButtonInfo button, int action, CallbackInfo ci) {
		if (Boolean.getBoolean("cinema.test.swallowClicks")) ci.cancel();
	}
}
