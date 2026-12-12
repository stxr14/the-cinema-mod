package net.stxr.cinema.util;

/** One YouTube video, as listed in a feed or search. {@code duration} is in seconds, 0 when unknown (live, premieres). */
public record Video(String id, String title, String channel, double duration) {
	public String thumbnail() {
		return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
	}

	public String url() {
		return "https://www.youtube.com/watch?v=" + id;
	}
}
