package net.stxr.cinema.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.stxr.cinema.block.ScreenState;
import net.stxr.cinema.block.TvBlockEntity;
import net.stxr.cinema.client.ClientControl;
import net.stxr.cinema.client.play.Playback;
import net.stxr.cinema.client.play.Playbacks;
import net.stxr.cinema.client.yt.Login;
import net.stxr.cinema.client.yt.Tools;
import net.stxr.cinema.client.yt.YouTube;
import net.stxr.cinema.util.Time;
import net.stxr.cinema.util.Video;

/**
 * The TV remote: your YouTube feeds and search on the left and in a grid, and a player bar along the bottom. Every
 * action changes the screen's saved state in the world, so the TV (and /tv info) always agree with it. The game keeps
 * running while it's open, so the video keeps playing behind it.
 */
public final class RemoteScreen extends Screen {
	private static final int BACK = 0xF20D0D11, SIDE = 0xFF121217, LINE = 0xFF23232B, CARD = 0xFF19191F, CARD_HOVER = 0xFF24242C;
	private static final int TEXT = 0xFFF2F2F5, MUTED = 0xFF8D8D99, DIM = 0xFF55555F, GOLD = 0xFFF5B841, RED = 0xFFE5484D;
	private static final int SIDEBAR = 104, HEADER = 26, BAR = 42, GAP = 8;

	private enum Tab {
		HOME(YouTube.Feed.HOME, Icons.HOME), SEARCH(YouTube.Feed.SEARCH, Icons.SEARCH), SUBSCRIPTIONS(YouTube.Feed.SUBSCRIPTIONS, Icons.SUBS),
		LIKED(YouTube.Feed.LIKED, Icons.LIKED), WATCH_LATER(YouTube.Feed.WATCH_LATER, Icons.LATER), HISTORY(YouTube.Feed.HISTORY, Icons.HISTORY),
		QUEUE(null, Icons.QUEUE);

		final YouTube.Feed feed;
		final Icons icon;

		Tab(YouTube.Feed feed, Icons icon) {
			this.feed = feed;
			this.icon = icon;
		}

		String label() {
			return feed == null ? "Queue" : feed.label;
		}
	}

	private record Hit(int x0, int y0, int x1, int y1, Runnable action) {
		boolean in(double x, double y) {
			return x >= x0 && x < x1 && y >= y0 && y < y1;
		}
	}

	private static Tab lastTab = Tab.HOME;

	private final BlockPos anchor;
	private Tab tab;
	private String query = "";
	private List<Video> videos = List.of();
	private boolean loading;
	private String problem;
	private boolean problemSignIn;
	private int token;
	private EditBox search;
	private double scroll, scrollTarget, maxScroll;
	private long opened, tabChanged;
	private final List<Hit> hits = new ArrayList<>();
	private int px, py, pw, ph, cx, cy, cw, ch;
	private boolean dragSeek, dragVolume;
	private double dragValue;
	private int seekX0, seekX1, volX0, volX1;
	private String toast;
	private long toastAt;
	private int lastVolume = 80;

	private RemoteScreen(BlockPos anchor, String query) {
		super(Component.literal("The Cinema Mod"));
		this.anchor = anchor;
		this.tab = query == null ? lastTab : Tab.SEARCH;
		if (query != null) this.query = query;
	}

	public static void open(BlockPos anchor, String query) {
		Minecraft.getInstance().setScreenAndShow(new RemoteScreen(anchor, query));
	}

	@Override
	public boolean isPauseScreen() {
		return false; // the video keeps playing behind the remote
	}

	@Override
	protected void init() {
		pw = Math.min(width - 20, 560);
		ph = Math.min(height - 20, 340);
		px = (width - pw) / 2;
		py = (height - ph) / 2;
		cx = px + SIDEBAR + GAP;
		cy = py + HEADER + 4;
		cw = pw - SIDEBAR - GAP * 2;
		ch = ph - HEADER - BAR - 8;
		String old = search == null ? query : search.getValue();
		search = new EditBox(font, cx + 18, cy + 4, cw - 26, 12, Component.literal("Search YouTube"));
		search.setBordered(false);
		search.setMaxLength(200);
		search.setTextColor(TEXT);
		search.setHint(Component.literal("Search YouTube").withStyle(s -> s.withColor(MUTED)));
		search.setValue(old);
		addWidget(search);
		if (opened == 0) {
			opened = System.currentTimeMillis();
			select(tab);
		}
		search.setFocused(tab == Tab.SEARCH && videos.isEmpty());
		if (search.isFocused()) setFocused(search);
	}

	// ------------------------------------------------------------------ data

	private Optional<TvBlockEntity> anchorEntity() {
		return minecraft.level != null && minecraft.level.getBlockEntity(anchor) instanceof TvBlockEntity be ? Optional.of(be) : Optional.empty();
	}

	private ScreenState state() {
		return anchorEntity().map(be -> be.state).orElse(new ScreenState());
	}

