package net.stxr.cinema.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class FeedParserTest {
	@Test
	void readsFlatPlaylistEntries() {
		String json = """
				{"_type":"playlist","title":"Liked videos","entries":[
				 {"_type":"url","id":"dQw4w9WgXcQ","title":"Never Gonna Give You Up","channel":"Rick Astley","duration":213.0},
				 {"_type":"url","id":"abcdefghijk","title":"No channel","uploader":"Someone","duration":null},
				 {"_type":"url","id":"UCxxxxxxxxxxxxxxxxxxxx","title":"A channel, not a video"},
				 {"_type":"url","id":"zzzzzzzzzzz","title":"[Private video]","duration":null}
				]}""";
		List<Video> v = FeedParser.parse(json);
		assertEquals(2, v.size());
		assertEquals(new Video("dQw4w9WgXcQ", "Never Gonna Give You Up", "Rick Astley", 213), v.get(0));
		assertEquals(new Video("abcdefghijk", "No channel", "Someone", 0), v.get(1));
	}

	@Test
	void emptyOrBrokenGivesNothing() {
		assertEquals(List.of(), FeedParser.parse("{}"));
		assertEquals(List.of(), FeedParser.parse("not json"));
	}
}
