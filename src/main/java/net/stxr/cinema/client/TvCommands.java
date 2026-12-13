package net.stxr.cinema.client;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestLiteralString;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.stxr.cinema.block.Control;
import net.stxr.cinema.block.Screen;
import net.stxr.cinema.block.ScreenState;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.block.TvBlockEntity;
import net.stxr.cinema.client.play.Playbacks;
import net.stxr.cinema.client.ui.RemoteScreen;
import net.stxr.cinema.client.yt.Login;
import net.stxr.cinema.client.yt.Tools;
import net.stxr.cinema.client.yt.YouTube;
import net.stxr.cinema.util.Links;
import net.stxr.cinema.util.Time;
import net.stxr.cinema.util.Video;

/** Every /tv command. They live in the singleplayer world, so on multiplayer servers /tv is the server's own. */
public final class TvCommands {
	private TvCommands() {}

	public static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(Commands.literal("tv")
				.executes(c -> help())
				.then(Commands.literal("help").executes(c -> help()))
				.then(Commands.literal("signin").executes(c -> signIn(null))
						.then(Commands.argument("browser", StringArgument.word())
								.suggests(SuggestLiteralString.suggestLiteral(Login.browsers().toArray(String[]::new)))
								.executes(c -> signIn(StringArgument.getString(c, "browser")))))
				.then(Commands.literal("signout").executes(c -> { Login.signOut(); return 1; }))
				.then(Commands.literal("account").executes(c -> account()))
				.then(Commands.literal("play").then(Commands.argument("video", StringArgument.greedyString()).executes(c -> play(c, StringArgument.getString(c, "video"), false))))
				.then(Commands.literal("search").then(Commands.argument("words", StringArgument.greedyString()).executes(c -> search(c, StringArgument.getString(c, "words")))))
				.then(Commands.literal("pause").executes(c -> pause(c, true)))
				.then(Commands.literal("resume").executes(c -> pause(c, false)))
				.then(Commands.literal("stop").executes(c -> withScreen(c, (level, s) -> {
					Control.change(level, s, st -> st.clearVideo());
					Chat.say("Stopped.");
				})))
				.then(Commands.literal("skip").executes(c -> withScreen(c, (level, s) -> {
					Control.next(level, s.anchor(), true);
					Chat.say("Skipped.");
				})))
				.then(Commands.literal("seek").then(Commands.argument("time", StringArgument.greedyString())
						.suggests(SuggestLiteralString.suggestLiteral("+10", "-10", "+60", "0:00", "1:30"))
						.executes(c -> seek(c, StringArgument.getString(c, "time")))))
				.then(Commands.literal("volume").then(Commands.argument("percent", IntegerArgument.integer(0, 100)).executes(c -> {
					int v = IntegerArgument.getInteger(c, "percent");
					return withScreen(c, (level, s) -> {
						Control.change(level, s, st -> st.volume = v);
						Chat.say("Volume " + v + "%.");
					});
				})))
				.then(Commands.literal("queue")
						.executes(c -> queueList(c))
						.then(Commands.literal("list").executes(c -> queueList(c)))
						.then(Commands.literal("clear").executes(c -> withScreen(c, (level, s) -> {
							Control.change(level, s, st -> st.queue.clear());
							Chat.say("Queue cleared.");
						})))
						.then(Commands.argument("video", StringArgument.greedyString()).executes(c -> play(c, StringArgument.getString(c, "video"), true))))
				.then(Commands.literal("autoplay").then(Commands.argument("on", BooleanArgument.bool()).executes(c -> {
					boolean on = BooleanArgument.getBool(c, "on");
					return withScreen(c, (level, s) -> {
						Control.change(level, s, st -> st.autoplay = on);
						Chat.say("Autoplay " + (on ? "on: the queue plays by itself." : "off."));
					});
				})))
				.then(Commands.literal("remote").executes(c -> withScreen(c, (level, s) -> openRemote(s, null))))
				.then(Commands.literal("quality").executes(c -> quality(null))
						.then(Commands.argument("lines", StringArgument.word())
								.suggests(SuggestLiteralString.suggestLiteral("auto", "480", "720", "1080", "1440", "2160"))
								.executes(c -> quality(StringArgument.getString(c, "lines")))))
				.then(Commands.literal("fps").executes(c -> fps(null))
						.then(Commands.argument("rate", StringArgument.word())
								.suggests(SuggestLiteralString.suggestLiteral("auto", "24", "30", "60"))
								.executes(c -> fps(StringArgument.getString(c, "rate")))))
				.then(Commands.literal("info").executes(c -> info(c)))
				.then(Commands.literal("tools").executes(c -> tools(false)).then(Commands.literal("install").executes(c -> tools(true)))));
	}

	private interface ScreenAction {
		void run(ServerLevel level, Screen screen);
	}

	private static int withScreen(CommandContext<CommandSourceStack> c, ScreenAction action) {
		ServerPlayer player = c.getSource().getPlayer();
		if (player == null) {
			Chat.error("Only a player can use /tv.");
			return 0;
		}
		Optional<Screen> s = Control.target(player);
		if (s.isEmpty()) {
			Chat.error("Look at a TV Block (or stand near one) first.");
			return 0;
		}
		action.run(player.level(), s.get());
		return 1;
	}

	private static boolean needSignIn() {
		if (Login.signedIn()) return false;
		Chat.say(Chat.text("Sign in to YouTube first. ").append(Chat.button("Sign in", "/tv signin", "Use the YouTube sign-in from your browser (stays on this PC)")));
		return true;
	}

	private static int help() {
		MutableComponent m = Chat.text("Commands (they act on the TV you look at):");
		String[][] lines = {
				{ "/tv remote", "open the remote (or right-click a TV)" },
				{ "/tv play <link or words>", "play a video" },
				{ "/tv search <words>", "search YouTube" },
				{ "/tv pause, resume, stop, skip", "control playback" },
				{ "/tv seek <1:23, +10, -10>", "jump around" },
				{ "/tv volume <0-100>", "screen volume" },
				{ "/tv queue <link or words>", "add to the queue (list, clear)" },
				{ "/tv autoplay <true|false>", "play the queue by itself" },
				{ "/tv quality <auto|480|720|1080|1440|2160>", "picture sharpness" },
				{ "/tv fps <auto|24|30|60>", "most frames a second" },
				{ "/tv signin, signout, account", "your YouTube sign-in" },
				{ "/tv info, tools", "what's playing, video tools" } };
		for (String[] l : lines) {
			String word = l[0].split(" ")[1].replace(",", "");
			m.append("\n ").append(Chat.suggest(l[0], "/tv " + word + " ", l[1])).append(Chat.gray("  " + l[1]));
		}
		Chat.say(m);
		return 1;
	}

	private static int signIn(String browser) {
		Login.signIn(browser);
		return 1;
	}

	private static int account() {
		String state = !Login.signedIn() ? "Not signed in." : "Signed in" + (Login.account().isEmpty() ? "" : " as " + Login.account()) + " through " + Login.how() + ".";
		Tools.look();
		Chat.say(Chat.text(state).append(Chat.gray("  Tools: ffmpeg " + (Tools.ffmpeg != null ? "ok" : "missing") + ", yt-dlp " + (Tools.ytDlp != null ? "ok" : "missing")
				+ ", deno " + (Tools.deno != null ? "ok" : "missing") + ".")));
		return 1;
	}

	private static int play(CommandContext<CommandSourceStack> c, String what, boolean queue) {
		if (needSignIn()) return 0;
		return withScreen(c, (level, s) -> {
			Optional<Links.Target> link = Links.parse(what);
			if (link.isPresent()) {
				Video v = new Video(link.get().id(), "", "", 0);
				apply(level, s, v, link.get().start(), queue);
				return;
			}
			Chat.say(Chat.text("Searching YouTube for ").append(Chat.gray("\"" + what + "\"")).append(Chat.text("...")));
			var server = level.getServer();
			YouTube.feed(YouTube.Feed.SEARCH, what, 1).whenComplete((list, t) -> {
				if (t != null) {
					Chat.error(YouTube.message(t));
					return;
				}
				if (list.isEmpty()) {
					Chat.error("Nothing found for \"" + what + "\".");
					return;
				}
				server.execute(() -> apply(level, s, list.get(0), 0, queue));
			});
		});
	}

	private static void apply(ServerLevel level, Screen s, Video v, double from, boolean queue) {
		boolean[] queued = { false };
		Control.change(level, s, st -> {
			if (queue && st.hasVideo()) {
				st.queue.add(v);
				queued[0] = true;
			} else {
				st.play(v, from);
			}
		});
		String name = v.title().isEmpty() ? "the video" : "\"" + v.title() + "\"";
		Chat.say(queued[0] ? "Added " + name + " to the queue." : "Playing " + name + ".");
	}

	private static int search(CommandContext<CommandSourceStack> c, String words) {
		if (needSignIn()) return 0;
		return withScreen(c, (level, s) -> openRemote(s, words));
	}

	private static void openRemote(Screen s, String query) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> RemoteScreen.open(s.anchor(), query));
	}

	private static int pause(CommandContext<CommandSourceStack> c, boolean pause) {
		return withScreen(c, (level, s) -> {
			double live = Playbacks.livePosition(s.anchor());
			boolean ok = Control.change(level, s, st -> {
				if (!st.hasVideo()) return;
				if (live >= 0) st.position = live;
				st.paused = pause;
			});
			Chat.say(ok ? (pause ? "Paused." : "Playing.") : "Nothing is playing on that TV.");
		});
	}

	private static int seek(CommandContext<CommandSourceStack> c, String text) {
		Time.Seek seek;
		try {
			seek = Time.seek(text);
		} catch (IllegalArgumentException e) {
			Chat.error("That's not a time. Try 1:23, 90, +10 or -10.");
			return 0;
		}
		Time.Seek fseek = seek;
		return withScreen(c, (level, s) -> {
			double live = Playbacks.livePosition(s.anchor());
			double[] to = { 0 };
			Control.change(level, s, st -> {
				if (!st.hasVideo()) return;
				double base = live >= 0 ? live : st.position;
				double t = fseek.relative() ? base + fseek.seconds() : fseek.seconds();
				if (st.duration > 0) t = Math.min(t, Math.max(0, st.duration - 1));
				st.position = Math.max(0, t);
				to[0] = st.position;
			});
			Chat.say("Jumped to " + Time.format(to[0]) + ".");
		});
	}

	private static int queueList(CommandContext<CommandSourceStack> c) {
		return withScreen(c, (level, s) -> Screens.anchorEntity(level, s).ifPresent(be -> {
			ScreenState st = be.state;
			if (st.queue.isEmpty()) {
				Chat.say("The queue is empty. Add videos with /tv queue <link or words>.");
				return;
			}
			MutableComponent m = Chat.text("Up next" + (st.autoplay ? "" : " (autoplay is off)") + ":");
			int i = 1;
			for (Video v : st.queue) m.append("\n " + i++ + ". ").append(Chat.text(v.title())).append(Chat.gray(v.duration() > 0 ? "  " + Time.format(v.duration()) : ""));
			Chat.say(m);
		}));
	}

	private static int quality(String lines) {
		if (lines == null) {
			int q = Settings.quality();
			Chat.say("Quality: " + (q == 0 ? "auto (" + Settings.effectiveQuality() + "p on this monitor)" : Settings.qualityName(q)) + ". Change it with /tv quality <auto|480|720|1080|1440|2160>.");
			return 1;
		}
		String v = lines.equalsIgnoreCase("auto") ? "0" : lines.equalsIgnoreCase("4k") ? "2160" : lines.replace("p", "");
		if (!List.of("0", "480", "720", "1080", "1440", "2160").contains(v)) {
			Chat.error("Pick auto, 480, 720, 1080, 1440 or 2160.");
			return 0;
		}
		setQuality(Integer.parseInt(v));
		Chat.say("Quality set to " + Settings.qualityName(Settings.quality()) + ".");
		return 1;
	}

	private static int fps(String rate) {
		if (rate == null) {
			int f = Settings.fps();
			Chat.say("Frame rate: " + (f == 0 ? "auto (the video's own)" : "up to " + f) + ". Change it with /tv fps <auto|24|30|60>.");
			return 1;
		}
		String v = rate.equalsIgnoreCase("auto") ? "0" : rate;
		if (!List.of("0", "24", "30", "60").contains(v)) {
			Chat.error("Pick auto, 24, 30 or 60.");
			return 0;
		}
		setFps(Integer.parseInt(v));
		Chat.say("Frame rate set to " + (v.equals("0") ? "auto" : "up to " + v) + ".");
		return 1;
	}

	/** Changes the picture height and starts every playing screen again where it is, at the new quality. */
	public static void setQuality(int q) {
		if (q == Settings.quality()) return;
		Settings.set("quality", String.valueOf(q));
		YouTube.forget();
		Minecraft.getInstance().execute(Playbacks::reloadAll); // commands run on the server thread
	}

	public static void setFps(int f) {
		if (f == Settings.fps()) return;
		Settings.set("fps", String.valueOf(f));
		Minecraft.getInstance().execute(Playbacks::reloadAll); // commands run on the server thread
	}

	private static int info(CommandContext<CommandSourceStack> c) {
		return withScreen(c, (level, s) -> Screens.anchorEntity(level, s).ifPresent(be -> {
			ScreenState st = be.state;
			MutableComponent m = Chat.text("TV " + s.w() + "x" + s.h() + " blocks. ");
			if (!st.hasVideo()) m.append(Chat.gray("Nothing playing."));
			else {
				double live = Playbacks.livePosition(s.anchor());
				m.append(Chat.text((st.paused ? "Paused: " : "Playing: ") + (st.title.isEmpty() ? st.videoId : st.title)))
						.append(Chat.gray((st.channel.isEmpty() ? "" : " by " + st.channel) + "  " + Time.format(live >= 0 ? live : st.position)
								+ (st.duration > 0 ? " / " + Time.format(st.duration) : "")));
			}
			m.append(Chat.gray("\n Volume " + st.volume + "%, autoplay " + (st.autoplay ? "on" : "off") + ", " + st.queue.size() + " in the queue."));
			Chat.say(m);
		}));
	}

	private static int tools(boolean install) {
		Tools.look();
		if (Tools.ready()) {
			Chat.say("Video tools are ready: ffmpeg and yt-dlp" + (Tools.deno != null ? ", Deno" : "") + ".");
			return 1;
		}
		if (install) {
			Tools.allowAndInstall();
			return 1;
		}
		Chat.say(Chat.text("The Cinema Mod plays videos with three free programs: ffmpeg, yt-dlp and Deno (about 150 MB from GitHub, saved in .minecraft/cinema/tools). ")
				.append(Chat.button("Download them", "/tv tools install", "Download them now")));
		return 1;
	}

	/** Used by the remote: the anchor block entity on this PC's copy of the world. */
	public static Optional<TvBlockEntity> clientAnchor(net.minecraft.core.BlockPos anchor) {
		var level = Minecraft.getInstance().level;
		return level != null && level.getBlockEntity(anchor) instanceof TvBlockEntity be ? Optional.of(be) : Optional.empty();
	}

}
