package net.stxr.cinema.block;

import java.util.Comparator;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.stxr.cinema.util.Video;

/** Changes to screens. Server thread only: the anchor block entity is the one place a screen's state lives. */
public final class Control {
	/** How far a player can be looking at a screen for /tv to pick it. */
	public static final double LOOK_RANGE = 64;
	/** Otherwise the nearest screen this close is picked. */
	public static final double NEAR_RANGE = 32;

	private Control() {}

	/** The screen a player means: the one they look at, else the nearest one with a video, else the nearest one. */
	public static Optional<Screen> target(ServerPlayer player) {
		ServerLevel level = player.level();
		HitResult hit = player.pick(LOOK_RANGE, 0, false);
		if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) {
			Optional<Screen> s = Screens.at(level, b.getBlockPos());
			if (s.isPresent()) return s;
		}
		Vec3 eye = player.getEyePosition();
		return TvBlockEntity.LOADED.stream()
				.filter(be -> be.getLevel() == level && !be.isRemoved())
				.filter(be -> Vec3.atCenterOf(be.getBlockPos()).distanceTo(eye) <= NEAR_RANGE)
				.sorted(Comparator.<TvBlockEntity>comparingInt(be -> be.state.hasVideo() ? 0 : 1)
						.thenComparingDouble(be -> Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(eye)))
				.map(be -> Screens.at(level, be.getBlockPos()))
				.flatMap(Optional::stream)
				.findFirst();
	}

	/** Applies a change a player asked for to a screen, saves it and sends it to the client. */
	public static boolean change(ServerLevel level, Screen screen, Consumer<ScreenState> change) {
		return Screens.anchorEntity(level, screen).map(be -> {
			change.accept(be.state);
			be.state.revision++;
			be.state.changed = System.currentTimeMillis();
			be.changed(true);
			return true;
		}).orElse(false);
	}

	public static boolean change(ServerLevel level, BlockPos anchor, Consumer<ScreenState> change) {
		return Screens.at(level, anchor).filter(s -> s.anchor().equals(anchor)).map(s -> change(level, s, change)).orElse(false);
	}

	/** Remembers how far a playing video has got (saved with the world). Not a change: nothing restarts. */
	public static void savePosition(ServerLevel level, BlockPos anchor, double seconds) {
		if (level.getBlockEntity(anchor) instanceof TvBlockEntity be && be.state.hasVideo()) {
			be.state.position = seconds;
			be.setChanged();
		}
	}

	/** Fills in what the player learned about the video once it loaded (title, channel, length). Not a change. */
	public static void describe(ServerLevel level, BlockPos anchor, Video v) {
		if (level.getBlockEntity(anchor) instanceof TvBlockEntity be && be.state.videoId.equals(v.id())) {
			be.state.title = v.title();
			be.state.channel = v.channel();
			be.state.duration = v.duration();
			be.changed(true);
		}
	}

	/** The video ended: plays the next one in the queue (with autoplay on), or stops. */
	public static void next(ServerLevel level, BlockPos anchor, boolean asked) {
		change(level, anchor, s -> {
			if ((s.autoplay || asked) && !s.queue.isEmpty()) s.play(s.queue.remove(0), 0);
			else s.clearVideo();
		});
	}
}
