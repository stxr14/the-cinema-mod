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
	private static final float LIFT_BEZEL = 0.0015f, LIFT_GLASS = 0.002f, LIFT_WHEEL = 0.004f;
	private static final int WHEEL_PARTS = 72;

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
				float[] wheel = pb.wheel();
				if (wheel != null) {
					float iw = s.w() - 2 * BEZEL, ih = s.h() - 2 * BEZEL;
					float cu = BEZEL + wheel[0] * iw, cv = BEZEL + (1 - wheel[1]) * ih, r = wheel[2] * ih;
					long now = System.nanoTime();
					col.submitCustomGeometry(pose, RenderTypes.text(WHITE), (p, vc) -> wheel(vc, p, cam, s, cu, cv, r, now));
				}
			} else {
				col.submitCustomGeometry(pose, RenderTypes.text(WHITE), (p, vc) -> quad(vc, p, cam, s, BEZEL, BEZEL, s.w() - BEZEL, s.h() - BEZEL, LIFT_GLASS,
						0, 0, 1, 1, 0xFF07080A, light));
			}
		}
	}

	/**
	 * The loading wheel: a ring round the card's disc with a bright arc running clockwise, its tail fading into the disc.
	 * Drawn fresh every frame, so it turns as smoothly as the game runs. Every piece is opaque (blended with the disc's
	 * colour here), so it can't come out in the wrong order against the card.
	 */
	private static void wheel(VertexConsumer vc, PoseStack.Pose p, Vec3 cam, Screen s, float cu, float cv, float r, long nanos) {
		double t = nanos / 1e9;
		double step = Math.PI * 2 / WHEEL_PARTS;
		double head = -t * 5.2; // clockwise, a little under one turn a second
		double sweep = Math.PI * (0.62 + 0.38 * Math.sin(t * 2.4)); // the arc grows and shrinks as it turns
		float r1 = r, r0 = r * 0.8f;
		int disc = Card.DISC.getRGB();
		int track = mix(disc, 0xFFFFFFFF, 0.07f);
		for (int i = 0; i < WHEEL_PARTS; i++) {
			double a0 = head + i * step, a1 = a0 + step;
			double k = i * step / sweep; // 0 at the head, 1 at the tail's end
			int c = track;
			if (k <= 1) {
				int hue = mix(0xFFF5B841, 0xFFE85D3F, (float) k); // gold at the head, ember down the tail
				c = mix(track, hue, (float) Math.pow(1 - k, 0.7));
			}
			float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
			corner(vc, p, cam, s, cu + c0 * r0, cv + s0 * r0, c);
			corner(vc, p, cam, s, cu + c0 * r1, cv + s0 * r1, c);
			corner(vc, p, cam, s, cu + c1 * r1, cv + s1 * r1, c);
			corner(vc, p, cam, s, cu + c1 * r0, cv + s1 * r0, c);
		}
	}

	private static void corner(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, Screen s, float u, float v, int argb) {
		Direction f = s.facing(), r = s.right();
		double ox = s.anchor().getX() + 0.5 + f.getStepX() * (0.5 + LIFT_WHEEL) - r.getStepX() * 0.5;
		double oz = s.anchor().getZ() + 0.5 + f.getStepZ() * (0.5 + LIFT_WHEEL) - r.getStepZ() * 0.5;
		vert(vc, pose, cam, ox + r.getStepX() * u, s.anchor().getY() + v, oz + r.getStepZ() * u, 0.5f, 0.5f, argb, LightCoordsUtil.FULL_BRIGHT);
	}

	private static int mix(int a, int b, float k) {
		int r = (int) ((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * k);
		int g = (int) ((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * k);
		int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * k);
		return 0xFF000000 | r << 16 | g << 8 | bl;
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
