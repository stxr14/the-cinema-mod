package net.stxr.cinema.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ScreenShapeTest {
	private static ScreenShape.Rect find(Set<String> cells, int u, int v) {
		return ScreenShape.find(u, v, (a, b) -> cells.contains(a + "," + b), 1024);
	}

	@Test
	void singleBlockIsOneByOne() {
		assertEquals(new ScreenShape.Rect(0, 0, 1, 1), find(Set.of("0,0"), 0, 0));
	}

	@Test
	void fullRectangleMergesFromAnyCell() {
		Set<String> wall = Set.of("0,0", "1,0", "2,0", "0,1", "1,1", "2,1");
		ScreenShape.Rect expected = new ScreenShape.Rect(0, 0, 3, 2);
		assertEquals(expected, find(wall, 0, 0));
		assertEquals(expected, find(wall, 2, 1));
		assertEquals(expected, find(wall, 1, 0));
	}

	@Test
	void lShapeSplitsTheSameWayFromEveryCell() {
		// X .
		// X X
		Set<String> l = Set.of("0,0", "1,0", "0,1");
		ScreenShape.Rect bottom = new ScreenShape.Rect(0, 0, 2, 1);
		assertEquals(bottom, find(l, 0, 0));
		assertEquals(bottom, find(l, 1, 0));
		assertEquals(new ScreenShape.Rect(0, 1, 1, 1), find(l, 0, 1));
	}

	@Test
	void separateGroupsDoNotMerge() {
		Set<String> two = Set.of("0,0", "2,0");
		assertEquals(new ScreenShape.Rect(0, 0, 1, 1), find(two, 0, 0));
		assertEquals(new ScreenShape.Rect(2, 0, 1, 1), find(two, 2, 0));
	}

	@Test
	void cellLimitStopsHugeWalls() {
		ScreenShape.Rect r = ScreenShape.find(0, 0, (a, b) -> a >= 0 && b >= 0 && a < 100 && b < 100, 64);
		assertEquals(0, r.u0());
		assertEquals(0, r.v0());
	}
}
