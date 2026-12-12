package net.stxr.cinema.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Splits a group of touching TV Blocks into screens. Works on a flat grid: u goes right (as seen from the front), v goes
 * up. The group is cut into rectangles greedily from the bottom-left: each free cell grows right as far as it can, then
 * up while whole rows fit. The order only depends on the cells, so every block of the group gets the same answer.
 */
public final class ScreenShape {
	private ScreenShape() {}

	/** A screen: bottom-left cell (the anchor) and its size in blocks. */
	public record Rect(int u0, int v0, int w, int h) {
		public boolean contains(int u, int v) {
			return u >= u0 && u < u0 + w && v >= v0 && v < v0 + h;
		}
	}

	@FunctionalInterface
	public interface Cells {
		boolean has(int u, int v);
	}

	/** The screen containing cell (u, v). Looks at no more than {@code limit} touching cells. */
	public static Rect find(int u, int v, Cells cells, int limit) {
		Set<Long> group = flood(u, v, cells, limit);
		List<long[]> order = new ArrayList<>();
		for (long key : group) order.add(new long[] { (int) (key >> 32), (int) key });
		order.sort((a, b) -> a[1] != b[1] ? Long.compare(a[1], b[1]) : Long.compare(a[0], b[0]));
		Map<Long, Rect> owner = new HashMap<>();
		for (long[] c : order) {
			int cu = (int) c[0], cv = (int) c[1];
			if (owner.containsKey(key(cu, cv))) continue;
			int w = 1;
			while (free(group, owner, cu + w, cv)) w++;
			int h = 1;
			while (rowFree(group, owner, cu, cv + h, w)) h++;
			Rect r = new Rect(cu, cv, w, h);
			for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) owner.put(key(cu + x, cv + y), r);
			if (r.contains(u, v)) return r;
		}
		return new Rect(u, v, 1, 1);
	}

	private static Set<Long> flood(int u, int v, Cells cells, int limit) {
		Set<Long> seen = new HashSet<>();
		ArrayDeque<long[]> todo = new ArrayDeque<>();
		seen.add(key(u, v));
		todo.add(new long[] { u, v });
		while (!todo.isEmpty() && seen.size() < limit) {
			long[] c = todo.poll();
			int[][] next = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
			for (int[] d : next) {
				int nu = (int) c[0] + d[0], nv = (int) c[1] + d[1];
				if (seen.size() >= limit || seen.contains(key(nu, nv)) || !cells.has(nu, nv)) continue;
				seen.add(key(nu, nv));
				todo.add(new long[] { nu, nv });
			}
		}
		return seen;
	}

	private static boolean free(Set<Long> group, Map<Long, Rect> owner, int u, int v) {
		long k = key(u, v);
		return group.contains(k) && !owner.containsKey(k);
	}

	private static boolean rowFree(Set<Long> group, Map<Long, Rect> owner, int u, int v, int w) {
		for (int x = 0; x < w; x++) if (!free(group, owner, u + x, v)) return false;
		return true;
	}

	private static long key(int u, int v) {
		return (long) u << 32 | (v & 0xFFFFFFFFL);
	}
}