	private void select(Tab t) {
		tab = t;
		lastTab = t;
		tabChanged = System.currentTimeMillis();
		scroll = scrollTarget = 0;
		problem = null;
		videos = List.of();
		loading = false;
		token++;
		if (search != null) {
			search.setFocused(t == Tab.SEARCH);
			if (t == Tab.SEARCH) setFocused(search);
		}
		if (t == Tab.QUEUE || !Login.signedIn() || Tools.needsConsent()) return;
		if (t == Tab.SEARCH && query.isBlank()) return;
		load(t.feed, query);
	}

	private void load(YouTube.Feed feed, String q) {
		int mine = ++token;
		loading = true;
		problem = null;
		YouTube.feed(feed, q).whenComplete((list, err) -> minecraft.execute(() -> {
			if (mine != token) return;
			loading = false;
			if (err != null) {
				problem = YouTube.message(err);
				problemSignIn = YouTube.wantsSignIn(err);
				return;
			}
			videos = list;
		}));
	}

	private void runSearch() {
		query = search.getValue().trim();
		if (query.isEmpty()) return;
		scroll = scrollTarget = 0;
		videos = List.of();
		load(YouTube.Feed.SEARCH, query);
	}

	private void change(Consumer<ScreenState> c) {
		ClientControl.change(anchor, c);
	}

	private double live(ScreenState st) {
		double l = Playbacks.livePosition(anchor);
		return l >= 0 ? l : st.position;
	}

	private void say(String text) {
		toast = text;
		toastAt = System.currentTimeMillis();
	}

	private void playNow(Video v) {
		change(s -> s.play(v, 0));
		say("Playing: " + v.title());
	}

	private void enqueue(Video v) {
		ScreenState st = state();
		if (!st.hasVideo()) {
			playNow(v);
			return;
		}
		change(s -> s.queue.add(v));
		say("Added to the queue: " + v.title());
	}

	private void togglePause() {
		ScreenState st = state();
		if (!st.hasVideo()) return;
		double at = live(st);
		change(s -> {
			s.position = at;
			s.paused = !s.paused;
		});
	}

	private void seekTo(double seconds) {
		ScreenState st = state();
		if (!st.hasVideo()) return;
		double t = Math.max(0, st.duration > 0 ? Math.min(seconds, st.duration - 1) : seconds);
		change(s -> s.position = t);
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		pollMouse(); // before the buttons are laid out again: a click lands on what was on screen
		hits.clear();
		long now = System.currentTimeMillis();
		float t = ease(Math.min(1, (now - opened) / 180f));
		g.fill(0, 0, width, height, (int) (0x99 * t) << 24);
		var pose = g.pose();
		pose.pushMatrix();
		float s = 0.96f + 0.04f * t;
		pose.translate(width / 2f, height / 2f);
		pose.scale(s, s);
		pose.translate(-width / 2f, -height / 2f + (1 - t) * 8);

		round(g, px, py, px + pw, py + ph, BACK);
		round(g, px, py, px + SIDEBAR, py + ph, SIDE);
		g.fill(px + SIDEBAR, py + HEADER, px + pw, py + HEADER + 1, LINE);
		g.fill(px, py + ph - BAR, px + pw, py + ph - BAR + 1, LINE);

		int mx = g.mouseX(), my = g.mouseY();
		header(g, mx, my);
		sidebar(g, mx, my, now);
		content(g, mx, my, now);
		playerBar(g, mx, my, now);
		pose.popMatrix();
		if (search != null && tab == Tab.SEARCH && Login.signedIn() && !Tools.needsConsent()) search.extractRenderState(g);
	}

	private void header(GuiGraphicsExtractor g, int mx, int my) {
		Icons.TV.draw(g, px + 10, py + 8, 11, GOLD);
		g.text(font, Component.literal("The Cinema Mod").withStyle(st -> st.withBold(true)), px + 25, py + 10, GOLD, false);
		String who = Login.signedIn() ? (Login.account().isEmpty() ? "Signed in" : Login.account()) : "Not signed in";
		int ww = font.width(who);
		int rx = px + pw - 24;
		Icons.USER.draw(g, rx - ww - 14, py + 8, 10, Login.signedIn() ? MUTED : RED);
		g.text(font, who, rx - ww, py + 10, Login.signedIn() ? MUTED : RED, false);
		boolean hov = in(mx, my, px + pw - 18, py + 6, px + pw - 4, py + 20);
		Icons.CLOSE.draw(g, px + pw - 16, py + 8, 10, hov ? TEXT : MUTED);
		hits.add(new Hit(px + pw - 18, py + 6, px + pw - 4, py + 20, this::onClose));
		String title = tab == Tab.SEARCH ? "Search" : tab.label();
		int brandEnd = px + 25 + font.width(Component.literal("The Cinema Mod").withStyle(st -> st.withBold(true))) + 10;
		int tx = Math.max(px + SIDEBAR + GAP, brandEnd);
		if (tx + font.width(title) + 10 < rx - ww - 16) {
			if (tx > px + SIDEBAR + GAP) g.text(font, "·", tx - 7, py + 10, DIM, false);
			g.text(font, Component.literal(title).withStyle(st -> st.withBold(true)), tx, py + 10, TEXT, false);
		}
	}

