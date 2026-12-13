package net.stxr.cinema.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.stxr.cinema.block.ScreenState;
import net.stxr.cinema.block.Screens;
import net.stxr.cinema.block.TvBlockEntity;
import net.stxr.cinema.client.ClientControl;
import net.stxr.cinema.client.Settings;
import net.stxr.cinema.client.TvCommands;
import net.stxr.cinema.client.play.Playback;
import net.stxr.cinema.client.play.Playbacks;
import net.stxr.cinema.client.yt.Login;
import net.stxr.cinema.client.yt.Tools;
import net.stxr.cinema.client.yt.YouTube;
import net.stxr.cinema.util.Time;
import net.stxr.cinema.util.Video;

/**
 * The TV remote: your YouTube feeds and search on the left and in a grid, a player bar along the bottom and a settings
 * page for quality and frame rate. Every action changes the screen's saved state in the world, so the TV (and /tv info)
 * always agree with it. The game keeps running while it's open, so the video keeps playing behind it.
 * <p>
 * Every piece of text goes through {@link #text} or {@link #lines}, which measure it and cut it to the room it has.
 */
public final class RemoteScreen extends Screen {
	private static final int PANEL = 0xF60E0E12, SIDE = 0xFF111116, LINE = 0xFF24242C, CARD = 0xFF18181E, CARD_HOVER = 0xFF222229;
	private static final int FIELD = 0xFF1A1A21, FIELD_ON = 0xFF202028, SKELETON = 0xFF1D1D24;
	private static final int TEXT = 0xFFF2F2F5, SOFT = 0xFFD2D2DA, MUTED = 0xFF9696A2, DIM = 0xFF5C5C68;
	private static final int GOLD = 0xFFF5B841, GOLD_HOVER = 0xFFFFCC66, INK = 0xFF1A1206, RED = 0xFFEF5A5F;
	private static final int HEADER = 28, BAR = 46;

	private enum Tab {
		HOME(YouTube.Feed.HOME, Icons.HOME), SEARCH(YouTube.Feed.SEARCH, Icons.SEARCH), SUBSCRIPTIONS(YouTube.Feed.SUBSCRIPTIONS, Icons.SUBS),
		LIKED(YouTube.Feed.LIKED, Icons.LIKED), WATCH_LATER(YouTube.Feed.WATCH_LATER, Icons.LATER), HISTORY(YouTube.Feed.HISTORY, Icons.HISTORY),
		QUEUE(null, Icons.QUEUE), SETTINGS(null, Icons.GEAR);

		final YouTube.Feed feed;
		final Icons icon;

		Tab(YouTube.Feed feed, Icons icon) {
			this.feed = feed;
			this.icon = icon;
		}

		String label() {
			return this == QUEUE ? "Queue" : this == SETTINGS ? "Settings" : feed.label;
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
	private long opened, tabChanged, loadStarted;
	private final List<Hit> hits = new ArrayList<>();
	private int px, py, pw, ph, side, cx, cy, cw, ch;
	private boolean compact;
	private boolean dragSeek, dragVolume;
	private double dragValue;
	private int seekX0 = -1, seekX1 = -1, volX0 = -1, volX1 = -1, barMid;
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
		pw = Math.min(width - 16, Math.max(Math.min(width - 16, 300), Math.min(width - 24, 640)));
		ph = Math.min(height - 16, Math.max(Math.min(height - 16, 200), Math.min(height - 24, 380)));
		px = (width - pw) / 2;
		py = (height - ph) / 2;
		compact = pw < 470;
side = compact ? 30 : 128;
		cx = px + side + 10;
		cy = py + HEADER + 8;
		cw = pw - side - 20;
		ch = ph - HEADER - BAR - 14;
		String old = search == null ? query : search.getValue();
		search = new EditBox(font, cx + 20, cy + 5, cw - 28, 12, Component.literal("Search YouTube"));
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
		lastTab = t == Tab.SETTINGS ? lastTab : t;
		tabChanged = System.currentTimeMillis();
		scroll = scrollTarget = maxScroll = 0;
		problem = null;
		videos = List.of();
		loading = false;
		token++;
		if (search != null) {
			search.setFocused(t == Tab.SEARCH);
			if (t == Tab.SEARCH) setFocused(search);
		}
		if (t.feed == null || !Login.signedIn() || Tools.needsConsent()) return;
		if (t == Tab.SEARCH && query.isBlank()) return;
		load(t.feed, query);
	}

