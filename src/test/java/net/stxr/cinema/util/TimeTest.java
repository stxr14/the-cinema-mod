package net.stxr.cinema.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class TimeTest {
	@Test
	void parsesClockAndSecondsAndUnits() {
		assertEquals(83, Time.parse("1:23"));
		assertEquals(3723, Time.parse("1:02:03"));
		assertEquals(90, Time.parse("90"));
		assertEquals(90, Time.parse("1m30s"));
		assertEquals(3600, Time.parse("1h"));
	}

	@Test
	void relativeSeeks() {
		assertEquals(new Time.Seek(10, true), Time.seek("+10"));
		assertEquals(new Time.Seek(-75, true), Time.seek("-1:15"));
		assertEquals(new Time.Seek(30, false), Time.seek("0:30"));
	}

	@Test
	void rejectsJunk() {
		assertThrows(IllegalArgumentException.class, () -> Time.parse("soon"));
		assertThrows(IllegalArgumentException.class, () -> Time.parse("1:99"));
	}

	@Test
	void formats() {
		assertEquals("0:00", Time.format(0));
		assertEquals("1:05", Time.format(65.9));
		assertEquals("1:02:03", Time.format(3723));
		assertEquals("--:--", Time.format(-1));
	}
}