	private void sidebar(GuiGraphicsExtractor g, int mx, int my, long now) {
		int y = py + HEADER + 6;
		for (Tab t : Tab.values()) {
			int x0 = px + 6, x1 = px + SIDEBAR - 6, y0 = y, y1 = y + 18;
			boolean on = t == tab, hov = in(mx, my, x0, y0, x1, y1);
			if (on) round(g, x0, y0, x1, y1, 0xFF1F1F27);
			else if (hov) round(g, x0, y0, x1, y1, 0xFF19191F);
			if (on) g.fill(x0, y0 + 4, x0 + 2, y1 - 4, GOLD);
			int c = on ? TEXT : hov ? 0xFFD0D0D8 : MUTED;
			t.icon.draw(g, x0 + 7, y0 + 4, 10, on ? GOLD : c);
			String label = t.label();
			if (t == Tab.QUEUE) {
				int n = state().queue.size();
				if (n > 0) label += "  " + n;
			}
			g.text(font, label, x0 + 22, y0 + 5, c, false);
			Tab target = t;
			hits.add(new Hit(x0, y0, x1, y1, () -> select(target)));
			y += 20;
			if (t == Tab.SEARCH) {
				g.fill(x0 + 4, y + 1, x1 - 4, y + 2, LINE);
				y += 6;
			}
		}
		// little footer: the screen's size, when there's room under the tabs
		if (y + 4 < py + ph - BAR - 14) anchorEntity().ifPresent(be -> {
			var s = net.stxr.cinema.block.Screens.at(minecraft.level, anchor);
			s.ifPresent(scr -> g.text(font, scr.w() + " x " + scr.h() + " screen", px + 12, py + ph - BAR - 14, DIM, false));
		});
	}

	private void content(GuiGraphicsExtractor g, int mx, int my, long now) {
		if (!Login.signedIn()) {
			signInPanel(g, mx, my);
			return;
		}
		if (Tools.needsConsent() || !Tools.status.isEmpty()) {
			toolsPanel(g, mx, my, now);
			return;
		}
		int top = cy;
		if (tab == Tab.SEARCH) {
			boolean focus = search.isFocused();
			round(g, cx, cy, cx + cw, cy + 18, focus ? 0xFF22222A : 0xFF1A1A20);
			if (focus) outline(g, cx, cy, cx + cw, cy + 18, 0x66F5B841);
			Icons.SEARCH.draw(g, cx + 5, cy + 4, 10, focus ? GOLD : MUTED);
			hits.add(new Hit(cx, cy, cx + cw, cy + 18, () -> {
				search.setFocused(true);
				setFocused(search);
			}));
			top = cy + 24;
		}
		int bottom = cy + ch;
		if (tab == Tab.QUEUE) {
			queueList(g, mx, my, top, bottom);
			return;
		}
		if (loading) {
			spinner(g, cx + cw / 2, (top + bottom) / 2 - 6, now);
			String msg = "Loading " + (tab == Tab.SEARCH ? "results" : tab.label()) + "...";
			g.text(font, msg, cx + (cw - font.width(msg)) / 2, (top + bottom) / 2 + 12, MUTED, false);
			return;
		}
		if (problem != null) {
			message(g, top, bottom, problem, RED);
			int by = (top + bottom) / 2 + 22;
			button(g, mx, my, cx + cw / 2 - (problemSignIn ? 62 : 30), by, 60, "Try again", false, () -> select(tab));
			if (problemSignIn) button(g, mx, my, cx + cw / 2 + 2, by, 60, "Sign in", true, () -> {
				Login.signOut(); // that sign-in has stopped working: start clean
				startSignIn(null);
			});
			return;
		}
		if (videos.isEmpty()) {
			message(g, top, bottom, tab == Tab.SEARCH ? (query.isBlank() ? "Search for anything on YouTube." : "Nothing found.") : "Nothing here yet.", MUTED);
			return;
		}
		grid(g, mx, my, now, top, bottom);
	}

