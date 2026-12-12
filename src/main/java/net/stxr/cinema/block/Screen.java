package net.stxr.cinema.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** One screen: a rectangle of TV Blocks facing the same way. {@code anchor} is its bottom-left block, seen from the front. */
public record Screen(BlockPos anchor, Direction facing, int w, int h) {
	/** The screen's "right", as someone standing in front of it sees it. */
	public Direction right() {
		return facing.getCounterClockWise();
	}

	public BlockPos at(int u, int v) {
		return anchor.relative(right(), u).above(v);
	}

	public boolean contains(BlockPos p) {
		Direction r = right();
		int du = (p.getX() - anchor.getX()) * r.getStepX() + (p.getZ() - anchor.getZ()) * r.getStepZ();
		int dv = p.getY() - anchor.getY();
		BlockPos back = at(du, dv);
		return back.equals(p) && du >= 0 && du < w && dv >= 0 && dv < h;
	}

	/** The middle of the screen's front face. */
	public Vec3 centre() {
		Direction r = right();
		return Vec3.atCenterOf(anchor)
				.add(r.getStepX() * (w - 1) / 2.0, (h - 1) / 2.0, r.getStepZ() * (w - 1) / 2.0)
				.add(facing.getStepX() * 0.5, 0, facing.getStepZ() * 0.5);
	}

	/** Left and right edges of the front face (where the sound comes from). */
	public Vec3 edge(boolean rightSide) {
		Direction r = right();
		double off = (rightSide ? 1 : -1) * w / 2.0;
		return centre().add(r.getStepX() * off, 0, r.getStepZ() * off);
	}
}
