package net.stxr.cinema.client.play;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.block.Screen;

/**
 * Draws each screen as one piece over its blocks: a thin bezel round the whole wall, dark glass when off, and the
 * picture (full bright, real pixels) when on. One quad per screen, however many blocks it is.
 */
public final class ScreenRenderer {
	private static final Identifier WHITE = CinemaMod.id("textures/misc/white.png");
	private static final float BEZEL = 1 / 16f;
	private static final float LIFT_BEZEL = 0.0015f, LIFT_GLASS = 0.002f;

	private ScreenRenderer() {}

	public static void render(Vec3 cam, SubmitNodeCollector col, PoseStack pose) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) return;
		for (Screen s : Playbacks.screens()) {
			if (s.centre().distanceToSqr(cam) > 160 * 160) continue;
			// only from the front: the back of a screen is just the block
			Vec3 toCam = cam.subtract(s.centre());
			if (toCam.x * s.facing().getStepX() + toCam.z * s.facing().getStepZ() <= 0) continue;
			int light = LightCoordsUtil.getLightCoords(mc.level, s.anchor().relative(s.facing()));
			col.submitCustomGeometry(pose, RenderTypes.text(WHITE), (p, vc) -> {
				int bezel = 0xFF17171B;
				float w = s.w(), h = s.h();
				quad(vc, p, cam, s, 0, 0, w, BEZEL, LIFT_BEZEL, 0, 0, 1, 1, bezel, light);
				quad(vc, p, cam, s, 0, h - BEZEL, w, h, LIFT_BEZEL, 0, 0, 1, 1, bezel, light);
				quad(vc, p, cam, s, 0, BEZEL, BEZEL, h - BEZEL, LIFT_BEZEL, 0, 0, 1, 1, bezel, light);
				quad(vc, p, cam, s, w - BEZEL, BEZEL, w, h - BEZEL, LIFT_BEZEL, 0, 0, 1, 1, bezel, light);
			});
			Playback pb = Playbacks.get(s.anchor());
			Identifier tex = pb == null ? null : pb.texture();
			if (tex != null) {
				col.submitCustomGeometry(pose, RenderTypes.text(tex), (p, vc) -> quad(vc, p, cam, s, BEZEL, BEZEL, s.w() - BEZEL, s.h() - BEZEL, LIFT_GLASS,
						0, 1, 1, 0, 0xFFFFFFFF, LightCoordsUtil.FULL_BRIGHT));
			} else {
				col.submitCustomGeometry(pose, RenderTypes.text(WHITE), (p, vc) -> quad(vc, p, cam, s, BEZEL, BEZEL, s.w() - BEZEL, s.h() - BEZEL, LIFT_GLASS,
						0, 0, 1, 1, 0xFF07080A, light));
			}
		}
	}

	/**
	 * A rectangle on the screen's front face, from (u0, v0) to (u1, v1) in blocks from its bottom-left corner.
	 * Texture: (tu0, tv0) at the bottom-left, (tu1, tv1) at the top-right.
	 */
	private static void quad(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, Screen s, float u0, float v0, float u1, float v1, float lift,
			float tu0, float tv0, float tu1, float tv1, int argb, int light) {
		Direction f = s.facing(), r = s.right();
		double ox = s.anchor().getX() + 0.5 + f.getStepX() * (0.5 + lift) - r.getStepX() * 0.5;
		double oy = s.anchor().getY();
		double oz = s.anchor().getZ() + 0.5 + f.getStepZ() * (0.5 + lift) - r.getStepZ() * 0.5;
		vert(vc, pose, cam, ox + r.getStepX() * u0, oy + v0, oz + r.getStepZ() * u0, tu0, tv0, argb, light);
		vert(vc, pose, cam, ox + r.getStepX() * u1, oy + v0, oz + r.getStepZ() * u1, tu1, tv0, argb, light);
		vert(vc, pose, cam, ox + r.getStepX() * u1, oy + v1, oz + r.getStepZ() * u1, tu1, tv1, argb, light);
		vert(vc, pose, cam, ox + r.getStepX() * u0, oy + v1, oz + r.getStepZ() * u0, tu0, tv1, argb, light);
	}

	private static void vert(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, double x, double y, double z, float u, float v, int argb, int light) {
		vc.addVertex(pose, (float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z)).setColor(argb).setUv(u, v).setLight(light);
	}
}