	private void load(YouTube.Feed feed, String q) {
		int mine = ++token;
		loading = true;
		loadStarted = System.currentTimeMillis();
		problem = null;
		YouTube.feed(feed, q).whenComplete((list, err) -> minecraft.execute(() -> {
			if (mine != token) return;
			loading = false;
			tabChanged = System.currentTimeMillis();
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

	private double duration(ScreenState st) {
		Playback pb = Playbacks.get(anchor);
		return st.duration > 0 ? st.duration : pb != null ? pb.duration() : 0;
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		hits.clear();
		long now = System.currentTimeMillis();
		float t = ease(Math.min(1, (now - opened) / 200f));
		g.fill(0, 0, width, height, (int) (0xA0 * t) << 24);
		var pose = g.pose();
		pose.pushMatrix();
		float s = 0.965f + 0.035f * t;
		pose.translate(width / 2f, height / 2f);
		pose.scale(s, s);
		pose.translate(-width / 2f, -height / 2f + (1 - t) * 8);

		// a soft shadow, the panel, the sidebar and the lines between them
		for (int i = 4; i >= 1; i--) rect(g, px - i, py - i + 2, px + pw + i, py + ph + i + 2, 4 + i, 0x12000000);
		rect(g, px, py, px + pw, py + ph, 5, PANEL);
		rect(g, px, py, px + side, py + ph - BAR, 5, SIDE);
		g.fill(px + side - 4, py, px + side, py + ph - BAR, SIDE); // square on the right
		g.fill(px + side, py, px + side + 1, py + ph - BAR, LINE);
		g.fill(px + side + 1, py + HEADER, px + pw, py + HEADER + 1, LINE);
		g.fill(px, py + ph - BAR, px + pw, py + ph - BAR + 1, LINE);
		outline(g, px, py, px + pw, py + ph, 5, 0x18FFFFFF);

		int mx = g.mouseX(), my = g.mouseY();
		sidebar(g, mx, my);
		header(g, mx, my);
		content(g, mx, my, now);
		playerBar(g, mx, my, now);
		if (search != null && tab == Tab.SEARCH && Login.signedIn() && !Tools.needsConsent()) search.extractRenderState(g);
		pose.popMatrix();
	}

	private void header(GuiGraphicsExtractor g, int mx, int my) {
		int y = py + (HEADER - 8) / 2;
		int x = px + side + 12;
		// the page title, bold
		String title = tab == Tab.SEARCH && !query.isBlank() && !videos.isEmpty() ? "Results for \"" + query + "\"" : tab.label();
		// right side: the account chip and the close button
		int closeX = px + pw - 22;
		boolean ch0 = in(mx, my, closeX - 2, py + 6, closeX + 16, py + HEADER - 6);
		if (ch0) rect(g, closeX - 2, py + 6, closeX + 16, py + HEADER - 6, 3, 0xFF26262E);
		Icons.CLOSE.draw(g, closeX + 2, py + 9, 10, ch0 ? TEXT : MUTED);
		hits.add(new Hit(closeX - 2, py + 6, closeX + 16, py + HEADER - 6, this::onClose));

		boolean in = Login.signedIn();
		String who = in ? (Login.account().isEmpty() ? "Signed in" : Login.account()) : "Not signed in";
		int maxChip = Math.max(30, Math.min(130, (pw - side) / 3));
		String shown = cut(who, maxChip - 22);
		int chipW = font.width(shown) + 24, chipX = closeX - 8 - chipW;
		boolean hh = in(mx, my, chipX, py + 6, chipX + chipW, py + HEADER - 6);
		rect(g, chipX, py + 6, chipX + chipW, py + HEADER - 6, 7, hh ? 0xFF26262E : 0xFF1B1B22);
		Icons.USER.draw(g, chipX + 6, py + 9, 10, in ? GOLD : RED);
		g.text(font, shown, chipX + 19, y + 1, in ? SOFT : RED, false);
		if (hh && !shown.equals(who)) g.setTooltipForNextFrame(font, Component.literal(who), mx, my);
		hits.add(new Hit(chipX, py + 6, chipX + chipW, py + HEADER - 6, () -> select(Tab.SETTINGS)));

		text(g, bold(cutBold(title, chipX - 10 - x)), x, y + 1, TEXT);
	}

	private void sidebar(GuiGraphicsExtractor g, int mx, int my) {
		// brand
		if (compact) Icons.TV.draw(g, px + (side - 12) / 2, py + 8, 12, GOLD);
		else {
			Icons.TV.draw(g, px + 10, py + 8, 12, GOLD);
			text(g, bold(cutBold("The Cinema Mod", side - 34)), px + 27, py + 10, GOLD);
		}
		int y = py + HEADER + 6;
		int bottom = py + ph - BAR;
		// rows shrink to fit a short remote (the dividers go first)
		int count = Tab.values().length, space = bottom - y - 4;
		boolean dividers = space >= count * 18 + 10;
		int rowH = Math.max(12, Math.min(21, (space - (dividers ? 10 : 0)) / count)), itemH = rowH - 2;
		g.enableScissor(px, py + HEADER, px + side, bottom);
		for (Tab t : Tab.values()) {
			if (t == Tab.SETTINGS) y = Math.max(y, bottom - rowH - 4); // settings sit at the bottom
			int x0 = px + (compact ? 4 : 6), x1 = px + side - (compact ? 4 : 6), y0 = y, y1 = y + itemH;
			int iy = y0 + (itemH - 10) / 2, ty = y0 + (itemH - 8) / 2 + 1;
			boolean on = t == tab, hov = in(mx, my, x0, y0, x1, y1);
			if (on) rect(g, x0, y0, x1, y1, 4, 0xFF20202A);
			else if (hov) rect(g, x0, y0, x1, y1, 4, 0xFF1A1A21);
			if (on) g.fill(x0, y0 + Math.min(5, itemH / 4), x0 + 2, y1 - Math.min(5, itemH / 4), GOLD);
			int c = on ? TEXT : hov ? SOFT : MUTED;
			String label = t.label();
			int n = t == Tab.QUEUE ? state().queue.size() : 0;
			if (compact) {
				t.icon.draw(g, x0 + (x1 - x0 - 10) / 2, iy, 10, on ? GOLD : c);
				if (n > 0) {
					String b = n > 9 ? "9+" : String.valueOf(n);
					g.fill(x1 - font.width(b) - 3, y0 + 1, x1, y0 + 9, GOLD);
					g.text(font, b, x1 - font.width(b) - 1, y0 + 1, INK, false);
				}
				if (hov) g.setTooltipForNextFrame(font, Component.literal(label + (n > 0 ? " (" + n + ")" : "")), mx, my);
			} else {
				t.icon.draw(g, x0 + 7, iy, 10, on ? GOLD : c);
			int room = x1 - (x0 + 23) - 4; // for the label
				if (n > 0) {
					String b = String.valueOf(n);
					int bw = font.width(b) + 6;
					rect(g, x1 - 4 - bw, ty - 1, x1 - 4, ty + 8, 4, on ? GOLD : 0xFF2A2A33);
					g.text(font, b, x1 - 4 - bw + 3, ty, on ? INK : SOFT, false);
					room -= bw + 4;
				}
				text(g, label, x0 + 23, ty, room, c);
			}
			Tab target = t;
			hits.add(new Hit(x0, y0, x1, y1, () -> select(target)));
			y += rowH;
			if (dividers && (t == Tab.SEARCH || t == Tab.HISTORY)) {
				g.fill(x0 + 4, y + 1, x1 - 4, y + 2, LINE);
				y += 5;
			}
		}
		g.disableScissor();
	}

	private void content(GuiGraphicsExtractor g, int mx, int my, long now) {
		// nothing drawn here can spill out of the content area, however small the remote is
		g.enableScissor(cx - 1, cy - 1, cx + cw + 8, cy + ch + 1);
		int before = hits.size();
		page(g, mx, my, now);
		g.disableScissor();
		for (int i = hits.size() - 1; i >= before; i--) { // and nothing cut off can be clicked
			Hit h = hits.get(i);
			if (h.y1() <= cy - 1 || h.y0() >= cy + ch + 1) hits.remove(i);
		}
	}

	private void page(GuiGraphicsExtractor g, int mx, int my, long now) {
		if (tab == Tab.SETTINGS) {
			settings(g, mx, my, now);
			return;
		}
		if (!Login.signedIn()) {
			signInPanel(g, mx, my, now);
			return;
		}
		if (Tools.needsConsent() || !Tools.status.isEmpty()) {
			toolsPanel(g, mx, my, now);
			return;
		}
		int top = cy;
		if (tab == Tab.SEARCH) {
			boolean focus = search.isFocused();
			rect(g, cx, cy, cx + cw, cy + 20, 5, focus ? FIELD_ON : FIELD);
			if (focus) outline(g, cx, cy, cx + cw, cy + 20, 5, 0x80F5B841);
			Icons.SEARCH.draw(g, cx + 6, cy + 5, 10, focus ? GOLD : MUTED);
			hits.add(new Hit(cx, cy, cx + cw, cy + 20, () -> {
				search.setFocused(true);
				setFocused(search);
			}));
			top = cy + 26;
		}
		int bottom = cy + ch;
		if (tab == Tab.QUEUE) {
			queueList(g, mx, my, top, bottom);
			return;
		}
		if (loading) {
			skeleton(g, top, bottom, now);
			return;
		}
		if (problem != null) {
			int mid = (top + bottom) / 2;
			int h = lines(problem, cw - 40, 4).size() * 10;
			int y = mid - (h + 46) / 2;
			Icons.CLOSE.draw(g, cx + cw / 2 - 7, y, 14, RED);
			paragraph(g, problem, cx + cw / 2, y + 22, cw - 40, 4, RED);
			int by = y + 28 + h;
			if (problemSignIn) buttons(g, mx, my, cx + cw / 2, by, new String[] { "Try again", "Sign in again" }, new boolean[] { false, true },
					new Runnable[] { () -> select(tab), () -> {
						Login.signOut(); // that sign-in has stopped working: start clean
						startSignIn(null);
					} });
			else buttons(g, mx, my, cx + cw / 2, by, new String[] { "Try again" }, new boolean[] { false }, new Runnable[] { () -> select(tab) });
			return;
		}
		if (videos.isEmpty()) {
			String m = tab == Tab.SEARCH ? (query.isBlank() ? "Search for anything on YouTube." : "Nothing found for \"" + query + "\".") : "Nothing here yet.";
			int mid = (top + bottom) / 2;
			(tab == Tab.SEARCH ? Icons.SEARCH : tab.icon).draw(g, cx + cw / 2 - 8, mid - 22, 16, DIM);
			paragraph(g, m, cx + cw / 2, mid + 2, cw - 40, 3, MUTED);
			return;
		}
		grid(g, mx, my, now, top, bottom);
	}

	private record GridShape(int cols, int cardW, int thumbH, int cardH) {}

	/** Cards about 118 wide, but smaller (down to 80) when a short remote would show less than a row and a bit. */
	private GridShape shape(int room) {
		int gap = 8;
		int cols = Math.max(1, (cw + gap) / (118 + gap));
		while ((cw - gap * cols) / (cols + 1) >= 80 && cardH(cols, gap) > room * 0.8) cols++;
		int cardW = (cw - gap * (cols - 1)) / cols, thumbH = cardW * 9 / 16;
		return new GridShape(cols, cardW, thumbH, thumbH + 38);
	}

	private int cardH(int cols, int gap) {
		return (cw - gap * (cols - 1)) / cols * 9 / 16 + 38;
	}

	private void grid(GuiGraphicsExtractor g, int mx, int my, long now, int top, int bottom) {
		GridShape gs = shape(bottom - top);
		int gap = 8, cols = gs.cols(), cardW = gs.cardW(), thumbH = gs.thumbH(), cardH = gs.cardH();
		int rows = (videos.size() + cols - 1) / cols;
		scrollTo(rows * (cardH + gap) - gap, bottom - top);
		float appear = ease(Math.min(1, (now - tabChanged) / 260f));
		g.enableScissor(cx, top, cx + cw, bottom);
		String current = state().videoId;
		// Card text goes on in a second pass, after every picture: 26.4's GUI renderer can otherwise put a later
		// picture's layer over earlier text.
		List<Runnable> words = new ArrayList<>();
		for (int i = 0; i < videos.size(); i++) {
			Video v = videos.get(i);
			int col = i % cols, row = i / cols;
			float delay = Math.min(1, Math.max(0, appear * 1.6f - (row * 0.12f + col * 0.05f)));
			int x = cx + col * (cardW + gap), y = top + row * (cardH + gap) - (int) scroll + (int) ((1 - ease(delay)) * 10);
			if (y > bottom || y + cardH < top) continue;
			boolean hov = in(mx, my, x, y, x + cardW, y + cardH) && my >= top && my < bottom;
			rect(g, x, y, x + cardW, y + cardH, 5, hov ? CARD_HOVER : CARD);
			var thumb = Thumbs.get(v.id());
			if (thumb != null) g.blit(GuiPipeline.TEXTURED, thumb, x, y, 0, 0, cardW, thumbH, 320, 180, 320, 180, hov ? 0xFFFFFFFF : 0xFFE2E2E2);
			else {
				g.fill(x, y + 2, x + cardW, y + thumbH, SKELETON);
				g.fill(x + 2, y, x + cardW - 2, y + 2, SKELETON);
				Icons.PLAY.draw(g, x + cardW / 2 - 6, y + thumbH / 2 - 6, 12, DIM);
			}
			if (v.duration() > 0) {
				String d = Time.format(v.duration());
				int dw = font.width(d);
				rect(g, x + cardW - dw - 8, y + thumbH - 13, x + cardW - 3, y + thumbH - 3, 3, 0xD8000000);
				words.add(() -> g.text(font, d, x + cardW - dw - 5, y + thumbH - 12, TEXT, false));
			}
			if (v.id().equals(current)) {
				g.fill(x, y + 2, x + 2, y + thumbH, GOLD);
				String badge = cardW >= 100 ? "NOW PLAYING" : "PLAYING";
				int bw = font.width(badge) + 6;
				rect(g, x + 5, y + 4, x + 5 + bw, y + 14, 3, 0xF0F5B841);
				words.add(() -> g.text(font, badge, x + 8, y + 5, INK, false));
			}
			words.add(() -> {
				List<String> tl = lines(v.title(), cardW - 10, 2);
				for (int l = 0; l < tl.size(); l++) g.text(font, tl.get(l), x + 5, y + thumbH + 5 + l * 10, hov ? TEXT : 0xFFE4E4EA, false);
				g.text(font, cut(v.channel(), cardW - 10), x + 5, y + thumbH + 26, MUTED, false);
			});
			if (hov) {
				outline(g, x, y, x + cardW, y + cardH, 5, 0x90F5B841);
				int qx = x + cardW - 19, qy = y + 4;
				boolean qh = in(mx, my, qx, qy, qx + 15, qy + 15);
				rect(g, qx, qy, qx + 15, qy + 15, 4, qh ? 0xF8F5B841 : 0xD8000000);
				Icons.PLUS.draw(g, qx + 3, qy + 3, 9, qh ? INK : TEXT);
				if (qh) g.setTooltipForNextFrame(font, Component.literal("Add to the queue"), mx, my);
				else if (lines(v.title(), cardW - 10, 3).size() > 2 || font.width(v.channel()) > cardW - 10)
					g.setTooltipForNextFrame(font, Component.literal(v.title() + (v.channel().isEmpty() ? "" : "  ·  " + v.channel())), mx, my);
				hits.add(new Hit(qx, qy, qx + 15, qy + 15, () -> enqueue(v)));
				hits.add(new Hit(x, Math.max(y, top), x + cardW, Math.min(y + cardH, bottom), () -> playNow(v)));
			}
		}
		words.forEach(Runnable::run);
		g.disableScissor();
		scrollbar(g, top, bottom);
	}

	/** The loading screen: grey cards where the videos will be, with a light sweeping across them. */
	private void skeleton(GuiGraphicsExtractor g, int top, int bottom, long now) {
		GridShape gs = shape(bottom - top);
		int gap = 8;
		g.enableScissor(cx, top, cx + cw, bottom);
		double sweep = ((now - loadStarted) % 1400) / 1400.0; // 0..1 across the whole area
		int bandX = cx - 80 + (int) ((cw + 160) * sweep);
		int rows = Math.max(1, (bottom - top + gap) / (gs.cardH() + gap) + 1);
		for (int r = 0; r < rows; r++) {
			for (int c = 0; c < gs.cols(); c++) {
				int x = cx + c * (gs.cardW() + gap), y = top + r * (gs.cardH() + gap);
				if (y > bottom) continue;
				rect(g, x, y, x + gs.cardW(), y + gs.cardH(), 5, CARD);
				shimmer(g, x, y, x + gs.cardW(), y + gs.thumbH(), bandX);
				shimmer(g, x + 5, y + gs.thumbH() + 6, x + gs.cardW() - 14, y + gs.thumbH() + 12, bandX);
				shimmer(g, x + 5, y + gs.thumbH() + 16, x + gs.cardW() * 2 / 3, y + gs.thumbH() + 22, bandX);
				shimmer(g, x + 5, y + gs.thumbH() + 27, x + gs.cardW() / 2, y + gs.thumbH() + 32, bandX);
			}
		}
		g.disableScissor();
		// what it's loading, in a pill in the middle, with a smooth wheel
		String msg = "Loading " + (tab == Tab.SEARCH ? "results" : tab.label()) + "...";
		String shown = cut(msg, cw - 60);
		int w = font.width(shown) + 34, x = cx + (cw - w) / 2, y = (top + bottom) / 2 - 11;
		rect(g, x, y, x + w, y + 22, 11, 0xF0121217);
		outline(g, x, y, x + w, y + 22, 11, 0x30F5B841);
		spinner(g, x + 13, y + 11, 6, now);
		g.text(font, shown, x + 24, y + 7, SOFT, false);
	}

	private static void shimmer(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int bandX) {
		g.fill(x0, y0, x1, y1, SKELETON);
		// the light: a few strips getting brighter towards the middle of the band
		for (int i = -6; i <= 6; i++) {
			int a = (int) (26 * (1 - Math.abs(i) / 7.0));
			int sx0 = Math.max(x0, bandX + i * 6), sx1 = Math.min(x1, bandX + i * 6 + 6);
			if (sx1 > sx0) g.fill(sx0, y0, sx1, y1, a << 24 | 0xFFFFFF);
		}
	}

	private void queueList(GuiGraphicsExtractor g, int mx, int my, int top, int bottom) {
		ScreenState st = state();
		if (st.queue.isEmpty()) {
			int mid = (top + bottom) / 2;
			Icons.QUEUE.draw(g, cx + cw / 2 - 8, mid - 22, 16, DIM);
			paragraph(g, "The queue is empty. Hover a video and press + to add it.", cx + cw / 2, mid + 2, cw - 40, 3, MUTED);
			return;
		}
		int bw = font.width("Clear") + 16;
		button(g, mx, my, cx + cw - bw, top, bw, "Clear", false, () -> change(s -> s.queue.clear()));
		text(g, st.queue.size() + " up next" + (st.autoplay ? "" : " (autoplay is off)"), cx, top + 5, cw - bw - 8, MUTED);
		int y = top + 22;
		int rowH = 30;
		scrollTo(st.queue.size() * (rowH + 4) - 4, bottom - y);
		g.enableScissor(cx, y, cx + cw, bottom);
		List<Runnable> words = new ArrayList<>(); // text after the pictures, as in grid()
		int i = 0;
		for (Video v : st.queue) {
			int rowY = y + i * (rowH + 4) - (int) scroll;
			int index = i++;
			if (rowY > bottom || rowY + rowH < y) continue;
			boolean hov = in(mx, my, cx, rowY, cx + cw, rowY + rowH) && my >= y && my < bottom;
			rect(g, cx, rowY, cx + cw, rowY + rowH, 5, hov ? CARD_HOVER : CARD);
			var thumb = Thumbs.get(v.id());
			if (thumb != null) g.blit(GuiPipeline.TEXTURED, thumb, cx + 3, rowY + 3, 0, 0, 43, 24, 320, 180, 320, 180, 0xFFFFFFFF);
			else g.fill(cx + 3, rowY + 3, cx + 46, rowY + 27, SKELETON);
			int textX = cx + 66, textW = cw - 66 - 44;
			words.add(() -> {
				String n = (index + 1) + ".";
				g.text(font, n, cx + 51, rowY + 6, MUTED, false);
				g.text(font, cut(v.title(), textW), textX, rowY + 6, TEXT, false);
				g.text(font, cut(v.channel() + (v.duration() > 0 ? "  ·  " + Time.format(v.duration()) : ""), textW), textX, rowY + 17, MUTED, false);
			});
			int bx = cx + cw - 20;
			boolean xh = in(mx, my, bx, rowY + 7, bx + 16, rowY + 23);
			if (xh) rect(g, bx, rowY + 7, bx + 16, rowY + 23, 3, 0xFF2C2C35);
			Icons.CLOSE.draw(g, bx + 4, rowY + 11, 8, xh ? RED : hov ? MUTED : DIM);
			if (xh) g.setTooltipForNextFrame(font, Component.literal("Remove"), mx, my);
			hits.add(new Hit(bx, rowY + 7, bx + 16, rowY + 23, () -> change(s -> { if (index < s.queue.size()) s.queue.remove(index); })));
			int px0 = cx + cw - 38;
			boolean ph0 = in(mx, my, px0, rowY + 7, px0 + 16, rowY + 23);
			if (ph0) rect(g, px0, rowY + 7, px0 + 16, rowY + 23, 3, 0xFF2C2C35);
			Icons.PLAY.draw(g, px0 + 4, rowY + 11, 8, ph0 ? GOLD : hov ? MUTED : DIM);
			if (ph0) g.setTooltipForNextFrame(font, Component.literal("Play now"), mx, my);
			hits.add(new Hit(px0, rowY + 7, px0 + 16, rowY + 23, () -> change(s -> {
				if (index < s.queue.size()) s.play(s.queue.remove(index), 0);
			})));
		}
		words.forEach(Runnable::run);
		g.disableScissor();
		scrollbar(g, y, bottom);
	}

	// ------------------------------------------------------------------ settings

	private void settings(GuiGraphicsExtractor g, int mx, int my, long now) {
		int top = cy, bottom = cy + ch;
		g.enableScissor(cx, top, cx + cw + 6, bottom);
		int y = top - (int) scroll;
		int start = y;

		y = section(g, "Picture quality", "Higher is sharper, lower is smoother.", y);
		int q = Settings.quality();
		String[] ql = new String[Settings.QUALITIES.length];
		for (int i = 0; i < ql.length; i++) ql[i] = Settings.qualityName(Settings.QUALITIES[i]);
		int chosenQ = indexOf(Settings.QUALITIES, q);
		y = pills(g, mx, my, y, ql, chosenQ, i -> {
			TvCommands.setQuality(Settings.QUALITIES[i]);
			say("Quality: " + Settings.qualityName(Settings.QUALITIES[i]));
		});
		y = note(g, q == 0 ? "Auto plays at " + Settings.effectiveQuality() + "p on this monitor. Changes apply straight away." : "Videos play at up to "
				+ Settings.qualityName(q) + " when YouTube has it. Changes apply straight away.", y);

		y = section(g, "Frame rate", "Lower is lighter on your PC.", y + 6);
		int f = Settings.fps();
		String[] fl = new String[Settings.FRAME_RATES.length];
		for (int i = 0; i < fl.length; i++) fl[i] = Settings.FRAME_RATES[i] == 0 ? "Auto" : Settings.FRAME_RATES[i] + " fps";
		y = pills(g, mx, my, y, fl, indexOf(Settings.FRAME_RATES, f), i -> {
			TvCommands.setFps(Settings.FRAME_RATES[i]);
			say("Frame rate: " + fl[i]);
		});
		y = note(g, f == 0 ? "Auto plays at the video's own rate, up to your monitor's." : "Videos play at up to " + f + " frames a second.", y);

		y = section(g, "On this TV", null, y + 6);
		Playback pb = Playbacks.get(anchor);
		String stats = pb == null ? "" : pb.stats();
		y = note(g, stats.isEmpty() ? (pb != null && pb.loading() ? "Loading the video..." : "Nothing playing.") : stats, y);
		var scr = minecraft.level == null ? Optional.<net.stxr.cinema.block.Screen>empty() : Screens.at(minecraft.level, anchor);
		if (scr.isPresent()) y = note(g, "Screen: " + scr.get().w() + " x " + scr.get().h() + " blocks.", y);

		y = section(g, "YouTube account", null, y + 6);
		if (Login.signedIn()) {
			String from = Login.browserName().isEmpty() ? "" : ", using " + Login.how();
			y = note(g, "Signed in" + (Login.account().isEmpty() ? "" : " as " + Login.account()) + from + ".", y);
			int bw = font.width("Sign out") + 18;
			button(g, mx, my, cx, y + 2, bw, "Sign out", false, () -> {
				Login.signOut();
				say("Signed out");
			});
			y += 24;
		} else {
			y = note(g, "Not signed in.", y);
			int bw = font.width("Sign in") + 24;
			button(g, mx, my, cx, y + 2, bw, "Sign in", true, () -> select(Tab.HOME));
			y += 24;
		}
		g.disableScissor();
		scrollTo(y - start, bottom - top);
		scrollbar(g, top, bottom);
	}

	private int section(GuiGraphicsExtractor g, String title, String hint, int y) {
		int tw = font.width(bold(title));
		text(g, bold(cutBold(title, cw)), cx, y, TEXT);
		if (hint != null && tw + 12 + 40 < cw) text(g, hint, cx + tw + 10, y, cw - tw - 10, DIM);
		return y + 14;
	}

	private int note(GuiGraphicsExtractor g, String s, int y) {
		List<String> ls = lines(s, cw, 3);
		for (String l : ls) {
			g.text(font, l, cx, y, MUTED, false);
			y += 10;
		}
		return y + 2;
	}

	private interface Pick {
		void pick(int index);
	}

	/** A row of choices; the chosen one is gold. Wraps onto a second row when they don't fit. */
	private int pills(GuiGraphicsExtractor g, int mx, int my, int y, String[] labels, int chosen, Pick pick) {
		int gap = 4, h = 18;
		int perRow = labels.length;
		while (perRow > 1 && (cw - gap * (perRow - 1)) / perRow < 34) perRow = (perRow + 1) / 2;
		int w = (cw - gap * (perRow - 1)) / perRow;
		for (int i = 0; i < labels.length; i++) {
			int x = cx + (i % perRow) * (w + gap), yy = y + (i / perRow) * (h + gap);
			boolean on = i == chosen, hov = in(mx, my, x, yy, x + w, yy + h);
			rect(g, x, yy, x + w, yy + h, 5, on ? (hov ? GOLD_HOVER : GOLD) : hov ? 0xFF2A2A33 : FIELD);
			if (!on) outline(g, x, yy, x + w, yy + h, 5, 0x14FFFFFF);
			String l = cut(labels[i], w - 6);
			g.text(font, l, x + (w - font.width(l)) / 2, yy + 5, on ? INK : hov ? TEXT : SOFT, false);
			int index = i;
			hits.add(new Hit(x, yy, x + w, yy + h, () -> pick.pick(index)));
		}
		int rows = (labels.length + perRow - 1) / perRow;
		return y + rows * (h + gap) + 2;
	}

	private static int indexOf(int[] all, int v) {
		for (int i = 0; i < all.length; i++) if (all[i] == v) return i;
		return -1;
	}

	// ------------------------------------------------------------------ sign-in and setup

	private void signInPanel(GuiGraphicsExtractor g, int mx, int my, long now) {
		int mid = cx + cw / 2, w = cw - 30;
		String browser = Login.pick();
		List<String> body;
		if (Login.busy()) {
			String b = Login.nice(Login.browserName());
			body = Login.phase() == Login.Phase.CLOSING ? List.of("Closing " + b + " for a moment...", "It reopens with your tabs.")
					: List.of("Checking your " + b + " sign-in...");
		} else if (browser.isEmpty()) {
			body = List.of("Sign in to YouTube in your browser first (Opera GX, Firefox, Edge, Chrome, Brave or Vivaldi).");
		} else {
			body = List.of("Uses the YouTube sign-in from your " + Login.nice(browser) + ".", closeNote(browser));
		}
		List<String> wrapped = new ArrayList<>();
		for (String b : body) wrapped.addAll(lines(b, w, 3));
		String problem = Login.busy() ? "" : Login.problem();
		List<String> problemLines = problem.isEmpty() ? List.of() : lines(problem, w, 4);
		List<String> others = new ArrayList<>(Login.busy() ? List.of() : Login.browsers());
		others.remove(browser);
		int height = 22 + 14 + wrapped.size() * 10 + 10 + 18 + (others.isEmpty() ? 0 : 18) + (problemLines.isEmpty() ? 0 : 6 + problemLines.size() * 10);
		int y = cy + Math.max(0, (ch - height) / 2);
		signInY = y;
		signInTextLines = wrapped.size();
		Icons.USER.draw(g, mid - 9, y, 18, GOLD);
		y += 24;
		center(g, Component.literal("Sign in to YouTube").withStyle(s -> s.withBold(true)), mid, y, TEXT);
		y += 14;
		for (String l : wrapped) {
			center(g, l, mid, y, MUTED);
			y += 10;
		}
		y += 8;
		if (Login.busy()) {
			spinner(g, mid, y + 9, 7, now);
			return;
		}
		int bw = Math.min(cw - 20, 130);
		button(g, mx, my, mid - bw / 2, y, bw, "Sign in", true, () -> startSignIn(null));
		y += 24;
		if (!others.isEmpty()) {
			// the other browsers on this PC, as small links (cut down to what fits)
			String lead = "Or use";
			List<String> fits = new ArrayList<>();
			int total = font.width(lead);
			for (String o : others) {
				int ow = font.width(Login.nice(o)) + 10;
				if (total + ow > w) break;
				total += ow;
				fits.add(o);
			}
			int x = mid - total / 2;
			g.text(font, lead, x, y, DIM, false);
			x += font.width(lead) + 10;
			for (String o : fits) {
				String label = Login.nice(o);
				int lw = font.width(label);
				int yy = y;
				boolean hover = mx >= x && mx < x + lw && my >= yy - 2 && my < yy + 10;
				g.text(font, Component.literal(label).withStyle(st -> st.withUnderlined(hover)), x, y, hover ? TEXT : MUTED, false);
				hits.add(new Hit(x - 2, y - 2, x + lw + 2, y + 10, () -> startSignIn(o)));
				x += lw + 10;
			}
			y += 18;
		}
		if (!problemLines.isEmpty()) {
			y += 2;
			for (String l : problemLines) {
				center(g, l, mid, y, RED);
				y += 10;
			}
		}
	}

	// where the signed-out panel was drawn last, for the in-game test
	private int signInY, signInTextLines;

	// asking the browser whether it's open touches its files: once a second is plenty
	private String noteFor = "";
	private String closeNoteText = "";
	private long noteAt;

	private String closeNote(String browser) {
		long now = System.currentTimeMillis();
		if (!browser.equals(noteFor) || now - noteAt > 1000) {
			noteFor = browser;
			noteAt = now;
			closeNoteText = Login.willClose(browser) ? Login.nice(browser) + " closes for a few seconds and reopens with your tabs." : "Your sign-in stays on this PC.";
		}
		return closeNoteText;
	}

	private void startSignIn(String browser) {
		Login.signIn(browser).thenRun(() -> minecraft.execute(() -> select(tab == Tab.SETTINGS ? Tab.HOME : tab)));
	}

	/** For the in-game test: opens the settings page. */
	public void showSettingsForTests() {
		select(Tab.SETTINGS);
	}

	/** Where the signed-out panel's Sign in button is: its centre's x and y, in GUI pixels. For the in-game test. */
	public int[] signInButtonForTests() {
		return new int[] { cx + cw / 2, signInY + 24 + 14 + signInTextLines * 10 + 8 + 8 };
	}

	private void toolsPanel(GuiGraphicsExtractor g, int mx, int my, long now) {
		int mid = cx + cw / 2, w = cw - 30;
		boolean busy = !Tools.status.isEmpty();
		List<String> body = lines(busy ? Tools.status : "Videos play with three free programs: ffmpeg, yt-dlp and Deno (about 150 MB, from GitHub).", w, 4);
		int y = cy + Math.max(0, (ch - (22 + 14 + body.size() * 10 + 30)) / 2);
		Icons.DOWNLOAD.draw(g, mid - 9, y, 18, GOLD);
		y += 24;
		center(g, Component.literal("One-time setup").withStyle(s -> s.withBold(true)), mid, y, TEXT);
		y += 14;
		for (String l : body) {
			center(g, l, mid, y, MUTED);
			y += 10;
		}
		y += 8;
		if (busy) {
			spinner(g, mid, y + 9, 7, now);
			return;
		}
		int bw = Math.min(cw - 20, 140);
		button(g, mx, my, mid - bw / 2, y, bw, "Download them", true, () -> Tools.allowAndInstall().thenRun(() -> minecraft.execute(() -> select(tab))));
	}

	// ------------------------------------------------------------------ player bar

	private void playerBar(GuiGraphicsExtractor g, int mx, int my, long now) {
		ScreenState st = state();
		int y0 = py + ph - BAR + 1, y1 = py + ph, mid = (y0 + y1) / 2;
		barMid = mid;
		int left = px + 10, right = px + pw - 10;
		Playback pb = Playbacks.get(anchor);
		String toastNow = toastNow(now);
		seekX0 = seekX1 = volX0 = volX1 = -1;
		if (!st.hasVideo()) {
			Icons.TV.draw(g, left, mid - 6, 12, DIM);
			text(g, toastNow != null ? toastNow : "Nothing playing. Pick a video.", left + 18, mid - 4, right - left - 18, toastNow != null ? GOLD : MUTED);
			return;
		}
		boolean loadingVideo = pb != null && pb.loading();
		String problem = pb == null ? null : pb.problem();
		int width = right - left;

		// right to left: autoplay, volume, quality chip
		int x = right;
		x -= 16;
		boolean ah = in(mx, my, x - 2, mid - 9, x + 16, mid + 9);
		if (ah) rect(g, x - 2, mid - 9, x + 16, mid + 9, 3, 0xFF24242C);
		Icons.AUTOPLAY.draw(g, x + 1, mid - 6, 12, st.autoplay ? GOLD : ah ? TEXT : DIM);
		if (ah) g.setTooltipForNextFrame(font, Component.literal("Play the queue by itself: " + (st.autoplay ? "on" : "off")), mx, my);
		hits.add(new Hit(x - 2, mid - 9, x + 16, mid + 9, () -> change(s -> s.autoplay = !s.autoplay)));

		int volW = width >= 420 ? 50 : width >= 300 ? 34 : 0;
		if (volW > 0) {
			x -= 10 + volW;
			volX0 = x;
			volX1 = x + volW;
			int vol = dragVolume ? (int) dragValue : st.volume;
			boolean volh = in(mx, my, volX0 - 2, mid - 6, volX1 + 2, mid + 6) || dragVolume;
			int th = volh ? 4 : 2;
			g.fill(volX0, mid - th / 2, volX1, mid - th / 2 + th, 0xFF2C2C35);
			int vfx = volX0 + (volX1 - volX0) * vol / 100;
			g.fill(volX0, mid - th / 2, vfx, mid - th / 2 + th, SOFT);
			if (volh) {
				circle(g, vfx, mid, 3, 0xFFFFFFFF);
				g.setTooltipForNextFrame(font, Component.literal("Volume " + vol + "%"), mx, my - 6);
			}
		}
		x -= 16;
		boolean muted = st.volume == 0;
		boolean vh = in(mx, my, x - 2, mid - 8, x + 14, mid + 8);
		(muted ? Icons.MUTE : Icons.VOLUME).draw(g, x, mid - 5, 10, vh ? TEXT : MUTED);
		if (vh) g.setTooltipForNextFrame(font, Component.literal(muted ? "Unmute" : "Mute"), mx, my);
		hits.add(new Hit(x - 2, mid - 8, x + 14, mid + 8, () -> {
			int to = muted ? Math.max(10, lastVolume) : 0;
			if (!muted) lastVolume = st.volume;
			change(s -> s.volume = to);
		}));

		if (width >= 360) {
			String chip = Settings.qualityName(Settings.effectiveQuality()) + (Settings.fps() > 0 ? " · " + Settings.fps() : "");
			int cwid = font.width(chip) + 10;
			x -= 8 + cwid;
			boolean qh = in(mx, my, x, mid - 7, x + cwid, mid + 7);
			rect(g, x, mid - 7, x + cwid, mid + 7, 4, qh ? 0xFF2A2A33 : 0xFF1C1C23);
			outline(g, x, mid - 7, x + cwid, mid + 7, 4, qh ? 0x60F5B841 : 0x18FFFFFF);
			g.text(font, chip, x + 5, mid - 3, qh ? TEXT : MUTED, false);
			if (qh) g.setTooltipForNextFrame(font, Component.literal("Quality and frame rate"), mx, my);
			hits.add(new Hit(x, mid - 7, x + cwid, mid + 7, () -> select(Tab.SETTINGS)));
		}
		int rightEdge = x - 10;

		// left: thumbnail, then title and what's happening
		int infoX = left;
		if (width >= 460) {
			var thumb = Thumbs.get(st.videoId);
			if (thumb != null) g.blit(GuiPipeline.TEXTURED, thumb, left, mid - 12, 0, 0, 43, 24, 320, 180, 320, 180, 0xFFFFFFFF);
			else g.fill(left, mid - 12, left + 43, mid + 12, SKELETON);
			infoX = left + 50;
		}
		int infoW = Math.max(50, Math.min(170, (rightEdge - infoX) * 2 / 7));
		String title = st.title.isEmpty() ? (pb != null && !pb.title().isEmpty() ? pb.title() : "Loading...") : st.title;
		String sub = toastNow != null ? toastNow : problem != null ? problem : loadingVideo ? "Loading..." : st.paused ? "Paused" : st.channel;
		int subColor = toastNow != null ? GOLD : problem != null ? RED : loadingVideo ? GOLD : MUTED;
		text(g, title, infoX, mid - 10, infoW, TEXT);
		text(g, sub, infoX, mid + 2, infoW, subColor);
		if (in(mx, my, infoX, mid - 11, infoX + infoW, mid + 11) && (font.width(title) > infoW || font.width(sub) > infoW))
			g.setTooltipForNextFrame(font, Component.literal(title + (sub.isEmpty() ? "" : "  ·  " + sub)), mx, my);

		// transport
		int bx = infoX + infoW + 10;
		int pr = 10;
		boolean ph0 = in(mx, my, bx, mid - pr, bx + pr * 2, mid + pr);
		circle(g, bx + pr, mid, pr, ph0 ? GOLD_HOVER : GOLD);
		(st.paused ? Icons.PLAY : Icons.PAUSE).draw(g, bx + pr - 5 + (st.paused ? 1 : 0), mid - 5, 10, INK);
		if (ph0) g.setTooltipForNextFrame(font, Component.literal(st.paused ? "Play (Space)" : "Pause (Space)"), mx, my);
		hits.add(new Hit(bx, mid - pr, bx + pr * 2, mid + pr, this::togglePause));
		bx += pr * 2 + 5;
		bx = iconButton(g, mx, my, bx, mid, Icons.STOP, "Stop", () -> change(ScreenState::clearVideo));
		bx = iconButton(g, mx, my, bx, mid, Icons.NEXT, st.queue.isEmpty() ? "Next (the queue is empty)" : "Next in the queue", () -> ClientControl.next(anchor, true));

		// seek bar and times, in whatever room is left
		double pos = dragSeek ? dragValue : live(st);
		double dur = duration(st);
		String times = Time.format(pos) + (dur > 0 ? " / " + Time.format(dur) : "");
		int tw = font.width(times);
		int sx0 = bx + 6, sx1 = rightEdge;
		boolean showTimes = sx1 - sx0 - tw - 8 >= 40;
		if (showTimes) sx1 -= tw + 8;
		if (sx1 - sx0 < 20) return;
		seekX0 = sx0;
		seekX1 = sx1;
		boolean sh = (in(mx, my, sx0 - 2, mid - 6, sx1 + 2, mid + 6) || dragSeek) && dur > 0;
		int th = sh ? 4 : 2;
		g.fill(sx0, mid - th / 2, sx1, mid - th / 2 + th, 0xFF2C2C35);
		if (loadingVideo) {
			// loading: a short gold piece running along the bar
			double k = (now % 1100) / 1100.0;
			int len = Math.max(12, (sx1 - sx0) / 4);
			int a = sx0 + (int) ((sx1 - sx0 + len) * k) - len;
			g.fill(Math.max(sx0, a), mid - 1, Math.min(sx1, a + len), mid + 1, GOLD);
		} else if (dur > 0) {
			int fx = sx0 + (int) ((sx1 - sx0) * Math.min(1, pos / dur));
			g.fill(sx0, mid - th / 2, fx, mid - th / 2 + th, GOLD);
			if (sh) circle(g, fx, mid, 4, 0xFFFFFFFF);
			if (sh && !dragSeek && mx >= sx0 && mx <= sx1) {
				double at = (mx - sx0) / (double) (sx1 - sx0) * dur;
				g.setTooltipForNextFrame(font, Component.literal(Time.format(at)), mx, my - 6);
			}
		}
		if (showTimes) g.text(font, times, sx1 + 8, mid - 3, MUTED, false);
	}

	private String toastNow(long now) {
		return toast != null && now - toastAt < 2500 ? toast : null;
	}

	// ------------------------------------------------------------------ text that always fits

	/** The text cut to fit the width, with "..." when it was cut. */
	private String cut(String s, int w) {
		if (s == null) return "";
		if (font.width(s) <= w) return s;
		if (w <= font.width("...")) return "";
		return font.plainSubstrByWidth(s, w - font.width("...")).stripTrailing() + "...";
	}

	private static Component bold(String s) {
		return Component.literal(s).withStyle(st -> st.withBold(true));
	}

	private String cutBold(String s, int w) {
		if (font.width(bold(s)) <= w) return s;
		String t = s;
		while (!t.isEmpty() && font.width(bold(t + "...")) > w) t = t.substring(0, t.length() - 1);
		return t.isEmpty() ? "" : t.stripTrailing() + "...";
	}

	private void text(GuiGraphicsExtractor g, String s, int x, int y, int maxW, int color) {
		g.text(font, cut(s, maxW), x, y, color, false);
	}

	private void text(GuiGraphicsExtractor g, Component s, int x, int y, int color) {
		g.text(font, s, x, y, color, false);
	}

	/** The text wrapped to the width, at most {@code max} lines (the last one cut with "..." if there's more). */
	private List<String> lines(String text, int w, int max) {
		List<String> out = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String word : text.split(" ")) {
			if (font.width(word) > w) word = cut(word, w); // one very long word
			if (!cur.isEmpty() && font.width(cur + " " + word) > w) {
				out.add(cur.toString());
				cur.setLength(0);
			}
			if (!cur.isEmpty()) cur.append(' ');
			cur.append(word);
		}
		if (!cur.isEmpty()) out.add(cur.toString());
		if (out.size() > max) {
			StringBuilder rest = new StringBuilder(out.get(max - 1));
			for (int i = max; i < out.size(); i++) rest.append(' ').append(out.get(i));
			out = new ArrayList<>(out.subList(0, max));
			out.set(max - 1, cut(rest.toString(), w));
		}
		return out;
	}

	private void paragraph(GuiGraphicsExtractor g, String text, int centreX, int y, int w, int max, int color) {
		for (String l : lines(text, w, max)) {
			center(g, l, centreX, y, color);
			y += 10;
		}
	}

	private void center(GuiGraphicsExtractor g, String s, int x, int y, int color) {
		g.text(font, s, x - font.width(s) / 2, y, color, false);
	}

	private void center(GuiGraphicsExtractor g, Component s, int x, int y, int color) {
		g.text(font, s, x - font.width(s) / 2, y, color, false);
	}

	// ------------------------------------------------------------------ small drawing helpers

	private int iconButton(GuiGraphicsExtractor g, int mx, int my, int x, int mid, Icons icon, String tip, Runnable action) {
		boolean h = in(mx, my, x, mid - 9, x + 18, mid + 9);
		if (h) {
			rect(g, x, mid - 9, x + 18, mid + 9, 4, 0xFF24242C);
			g.setTooltipForNextFrame(font, Component.literal(tip), mx, my);
		}
		icon.draw(g, x + 4, mid - 5, 10, h ? TEXT : MUTED);
		hits.add(new Hit(x, mid - 9, x + 18, mid + 9, action));
		return x + 20;
	}

	private void button(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, String label, boolean primary, Runnable action) {
		boolean h = in(mx, my, x, y, x + w, y + 18);
		int bg = primary ? (h ? GOLD_HOVER : GOLD) : (h ? 0xFF2C2C35 : 0xFF212129);
		rect(g, x, y, x + w, y + 18, 5, bg);
		if (!primary) outline(g, x, y, x + w, y + 18, 5, 0x14FFFFFF);
		String l = cut(label, w - 8);
		g.text(font, l, x + (w - font.width(l)) / 2, y + 5, primary ? INK : TEXT, false);
		hits.add(new Hit(x, y, x + w, y + 18, action));
	}

	/** Buttons side by side, sized to their words, centred on {@code centreX}. */
	private void buttons(GuiGraphicsExtractor g, int mx, int my, int centreX, int y, String[] labels, boolean[] primary, Runnable[] actions) {
		int[] w = new int[labels.length];
		int total = 0;
		for (int i = 0; i < labels.length; i++) total += (w[i] = Math.min(font.width(labels[i]) + 20, (cw - 20) / labels.length)) + (i > 0 ? 6 : 0);
		int x = centreX - total / 2;
		for (int i = 0; i < labels.length; i++) {
			button(g, mx, my, x, y, w[i], labels[i], primary[i], actions[i]);
			x += w[i] + 6;
		}
	}

	/** A wheel that turns smoothly: short dashes round a circle, brightest at the head, drawn turned by the pose. */
	private static void spinner(GuiGraphicsExtractor g, int x, int y, int r, long now) {
		var pose = g.pose();
		double turn = (System.nanoTime() / 1e9 * 1.15) % 1.0;
		int parts = 24;
		for (int i = 0; i < parts; i++) {
			float k = i / (float) parts;
			if (k > 0.78f) continue; // the gap
			int alpha = (int) (255 * Math.pow(1 - k / 0.78f, 1.4));
			if (alpha < 12) continue;
			pose.pushMatrix();
			pose.translate(x, y);
			pose.rotate((float) ((turn - k * 0.78) * Math.PI * 2));
			g.fill(-1, -r, 1, -r + 3, alpha << 24 | 0xF5B841);
			pose.popMatrix();
		}
	}

	/** A rectangle with rounded corners (radius up to 7). */
	private static void rect(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int r, int c) {
		r = Math.max(0, Math.min(r, Math.min((x1 - x0) / 2, (y1 - y0) / 2)));
		if (r <= 1) {
			g.fill(x0 + r, y0, x1 - r, y1, c);
			if (r == 1) {
				g.fill(x0, y0 + 1, x0 + 1, y1 - 1, c);
				g.fill(x1 - 1, y0 + 1, x1, y1 - 1, c);
			}
			return;
		}
		g.fill(x0, y0 + r, x1, y1 - r, c);
		for (int i = 0; i < r; i++) {
			int in = r - (int) Math.round(Math.sqrt(r * r - (r - i - 0.5) * (r - i - 0.5)));
			g.fill(x0 + in, y0 + i, x1 - in, y0 + i + 1, c);
			g.fill(x0 + in, y1 - i - 1, x1 - in, y1 - i, c);
		}
	}

	/** A one-pixel outline round {@link #rect}. */
	private static void outline(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int r, int c) {
		r = Math.max(0, Math.min(r, Math.min((x1 - x0) / 2, (y1 - y0) / 2)));
		g.fill(x0 + r, y0, x1 - r, y0 + 1, c);
		g.fill(x0 + r, y1 - 1, x1 - r, y1, c);
		g.fill(x0, y0 + r, x0 + 1, y1 - r, c);
		g.fill(x1 - 1, y0 + r, x1, y1 - r, c);
		int prev = r; // the straight top edge starts r in
		for (int i = 0; i < r; i++) {
			int in = r - (int) Math.round(Math.sqrt(r * r - (r - i - 0.5) * (r - i - 0.5)));
			int to = Math.max(in + 1, prev);
			g.fill(x0 + in, y0 + i, x0 + to, y0 + i + 1, c);
			g.fill(x1 - to, y0 + i, x1 - in, y0 + i + 1, c);
			g.fill(x0 + in, y1 - i - 1, x0 + to, y1 - i, c);
			g.fill(x1 - to, y1 - i - 1, x1 - in, y1 - i, c);
			prev = in;
		}
	}

	private static void circle(GuiGraphicsExtractor g, int cx, int cy, int r, int c) {
		for (int dy = -r; dy <= r; dy++) {
			int dx = (int) Math.round(Math.sqrt(r * r - dy * dy));
			g.fill(cx - dx, cy + dy, cx + dx, cy + dy + 1, c);
		}
	}

	private void scrollTo(int contentHeight, int room) {
		maxScroll = Math.max(0, contentHeight - room);
		scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget));
		scroll += (scrollTarget - scroll) * 0.35;
		if (Math.abs(scrollTarget - scroll) < 0.5) scroll = scrollTarget;
	}

	private void scrollbar(GuiGraphicsExtractor g, int top, int bottom) {
		if (maxScroll <= 0) return;
		int track = bottom - top, knob = Math.max(16, (int) (track * track / (double) (track + maxScroll)));
		int ky = top + (int) ((track - knob) * (scroll / maxScroll));
		rect(g, cx + cw + 3, ky, cx + cw + 6, ky + knob, 1, 0x60FFFFFF);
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

	private boolean handleClick(MouseButtonEvent e, boolean doubleClick) {
		if (e.isLeftMouse()) {
			ScreenState st = state();
			double dur = duration(st);
			if (st.hasVideo() && seekX1 > seekX0 && dur > 0 && in(e.x(), e.y(), seekX0 - 2, barMid - 6, seekX1 + 2, barMid + 6)) {
				dragSeek = true;
				dragValue = Math.max(0, Math.min(1, (e.x() - seekX0) / (seekX1 - seekX0))) * dur;
				return true;
			}
			if (st.hasVideo() && volX1 > volX0 && in(e.x(), e.y(), volX0 - 2, barMid - 6, volX1 + 2, barMid + 6)) {
				dragVolume = true;
				dragValue = Math.round(Math.max(0, Math.min(1, (e.x() - volX0) / (volX1 - volX0))) * 100);
				return true;
			}
			if (!Login.signedIn()) net.stxr.cinema.CinemaMod.LOG.info("Remote click at {}, {} while signed out ({} buttons)", (int) e.x(), (int) e.y(), hits.size());
			for (int i = hits.size() - 1; i >= 0; i--) {
				Hit h = hits.get(i);
				if (h.in(e.x(), e.y())) {
					if (!(tab == Tab.SEARCH && in(e.x(), e.y(), cx, cy, cx + cw, cy + 20))) search.setFocused(false);
					h.action().run();
					return true;
				}
			}
		}
		return super.mouseClicked(e, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		double dur = duration(state());
		if (dragSeek && dur > 0) {
			dragValue = Math.max(0, Math.min(1, (e.x() - seekX0) / (seekX1 - seekX0))) * dur;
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
		if (in(x, y, cx, cy, cx + cw + 8, cy + ch)) {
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
