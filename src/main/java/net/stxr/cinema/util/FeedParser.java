package net.stxr.cinema.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;

/** Reads the JSON yt-dlp prints for a feed or search ({@code --flat-playlist -J}) into videos. */
public final class FeedParser {
	private FeedParser() {}

	public static List<Video> parse(String json) {
		List<Video> out = new ArrayList<>();
		try {
			JsonObject root = JsonParser.parseString(json).getAsJsonObject();
			if (!root.has("entries") || !root.get("entries").isJsonArray()) return out;
			for (JsonElement e : root.getAsJsonArray("entries")) {
				if (!e.isJsonObject()) continue;
				JsonObject o = e.getAsJsonObject();
				String id = str(o, "id");
				String title = str(o, "title");
				if (!Links.isId(id) || title == null || title.equals("[Private video]") || title.equals("[Deleted video]")) continue;
				String channel = str(o, "channel");
				if (channel == null) channel = str(o, "uploader");
				double duration = o.has("duration") && o.get("duration").isJsonPrimitive() ? o.get("duration").getAsDouble() : 0;
				out.add(new Video(id, title, channel == null ? "" : channel, duration));
			}
		} catch (RuntimeException ignored) {
			// not what yt-dlp prints: nothing to show
		}
		return out;
	}

	private static String str(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
	}
}
