package net.stxr.cinema.client.play;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.stxr.cinema.block.Screen;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.block.TvBlockEntity;
import net.stxr.cinema.client.ClientControl;

/** Keeps one {@link Playback} for each nearby screen that has a video, and tells the renderer where screens are. */
public final class Playbacks {
	/** Screens further than this stop (and remember where they were). */
	static final double PLAY_RANGE = 96;
	/** At most this many screens play at once; the closest win. */
	static final int MAX_PLAYING = 4;

	private static final Map<BlockPos, Playback> active = new HashMap<>();
	/** Where each playing screen is, readable from the server thread (to save it as the world closes). */
	public record Spot(ResourceKey<Level> dimension, BlockPos anchor) {}

	public static final Map<Spot, Double> LIVE = new ConcurrentHashMap<>();
	private static volatile List<Screen> screens = List.of();
	private static int ticks;

	private Playbacks() {}

	/** Every screen near the player (for drawing frames and glass), refreshed twice a second. */
	public static List<Screen> screens() {
		return screens;
	}

	public static Playback get(BlockPos anchor) {
		return active.get(anchor);
	}

	/** Where the screen's video is right now, or -1 when it isn't playing here. */
	public static double livePosition(BlockPos anchor) {
		Playback p = active.get(anchor);
		return p == null ? -1 : p.clock();
	}

	public static void tick(Minecraft mc) {
		if (mc.level == null || mc.player == null || !mc.hasSingleplayerServer()) {
			closeAll();
			screens = List.of();
			return;
		}
		Vec3 eye = mc.player.getEyePosition();
		if (ticks++ % 10 == 0) screens = scan(mc, eye);
		List<Screen> wanted = new ArrayList<>();
		for (Screen s : screens) {
			if (s.centre().distanceTo(eye) > PLAY_RANGE) continue;
			if (mc.level.getBlockEntity(s.anchor()) instanceof TvBlockEntity be && be.state.hasVideo()) wanted.add(s);
		}
		wanted.sort(Comparator.comparingDouble(s -> s.centre().distanceToSqr(eye)));
		if (wanted.size() > MAX_PLAYING) wanted = wanted.subList(0, MAX_PLAYING);
		Set<BlockPos> keep = new HashSet<>();
		for (Screen s : wanted) keep.add(s.anchor());
		for (BlockPos a : List.copyOf(active.keySet())) {
			if (keep.contains(a)) continue;
			Playback p = active.remove(a);
			double at = p.close();
			if (p.playing() || at > 0) ClientControl.savePosition(a, at);
		}
		LIVE.clear();
		boolean paused = mc.isPaused();
		boolean save = ticks % 100 == 0;
		for (Screen s : wanted) {
			if (!(mc.level.getBlockEntity(s.anchor()) instanceof TvBlockEntity be)) continue;
			Playback p = active.computeIfAbsent(s.anchor(), a -> new Playback(a, s));
			p.sync(be.state, s);
			if (p.tick(mc, paused)) ClientControl.next(s.anchor(), false);
			else if (save && p.playing()) {
				double at = p.clock();
				p.markSaved(at);
				ClientControl.savePosition(s.anchor(), at);
			}
			if (p.playing()) LIVE.put(new Spot(mc.level.dimension(), s.anchor()), p.clock());
		}
	}

	private static List<Screen> scan(Minecraft mc, Vec3 eye) {
		List<Screen> found = new ArrayList<>();
		for (TvBlockEntity be : TvBlockEntity.LOADED) {
			if (be.getLevel() != mc.level || be.isRemoved()) continue;
			BlockPos pos = be.getBlockPos();
			if (Vec3.atCenterOf(pos).distanceTo(eye) > PLAY_RANGE + 32) continue;
			boolean known = false;
			for (Screen s : found) if (s.contains(pos)) { known = true; break; }
			if (known) continue;
			Optional<Screen> s = Screens.at(mc.level, pos);
			s.ifPresent(found::add);
		}
		return List.copyOf(found);
	}

	/** After the quality or frame rate changed: every screen starts again where it is, with the new settings. */
	public static void reloadAll() {
		for (Playback p : active.values()) p.reload();
	}

	public static void closeAll() {
		for (Map.Entry<BlockPos, Playback> e : active.entrySet()) {
			double at = e.getValue().close();
			if (at > 0) ClientControl.savePosition(e.getKey(), at);
		}
		active.clear();
		LIVE.clear();
	}
}
