package net.stxr.cinema.block;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.stxr.cinema.util.Video;

/**
 * What one screen plays, saved with the world on the screen's anchor block. {@code revision} goes up on every change a
 * player asks for (play, pause, seek...), so the player on this PC knows when to act and when a save is just a save.
 */
public final class ScreenState {
	public String videoId = "";
	public String title = "";
	public String channel = "";
	public double duration;
	/** Seconds into the video: where it was at the last change (or the last save while playing). */
	public double position;
	public boolean paused;
	public int volume = 80;
	public boolean autoplay = true;
	public final List<Video> queue = new ArrayList<>();
	public int revision;
	public long changed;

	public boolean hasVideo() {
		return !videoId.isEmpty();
	}

	public void play(Video v, double from) {
		videoId = v.id();
		title = v.title();
		channel = v.channel();
		duration = v.duration();
		position = Math.max(0, from);
		paused = false;
	}

	public void clearVideo() {
		videoId = "";
		title = "";
		channel = "";
		duration = 0;
		position = 0;
		paused = false;
	}

	public void copyFrom(ScreenState o) {
		videoId = o.videoId;
		title = o.title;
		channel = o.channel;
		duration = o.duration;
		position = o.position;
		paused = o.paused;
		volume = o.volume;
		autoplay = o.autoplay;
		queue.clear();
		queue.addAll(o.queue);
		revision = o.revision + 1;
		changed = o.changed;
	}

	public boolean isEmpty() {
		return !hasVideo() && queue.isEmpty();
	}

	void save(ValueOutput out) {
		out.putString("video", videoId);
		out.putString("title", title);
		out.putString("channel", channel);
		out.putDouble("duration", duration);
		out.putDouble("position", position);
		out.putBoolean("paused", paused);
		out.putInt("volume", volume);
		out.putBoolean("autoplay", autoplay);
		out.putInt("revision", revision);
		out.putLong("changed", changed);
		ValueOutput.TypedOutputList<String> q = out.list("queue", Codec.STRING);
		for (Video v : queue) q.add(v.id() + "\t" + v.title().replace('\t', ' ') + "\t" + v.channel().replace('\t', ' ') + "\t" + v.duration());
	}

	void load(ValueInput in) {
		videoId = in.getStringOr("video", "");
		title = in.getStringOr("title", "");
		channel = in.getStringOr("channel", "");
		duration = in.getDoubleOr("duration", 0);
		position = in.getDoubleOr("position", 0);
		paused = in.getBooleanOr("paused", false);
		volume = in.getIntOr("volume", 80);
		autoplay = in.getBooleanOr("autoplay", true);
		revision = in.getIntOr("revision", 0);
		changed = in.getLongOr("changed", 0);
		queue.clear();
		for (String s : in.listOrEmpty("queue", Codec.STRING)) {
			String[] f = s.split("\t", 4);
			if (f.length < 4) continue;
			try {
				queue.add(new Video(f[0], f[1], f[2], Double.parseDouble(f[3])));
			} catch (NumberFormatException ignored) {
				// a broken entry: skip it
			}
		}
	}
}
