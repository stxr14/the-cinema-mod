package net.stxr.cinema.block;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.stxr.cinema.CinemaMod;
import net.stxr.cinema.util.ScreenShape;

/** Finds screens in the world and keeps each screen's state on its anchor as walls are built and broken. */
public final class Screens {
	/** The most TV Blocks one wall is looked at as (a 32 x 32 wall). */
	public static final int MAX_CELLS = 1024;

	private Screens() {}

	public static boolean isTv(BlockState s) {
		return s.is(CinemaMod.TV_BLOCK);
	}

	/** The screen the TV Block at {@code pos} belongs to, if there is a TV Block there. */
	public static Optional<Screen> at(BlockGetter level, BlockPos pos) {
		BlockState s = level.getBlockState(pos);
		if (!isTv(s)) return Optional.empty();
		Direction facing = s.getValue(HorizontalDirectionalBlock.FACING);
		Direction right = facing.getCounterClockWise();
		ScreenShape.Rect r = ScreenShape.find(0, 0, (u, v) -> {
			BlockState o = level.getBlockState(pos.relative(right, u).above(v));
			return isTv(o) && o.getValue(HorizontalDirectionalBlock.FACING) == facing;
		}, MAX_CELLS);
		return Optional.of(new Screen(pos.relative(right, r.u0()).above(r.v0()), facing, r.w(), r.h()));
	}

	public static Optional<TvBlockEntity> anchorEntity(Level level, Screen s) {
		return level.getBlockEntity(s.anchor()) instanceof TvBlockEntity be ? Optional.of(be) : Optional.empty();
	}

	/** Before a TV Block goes: if it held a screen's state, hand it to a neighbour that stays in the same wall. */
	public static void handOff(Level level, BlockPos pos) {
		if (!(level.getBlockEntity(pos) instanceof TvBlockEntity be) || be.state.isEmpty()) return;
		BlockState s = level.getBlockState(pos);
		for (Direction d : Direction.values()) {
			BlockPos n = pos.relative(d);
			BlockState ns = level.getBlockState(n);
			if (isTv(ns) && ns.getValue(HorizontalDirectionalBlock.FACING) == s.getValue(HorizontalDirectionalBlock.FACING)
					&& level.getBlockEntity(n) instanceof TvBlockEntity nb && nb.state.isEmpty()) {
				nb.state.copyFrom(be.state);
				nb.changed(true);
				be.state.clearVideo();
				be.state.queue.clear();
				return;
			}
		}
	}

	/** After TV Blocks near {@code pos} changed: each screen's state moves to its (maybe new) anchor. */
	public static void settle(Level level, BlockPos pos) {
		Set<BlockPos> done = new HashSet<>();
		for (BlockPos n : new BlockPos[] { pos, pos.above(), pos.below(), pos.north(), pos.south(), pos.east(), pos.west() }) {
			Optional<Screen> found = at(level, n);
			if (found.isEmpty() || !done.add(found.get().anchor())) continue;
			Screen s = found.get();
			TvBlockEntity anchor = anchorEntity(level, s).orElse(null);
			if (anchor == null) continue;
			TvBlockEntity best = anchor.state.isEmpty() ? null : anchor;
			for (int u = 0; u < s.w(); u++) for (int v = 0; v < s.h(); v++) {
				BlockPos p = s.at(u, v);
				if (p.equals(s.anchor()) || !(level.getBlockEntity(p) instanceof TvBlockEntity be) || be.state.isEmpty()) continue;
				if (best == null || be.state.changed > best.state.changed) best = be;
			}
			for (int u = 0; u < s.w(); u++) for (int v = 0; v < s.h(); v++) {
				if (!(level.getBlockEntity(s.at(u, v)) instanceof TvBlockEntity be) || be == anchor || be.state.isEmpty()) continue;
				if (be == best) anchor.state.copyFrom(be.state);
				be.state.clearVideo();
				be.state.queue.clear();
				be.changed(true);
			}
			if (best != null && best != anchor) anchor.changed(true);
		}
	}
}