	private void grid(GuiGraphicsExtractor g, int mx, int my, long now, int top, int bottom) {
		int cols = Math.max(1, (cw + GAP) / (120 + GAP));
		int cardW = (cw - GAP * (cols - 1)) / cols, thumbH = cardW * 9 / 16, cardH = thumbH + 26;
		int rows = (videos.size() + cols - 1) / cols;
		maxScroll = Math.max(0, rows * (cardH + GAP) - GAP - (bottom - top));
		scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget));
		scroll += (scrollTarget - scroll) * 0.35;
		float appear = ease(Math.min(1, (now - tabChanged) / 220f));
		g.enableScissor(cx, top, cx + cw, bottom);
		String current = state().videoId;
		// Card text goes on in a second pass, after every picture: 26.4's GUI renderer can otherwise put a later
		// picture's layer over earlier text.
		List<Runnable> words = new ArrayList<>();
		for (int i = 0; i < videos.size(); i++) {
			Video v = videos.get(i);
			int col = i % cols, row = i / cols;
			int x = cx + col * (cardW + GAP), y = top + row * (cardH + GAP) - (int) scroll + (int) ((1 - appear) * 10);
			if (y > bottom || y + cardH < top) continue;
			boolean hov = in(mx, my, x, y, x + cardW, y + cardH) && my >= top && my < bottom;
			round(g, x, y, x + cardW, y + cardH, hov ? CARD_HOVER : CARD);
			var thumb = Thumbs.get(v.id());
			if (thumb != null) g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, thumb, x, y, 0, 0, cardW, thumbH, 320, 180, 320, 180, hov ? 0xFFFFFFFF : 0xFFE6E6E6);
			else {
				g.fill(x, y, x + cardW, y + thumbH, 0xFF101014);
				Icons.PLAY.draw(g, x + cardW / 2 - 6, y + thumbH / 2 - 6, 12, DIM);
			}
			if (v.duration() > 0) {
				String d = Time.format(v.duration());
				int dw = font.width(d);
				g.fill(x + cardW - dw - 6, y + thumbH - 12, x + cardW - 2, y + thumbH - 2, 0xD0000000);
				words.add(() -> g.text(font, d, x + cardW - dw - 4, y + thumbH - 11, TEXT, false));
			}
			if (v.id().equals(current)) {
				g.fill(x, y, x + 3, y + thumbH, GOLD);
				g.fill(x + 5, y + 4, x + 5 + font.width("NOW PLAYING") + 4, y + 14, 0xE0F5B841);
				words.add(() -> g.text(font, "NOW PLAYING", x + 7, y + 5, 0xFF1A1206, false));
			}
			words.add(() -> {
				g.text(font, fit(v.title(), cardW - 8), x + 4, y + thumbH + 4, hov ? TEXT : 0xFFE4E4EA, false);
				g.text(font, fit(v.channel(), cardW - 8), x + 4, y + thumbH + 15, MUTED, false);
			});
			if (hov) {
				outline(g, x, y, x + cardW, y + cardH, 0x80F5B841);
				int qx = x + cardW - 18, qy = y + 3;
				boolean qh = in(mx, my, qx, qy, qx + 15, qy + 15);
				round(g, qx, qy, qx + 15, qy + 15, qh ? 0xF0F5B841 : 0xD0000000);
				Icons.PLUS.draw(g, qx + 3, qy + 3, 9, qh ? 0xFF1A1206 : TEXT);
				if (qh) g.setTooltipForNextFrame(font, Component.literal("Add to queue"), mx, my);
				hits.add(new Hit(qx, qy, qx + 15, qy + 15, () -> enqueue(v)));
				if (!qh) g.setTooltipForNextFrame(font, Component.literal(v.title()), mx, my);
				hits.add(new Hit(x, Math.max(y, top), x + cardW, Math.min(y + cardH, bottom), () -> playNow(v)));
			}
		}
		words.forEach(Runnable::run);
		g.disableScissor();
		if (maxScroll > 0) {
			int track = bottom - top, knob = Math.max(16, (int) (track * track / (double) (track + maxScroll)));
			int ky = top + (int) ((track - knob) * (scroll / maxScroll));
			g.fill(cx + cw + 3, ky, cx + cw + 5, ky + knob, 0x60FFFFFF);
		}
	}

	private void queueList(GuiGraphicsExtractor g, int mx, int my, int top, int bottom) {
		ScreenState st = state();
		if (st.queue.isEmpty()) {
			message(g, top, bottom, "The queue is empty. Hover a video and press + to add it.", MUTED);
			return;
		}
		int y = top;
		g.text(font, st.queue.size() + " up next" + (st.autoplay ? "" : "  (autoplay is off)"), cx, y + 2, MUTED, false);
		button(g, mx, my, cx + cw - 50, y - 2, 50, "Clear", false, () -> change(s -> s.queue.clear()));
		y += 16;
		g.enableScissor(cx, y, cx + cw, bottom);
		List<Runnable> words = new ArrayList<>(); // text after the pictures, as in grid()
		int i = 0;
		for (Video v : st.queue) {
			int rowY = y + i * 32;
			if (rowY > bottom) break;
			boolean hov = in(mx, my, cx, rowY, cx + cw, rowY + 28);
			round(g, cx, rowY, cx + cw, rowY + 28, hov ? CARD_HOVER : CARD);
			var thumb = Thumbs.get(v.id());
			if (thumb != null) g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, thumb, cx + 2, rowY + 2, 0, 0, 43, 24, 320, 180, 320, 180, 0xFFFFFFFF);
			int n = i + 1;
			words.add(() -> {
				g.text(font, n + ".", cx + 50, rowY + 5, MUTED, false);
				g.text(font, fit(v.title(), cw - 110), cx + 64, rowY + 5, TEXT, false);
				g.text(font, fit(v.channel() + (v.duration() > 0 ? "  " + Time.format(v.duration()) : ""), cw - 110), cx + 64, rowY + 16, MUTED, false);
			});
			int index = i;
			int bx = cx + cw - 18;
			boolean xh = in(mx, my, bx, rowY + 7, bx + 14, rowY + 21);
			Icons.CLOSE.draw(g, bx + 2, rowY + 9, 10, xh ? RED : hov ? MUTED : DIM);
			hits.add(new Hit(bx, rowY + 7, bx + 14, rowY + 21, () -> change(s -> { if (index < s.queue.size()) s.queue.remove(index); })));
			int px0 = cx + cw - 36;
			boolean ph0 = in(mx, my, px0, rowY + 7, px0 + 14, rowY + 21);
			Icons.PLAY.draw(g, px0 + 2, rowY + 9, 10, ph0 ? GOLD : hov ? MUTED : DIM);
			hits.add(new Hit(px0, rowY + 7, px0 + 14, rowY + 21, () -> change(s -> {
				if (index < s.queue.size()) s.play(s.queue.remove(index), 0);
			})));
			i++;
		}
		words.forEach(Runnable::run);
		g.disableScissor();
	}

	private void signInPanel(GuiGraphicsExtractor g, int mx, int my) {
		int mid = cx + cw / 2, y = cy + ch / 2 - 50;
		long now = System.currentTimeMillis();
		Icons.USER.draw(g, mid - 10, y, 20, GOLD);
		center(g, Component.literal("Sign in to YouTube").withStyle(s -> s.withBold(true)), mid, y + 28, TEXT);
		Login.Phase phase = Login.phase();
		if (phase == Login.Phase.WINDOW) {
			center(g, "A " + Login.using() + " window opened. Sign in to YouTube", mid, y + 42, MUTED);
			center(g, "there, then close that window to finish.", mid, y + 52, MUTED);
			spinner(g, mid, y + 74, now);
			button(g, mx, my, mid - 40, y + 92, 80, "Cancel", false, Login::cancel);
			return;
		}
		if (phase != Login.Phase.IDLE) {
			center(g, phase == Login.Phase.SAVING ? "Saving your sign-in..." : "Checking your account...", mid, y + 42, MUTED);
			spinner(g, mid, y + 66, now);
			return;
		}
		center(g, "Sign in once, in a window of your own browser.", mid, y + 42, MUTED);
		center(g, "Your sign-in stays on this PC.", mid, y + 52, MUTED);
		button(g, mx, my, mid - 60, y + 68, 120, "Sign in", true, () -> startSignIn(null));
		int next = y + 90;
		if (Login.hasFirefox()) {
			button(g, mx, my, mid - 60, next, 120, "Use Firefox instead", false, () -> startSignIn("firefox"));
			next += 22;
		}
		String problem = Login.problem();
		if (!problem.isEmpty()) message(g, next, next + 34, problem, RED);
	}

	private void startSignIn(String browser) {
		Login.signIn(browser).thenRun(() -> minecraft.execute(() -> select(tab)));
	}

	/** Where the signed-out panel's buttons are: x, then the Sign in and Cancel buttons' y (centres, in GUI pixels). For the in-game test. */
	public int[] signInButtonForTests() {
		int y = cy + ch / 2 - 50;
		return new int[] { cx + cw / 2, y + 76, y + 100 };
	}

	private void toolsPanel(GuiGraphicsExtractor g, int mx, int my, long now) {
		int mid = cx + cw / 2, y = cy + ch / 2 - 46;
		Icons.DOWNLOAD.draw(g, mid - 10, y, 20, GOLD);
		center(g, Component.literal("One-time setup").withStyle(s -> s.withBold(true)), mid, y + 28, TEXT);
		if (!Tools.status.isEmpty()) {
			center(g, Tools.status, mid, y + 44, MUTED);
			spinner(g, mid, y + 70, now);
			return;
		}
		center(g, "Videos play with three free programs: ffmpeg, yt-dlp", mid, y + 42, MUTED);
		center(g, "and Deno (about 150 MB, from GitHub).", mid, y + 52, MUTED);
		button(g, mx, my, mid - 70, y + 68, 140, "Download them", true, () -> Tools.allowAndInstall().thenRun(() -> minecraft.execute(() -> select(tab))));
	}

	private void playerBar(GuiGraphicsExtractor g, int mx, int my, long now) {
		ScreenState st = state();
		int y0 = py + ph - BAR + 1, y1 = py + ph, mid = (y0 + y1) / 2;
		int x = px + 8;
		Playback pb = Playbacks.get(anchor);
		if (!st.hasVideo()) {
			Icons.TV.draw(g, x + 2, mid - 6, 12, DIM);
			g.text(font, toastNow(now) != null ? toastNow(now) : "Nothing playing. Pick a video.", x + 20, mid - 4, toastNow(now) != null ? GOLD : MUTED, false);
			return;
		}
		boolean roomy = pw >= 480;
		int infoX = x;
		if (roomy) {
			var thumb = Thumbs.get(st.videoId);
			if (thumb != null) g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, thumb, x, mid - 11, 0, 0, 39, 22, 320, 180, 320, 180, 0xFFFFFFFF);
			else g.fill(x, mid - 11, x + 39, mid + 11, 0xFF15151A);
			infoX = x + 45;
		}
		int infoW = Math.max(64, Math.min(150, pw - 380));
		String title = st.title.isEmpty() ? (pb != null && !pb.title().isEmpty() ? pb.title() : "Loading...") : st.title;
		g.text(font, fit(title, infoW), infoX, mid - 9, TEXT, false);
		String sub = toastNow(now) != null ? toastNow(now) : pb != null && pb.problem() != null ? pb.problem() : pb != null && pb.loading() ? "Loading..." : st.channel;
		g.text(font, fit(sub, infoW), infoX, mid + 2, toastNow(now) != null ? GOLD : pb != null && pb.problem() != null ? RED : MUTED, false);
		if (in(mx, my, infoX, mid - 10, infoX + infoW, mid + 10) && font.width(title) > infoW) g.setTooltipForNextFrame(font, Component.literal(title), mx, my);

		// transport
		int bx = infoX + infoW + 8;
		boolean playing = !st.paused;
		int pr = 9;
		boolean ph0 = in(mx, my, bx, mid - pr, bx + pr * 2, mid + pr);
		circle(g, bx + pr, mid, pr, ph0 ? 0xFFFFCC66 : GOLD);
		(playing ? Icons.PAUSE : Icons.PLAY).draw(g, bx + pr - 5, mid - 5, 10, 0xFF1A1206);
		hits.add(new Hit(bx, mid - pr, bx + pr * 2, mid + pr, this::togglePause));
		bx += pr * 2 + 6;
		bx = iconButton(g, mx, my, bx, mid, Icons.STOP, "Stop", () -> change(ScreenState::clearVideo));
		bx = iconButton(g, mx, my, bx, mid, Icons.NEXT, st.queue.isEmpty() ? "Next (queue is empty)" : "Next in queue", () -> ClientControl.next(anchor, true));

		// seek bar
		double pos = dragSeek ? dragValue : live(st);
		double dur = st.duration > 0 ? st.duration : pb != null ? pb.duration() : 0;
		int volW = roomy ? 44 : 28;
		int vx = px + pw - 52 - volW;
		int right = vx - 8;
		String times = Time.format(pos) + (dur > 0 ? " / " + Time.format(dur) : "");
		int tw = font.width(times);
		seekX0 = bx + 4;
		seekX1 = right - tw - 8;
		boolean sh = in(mx, my, seekX0 - 2, mid - 5, seekX1 + 2, mid + 5) || dragSeek;
		int th = sh ? 4 : 2;
		g.fill(seekX0, mid - th / 2, seekX1, mid - th / 2 + th, 0xFF2C2C35);
		if (dur > 0) {
			int fx = seekX0 + (int) ((seekX1 - seekX0) * Math.min(1, pos / dur));
			g.fill(seekX0, mid - th / 2, fx, mid - th / 2 + th, GOLD);
			if (sh) circle(g, fx, mid, 4, 0xFFFFFFFF);
			if (sh && !dragSeek) {
				double at = (mx - seekX0) / (double) (seekX1 - seekX0) * dur;
				if (mx >= seekX0 && mx <= seekX1) g.setTooltipForNextFrame(font, Component.literal(Time.format(at)), mx, my - 6);
			}
		}
		g.text(font, times, seekX1 + 6, mid - 4, MUTED, false);

		// volume and autoplay
		boolean muted = st.volume == 0;
		boolean vh = in(mx, my, vx, mid - 7, vx + 12, mid + 7);
		(muted ? Icons.MUTE : Icons.VOLUME).draw(g, vx, mid - 5, 10, vh ? TEXT : MUTED);
		hits.add(new Hit(vx, mid - 7, vx + 12, mid + 7, () -> {
			int to = muted ? Math.max(10, lastVolume) : 0;
			if (!muted) lastVolume = st.volume;
			change(s -> s.volume = to);
		}));
		volX0 = vx + 15;
		volX1 = vx + 15 + volW;
		int vol = dragVolume ? (int) dragValue : st.volume;
		boolean volh = in(mx, my, volX0 - 2, mid - 5, volX1 + 2, mid + 5) || dragVolume;
		int vth = volh ? 4 : 2;
		g.fill(volX0, mid - vth / 2, volX1, mid - vth / 2 + vth, 0xFF2C2C35);
		int vfx = volX0 + (volX1 - volX0) * vol / 100;
		g.fill(volX0, mid - vth / 2, vfx, mid - vth / 2 + vth, TEXT);
		if (volh) {
			circle(g, vfx, mid, 3, 0xFFFFFFFF);
			g.setTooltipForNextFrame(font, Component.literal(vol + "%"), mx, my - 6);
		}
		int ax = px + pw - 26;
		boolean ah = in(mx, my, ax - 2, mid - 8, ax + 14, mid + 8);
		Icons.AUTOPLAY.draw(g, ax, mid - 6, 12, st.autoplay ? GOLD : ah ? TEXT : DIM);
		if (ah) g.setTooltipForNextFrame(font, Component.literal("Autoplay the queue: " + (st.autoplay ? "on" : "off")), mx, my);
		hits.add(new Hit(ax - 2, mid - 8, ax + 14, mid + 8, () -> change(s -> s.autoplay = !s.autoplay)));
	}

	/** The text cut to fit the width, with "..." when it was cut. */
	private String fit(String s, int w) {
		if (font.width(s) <= w) return s;
		return font.plainSubstrByWidth(s, Math.max(0, w - font.width("..."))).stripTrailing() + "...";
	}

	private String toastNow(long now) {
		return toast != null && now - toastAt < 2500 ? toast : null;
	}

	// ------------------------------------------------------------------ small drawing helpers

	private int iconButton(GuiGraphicsExtractor g, int mx, int my, int x, int mid, Icons icon, String tip, Runnable action) {
		boolean h = in(mx, my, x, mid - 8, x + 16, mid + 8);
		if (h) {
			round(g, x, mid - 8, x + 16, mid + 8, 0xFF24242C);
			g.setTooltipForNextFrame(font, Component.literal(tip), mx, my);
		}
		icon.draw(g, x + 3, mid - 5, 10, h ? TEXT : MUTED);
		hits.add(new Hit(x, mid - 8, x + 16, mid + 8, action));
		return x + 18;
	}

	private void button(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, String label, boolean primary, Runnable action) {
		boolean h = in(mx, my, x, y, x + w, y + 16);
		int bg = primary ? (h ? 0xFFFFCC66 : GOLD) : (h ? 0xFF2A2A33 : 0xFF202027);
		round(g, x, y, x + w, y + 16, bg);
		String l = font.plainSubstrByWidth(label, w - 6);
		g.text(font, l, x + (w - font.width(l)) / 2, y + 4, primary ? 0xFF1A1206 : TEXT, false);
		hits.add(new Hit(x, y, x + w, y + 16, action));
	}

	private void message(GuiGraphicsExtractor g, int top, int bottom, String text, int color) {
		List<String> lines = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String word : text.split(" ")) {
			if (!cur.isEmpty() && font.width(cur + " " + word) > cw - 40) {
				lines.add(cur.toString());
				cur.setLength(0);
			}
			if (!cur.isEmpty()) cur.append(' ');
			cur.append(word);
		}
		if (!cur.isEmpty()) lines.add(cur.toString());
		int y = (top + bottom) / 2 - lines.size() * 5 - 4;
		for (String l : lines) {
			center(g, l, cx + cw / 2, y, color);
			y += 10;
		}
	}

	private void center(GuiGraphicsExtractor g, String s, int x, int y, int color) {
		g.text(font, s, x - font.width(s) / 2, y, color, false);
	}

	private void center(GuiGraphicsExtractor g, Component s, int x, int y, int color) {
		g.text(font, s, x - font.width(s) / 2, y, color, false);
	}

	private static void spinner(GuiGraphicsExtractor g, int x, int y, long now) {
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4;
			int alpha = (int) (60 + 195 * ((i - now / 90.0) % 8 + 8) % 8 / 8);
			int dx = (int) Math.round(Math.cos(a) * 8), dy = (int) Math.round(Math.sin(a) * 8);
			g.fill(x + dx - 1, y + dy - 1, x + dx + 2, y + dy + 2, alpha << 24 | 0xF5B841);
		}
	}

	private static void round(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int c) {
		g.fill(x0 + 2, y0, x1 - 2, y1, c);
		g.fill(x0, y0 + 2, x0 + 2, y1 - 2, c);
		g.fill(x1 - 2, y0 + 2, x1, y1 - 2, c);
		g.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, c);
		g.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, c);
		g.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, c);
		g.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, c);
	}

	private static void outline(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int c) {
		g.fill(x0 + 2, y0, x1 - 2, y0 + 1, c);
		g.fill(x0 + 2, y1 - 1, x1 - 2, y1, c);
		g.fill(x0, y0 + 2, x0 + 1, y1 - 2, c);
		g.fill(x1 - 1, y0 + 2, x1, y1 - 2, c);
		g.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, c);
		g.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, c);
		g.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, c);
		g.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, c);
	}

	private static void circle(GuiGraphicsExtractor g, int cx, int cy, int r, int c) {
		for (int dy = -r; dy <= r; dy++) {
			int dx = (int) Math.round(Math.sqrt(r * r - dy * dy));
			g.fill(cx - dx, cy + dy, cx + dx, cy + dy + 1, c);
		}
	}

	private static boolean in(double mx, double my, int x0, int y0, int x1, int y1) {
		return mx >= x0 && mx < x1 && my >= y0 && my < y1;
	}

	private static float ease(float t) {
		return 1 - (1 - t) * (1 - t) * (1 - t);
	}

	// ------------------------------------------------------------------ input

	/** Set when a click came early (see MouseHandlerMixin), so the same click arriving the usual way is ignored. */
	private boolean pressTaken, releaseTaken;

	/** The click, straight from the mouse, before other mods can swallow it (see MouseHandlerMixin). */
	public void earlyMouseClicked(MouseButtonEvent e) {
		pressTaken = false;
		handleClick(e, false);
		pressTaken = true;
	}

	public void earlyMouseReleased(MouseButtonEvent e) {
		releaseTaken = false;
		handleRelease(e);
		releaseTaken = true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (pressTaken) {
			pressTaken = false;
			return true;
		}
		return handleClick(e, doubleClick);
	}

	// Some setups never pass a click on to the screen at all (another mod catches every mouse event first). The remote
	// also watches the left button itself, and takes a press that didn't arrive as an event within a moment.
	private static java.lang.reflect.Method glfwGetMouseButton;
	private static boolean cantReadMouse;
	private boolean leftWasDown = true, pressFromPoll; // a button already held as the remote opens isn't a click
	/** In-game tests only: the left button's state, since tests can't hold the real one. */
	public static volatile Boolean testLeftDown;
	private long lastPressNanos;

	private boolean leftDown() {
		if (testLeftDown != null && net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()) return testLeftDown;
		if (cantReadMouse) return false;
		try {
			if (glfwGetMouseButton == null) glfwGetMouseButton = Class.forName("org.lwjgl.glfw.GLFW").getMethod("glfwGetMouseButton", long.class, int.class);
			return (int) glfwGetMouseButton.invoke(null, minecraft.getWindow().handle(), 0) == 1;
		} catch (ReflectiveOperationException | RuntimeException ex) {
			cantReadMouse = true;
			net.stxr.cinema.CinemaMod.LOG.warn("Can't read the mouse directly", ex);
			return false;
		}
	}

	private void pollMouse() {
		boolean down = leftDown();
		if (down != leftWasDown) {
			com.mojang.blaze3d.platform.Window w = minecraft.getWindow();
			MouseButtonEvent e = new MouseButtonEvent(minecraft.mouseHandler.getScaledXPos(w), minecraft.mouseHandler.getScaledYPos(w),
					new net.minecraft.client.input.MouseButtonInfo(0, 0));
			if (down && System.nanoTime() - lastPressNanos > 300_000_000L) {
				net.stxr.cinema.CinemaMod.LOG.info("A click at {}, {} never reached the remote as an event; taking it from the mouse", (int) e.x(), (int) e.y());
				pressFromPoll = true;
				handleClick(e, false);
			} else if (!down && pressFromPoll) {
				pressFromPoll = false;
				handleRelease(e);
			}
		}
		leftWasDown = down;
	}

	private boolean handleClick(MouseButtonEvent e, boolean doubleClick) {
		if (e.button() == 0) lastPressNanos = System.nanoTime();
		if (e.button() == 0) {
			ScreenState st = state();
			if (st.hasVideo() && in(e.x(), e.y(), seekX0 - 2, py + ph - BAR / 2 - 5, seekX1 + 2, py + ph - BAR / 2 + 5) && st.duration > 0) {
				dragSeek = true;
				dragValue = Math.max(0, Math.min(1, (e.x() - seekX0) / (seekX1 - seekX0))) * st.duration;
				return true;
			}
			if (st.hasVideo() && in(e.x(), e.y(), volX0 - 2, py + ph - BAR / 2 - 5, volX1 + 2, py + ph - BAR / 2 + 5)) {
				dragVolume = true;
				dragValue = Math.round(Math.max(0, Math.min(1, (e.x() - volX0) / (volX1 - volX0))) * 100);
				return true;
			}
			if (!Login.signedIn()) net.stxr.cinema.CinemaMod.LOG.info("Remote click at {}, {} while signed out ({} buttons)", (int) e.x(), (int) e.y(), hits.size());
			for (int i = hits.size() - 1; i >= 0; i--) {
				Hit h = hits.get(i);
				if (h.in(e.x(), e.y())) {
					if (!(tab == Tab.SEARCH && in(e.x(), e.y(), cx, cy, cx + cw, cy + 18))) search.setFocused(false);
					h.action().run();
					return true;
				}
			}
		}
		return super.mouseClicked(e, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		ScreenState st = state();
		if (dragSeek && st.duration > 0) {
			dragValue = Math.max(0, Math.min(1, (e.x() - seekX0) / (seekX1 - seekX0))) * st.duration;
			return true;
		}
		if (dragVolume) {
			dragValue = Math.round(Math.max(0, Math.min(1, (e.x() - volX0) / (volX1 - volX0))) * 100);
			return true;
		}
		return super.mouseDragged(e, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		if (releaseTaken) {
			releaseTaken = false;
			return true;
		}
		return handleRelease(e);
	}

	private boolean handleRelease(MouseButtonEvent e) {
		if (dragSeek) {
			dragSeek = false;
			seekTo(dragValue);
			return true;
		}
		if (dragVolume) {
			dragVolume = false;
			int v = (int) dragValue;
			change(s -> s.volume = v);
			return true;
		}
		return super.mouseReleased(e);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double h, double v) {
		if (in(x, y, cx, cy, cx + cw, cy + ch)) {
			scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget - v * 40));
			return true;
		}
		return super.mouseScrolled(x, y, h, v);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		boolean typing = search != null && search.isFocused() && tab == Tab.SEARCH;
		int k = e.key();
		if (typing && (k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER)) {
			runSearch();
			search.setFocused(false);
			return true;
		}
		if (!typing) {
			ScreenState st = state();
			if (k == InputConstants.KEY_SPACE || k == InputConstants.KEY_K) {
				togglePause();
				return true;
			}
			if (k == InputConstants.KEY_LEFT || k == InputConstants.KEY_J) {
				seekTo(live(st) - 10);
				return true;
			}
			if (k == InputConstants.KEY_RIGHT || k == InputConstants.KEY_L) {
				seekTo(live(st) + 10);
				return true;
			}
		}
		return super.keyPressed(e);
	}
}
