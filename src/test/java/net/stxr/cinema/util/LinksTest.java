package net.stxr.cinema.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LinksTest {
	@Test
	void bareId() {
		assertEquals(new Links.Target("dQw4w9WgXcQ", 0), Links.parse("dQw4w9WgXcQ").orElseThrow());
	}

	@Test
	void watchLinkWithTime() {
		assertEquals(new Links.Target("dQw4w9WgXcQ", 90), Links.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m30s").orElseThrow());
	}

	@Test
	void shortLinksShortsLiveEmbedAndMusic() {
		assertEquals("dQw4w9WgXcQ", Links.parse("https://youtu.be/dQw4w9WgXcQ?t=42").orElseThrow().id());
		assertEquals(42, Links.parse("https://youtu.be/dQw4w9WgXcQ?t=42").orElseThrow().start());
		assertEquals("abcdefghijk", Links.parse("youtube.com/shorts/abcdefghijk").orElseThrow().id());
		assertEquals("abcdefghijk", Links.parse("https://www.youtube.com/live/abcdefghijk?si=x").orElseThrow().id());
		assertEquals("abcdefghijk", Links.parse("https://www.youtube-nocookie.com/embed/abcdefghijk").orElseThrow().id());
		assertEquals("abcdefghijk", Links.parse("https://music.youtube.com/watch?v=abcdefghijk&list=RD").orElseThrow().id());
		assertEquals("abcdefghijk", Links.parse("https://m.youtube.com/watch?feature=share&v=abcdefghijk").orElseThrow().id());
	}

	@Test
	void searchWordsAreNotLinks() {
		assertTrue(Links.parse("lofi hip hop").isEmpty());
		assertTrue(Links.parse("https://example.com/watch?v=abcdefghijk").isEmpty());
		assertTrue(Links.parse("minecraft").isEmpty());
	}
}
