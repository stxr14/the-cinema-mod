package net.stxr.cinema.client.play;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * What a screen shows while a video loads, or when something is wrong: the video's thumbnail, blurred and dimmed,
 * behind a dark disc, with the title, channel and status under it. The spinning wheel round the disc isn't painted
 * here: {@link ScreenRenderer} draws it every frame (see {@link #wheel}), so it turns smoothly.
 */
final class Card {
	static final Color DISC = new Color(14, 13, 17);
	private static final Color GOLD = new Color(245, 184, 65);
	private static final Color EMBER = new Color(232, 93, 63);
	private static final Color RED = new Color(239, 68, 68);

	private Card() {}

	/** The wheel's centre x, centre y and outer radius, in pixels of a card w x h. */
	static float[] wheel(int w, int h) {
float r = Math.min(h, w * 9f / 16) * 0.12f;
		return new float[] { w / 2f, h * 0.38f, r };
	}

	static BufferedImage paint(int w, int h, String title, String channel, String status, double progress, String error, BufferedImage thumb) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

		// Backdrop: the thumbnail, blurred (shrunk to a few pixels, then stretched back) and dimmed. No thumbnail yet: a
		// deep plum gradient.
		if (thumb != null) {
			BufferedImage small = new BufferedImage(32, 18, BufferedImage.TYPE_INT_RGB);
			Graphics2D sg = small.createGraphics();
			sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			sg.drawImage(thumb, 0, 0, 32, 18, null);
			sg.dispose();
			BufferedImage tiny = new BufferedImage(12, 7, BufferedImage.TYPE_INT_RGB);
			Graphics2D tg = tiny.createGraphics();
			tg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			tg.drawImage(small, 0, 0, 12, 7, null);
			tg.dispose();
			int cw = Math.max(w, h * 16 / 9), chh = cw * 9 / 16;
			g.drawImage(tiny, (w - cw) / 2, (h - chh) / 2, cw, chh, null);
			g.setColor(new Color(6, 5, 8, 175));
			g.fillRect(0, 0, w, h);
		} else {
			g.setPaint(new GradientPaint(0, 0, new Color(28, 20, 30), 0, h, new Color(8, 7, 10)));
			g.fillRect(0, 0, w, h);
		}
		// darker towards the edges, and towards the bottom where the words are
		g.setPaint(new RadialGradientPaint(w / 2f, h * 0.42f, Math.max(w, h) * 0.75f, new float[] { 0f, 1f },
				new Color[] { new Color(0, 0, 0, 0), new Color(0, 0, 0, 200) }));
		g.fillRect(0, 0, w, h);
		g.setPaint(new GradientPaint(0, h * 0.55f, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 150)));
		g.fillRect(0, 0, w, h);

		float[] wh = wheel(w, h);
		float cx = wh[0], cy = wh[1], r = wh[2];
		int u = Math.max(1, Math.round(r / 12));

		// the disc the wheel turns round, with a soft glow behind it
		Color glow = error != null ? new Color(220, 50, 60) : GOLD;
		float gr = r * 2.6f;
		g.setPaint(new RadialGradientPaint(cx, cy, gr, new float[] { 0f, 0.45f, 1f },
				new Color[] { new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), 70), new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), 22),
						new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), 0) }));
		g.fill(new Ellipse2D.Float(cx - gr, cy - gr, gr * 2, gr * 2));
		float dr = r * 1.18f;
		g.setColor(DISC);
		g.fill(new Ellipse2D.Float(cx - dr, cy - dr, dr * 2, dr * 2));
		g.setColor(new Color(255, 255, 255, 22));
		g.setStroke(new BasicStroke(Math.max(1, r / 30f)));
		g.draw(new Ellipse2D.Float(cx - dr, cy - dr, dr * 2, dr * 2));

		if (error != null) {
			g.setColor(RED);
			g.setStroke(new BasicStroke(r * 0.17f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			float ir = r * 0.91f;
			g.draw(new Ellipse2D.Float(cx - ir, cy - ir, ir * 2, ir * 2));
			g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(8, Math.round(r * 1.05f))));
			FontMetrics m = g.getFontMetrics();
			g.drawString("!", cx - m.stringWidth("!") / 2f, cy + m.getAscent() * 0.36f);
		} else if (progress > 0) {
			String pct = Math.round(progress * 100) + "%";
			g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(8, Math.round(r * 0.42f))));
			FontMetrics m = g.getFontMetrics();
			g.setColor(Color.WHITE);
			g.drawString(pct, cx - m.stringWidth(pct) / 2f, cy + m.getAscent() * 0.36f);
		} else {
			// a small play triangle in the middle of the wheel
			float t = r * 0.34f;
			java.awt.geom.Path2D tri = new java.awt.geom.Path2D.Float();
			tri.moveTo(cx - t * 0.62f, cy - t);
			tri.lineTo(cx + t * 0.95f, cy);
			tri.lineTo(cx - t * 0.62f, cy + t);
			tri.closePath();
			g.setColor(new Color(255, 255, 255, 215));
			g.fill(tri);
		}

		// title, channel and what's happening
int size = Math.max(10, Math.round(Math.min(h, w * 9 / 16f) / 11));
		int maxW = (int) (w * 0.84);
		int y = Math.round(cy + dr + u * 9);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, size));
		FontMetrics bm = g.getFontMetrics();
		String head = fit(title == null || title.isBlank() ? "Loading video" : title, bm, maxW);
		y += bm.getAscent();
		g.setColor(Color.WHITE);
		g.drawString(head, (w - bm.stringWidth(head)) / 2, y);

		g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(9, size * 3 / 5)));
		FontMetrics sm = g.getFontMetrics();
		if (channel != null && !channel.isBlank()) {
			String c = fit(channel, sm, maxW);
			y += sm.getHeight();
			g.setColor(new Color(255, 255, 255, 150));
			g.drawString(c, (w - sm.stringWidth(c)) / 2, y);
		}

		String line = error != null ? error : status == null ? "" : status;
		if (!line.isEmpty()) {
			y += sm.getHeight() + u * 3;
			// the status sits in a pill, the error in plain red words (they can run to a few lines)
			if (error == null) {
				String s = fit(line, sm, maxW - u * 12);
				int pw = sm.stringWidth(s) + u * 12, ph = sm.getHeight() + u * 3;
				int px = (w - pw) / 2, py = y - sm.getAscent() - u * 2;
				g.setColor(new Color(255, 255, 255, 20));
				g.fill(new RoundRectangle2D.Float(px, py, pw, ph, ph, ph));
				g.setColor(new Color(253, 224, 171));
				g.drawString(s, (w - sm.stringWidth(s)) / 2, y);
				y += u * 2;
			} else {
				g.setColor(new Color(252, 165, 165));
				for (String part : wrap(line, sm, maxW)) {
					g.drawString(part, (w - sm.stringWidth(part)) / 2, y);
					y += sm.getHeight();
				}
			}
		}

		if (error == null && progress > 0) {
			int bw = (int) (w * 0.36), bh = Math.max(3, u * 2), bx = (w - bw) / 2, by = y + u * 5;
			g.setColor(new Color(255, 255, 255, 30));
			g.fill(new RoundRectangle2D.Float(bx, by, bw, bh, bh, bh));
			g.setPaint(new GradientPaint(bx, by, GOLD, bx + bw, by, EMBER));
			g.fill(new RoundRectangle2D.Float(bx, by, (float) Math.max(bh, bw * Math.min(1, progress)), bh, bh, bh));
		}

		// the brand, small, bottom left
		int bs = Math.max(8, size * 2 / 5);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, bs).deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING, 0.16f)));
		g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f));
		g.setColor(GOLD);
		int m = u * 10;
		g.fill(new Ellipse2D.Float(m, h - m - bs * 0.72f, bs * 0.62f, bs * 0.62f));
		g.drawString("THE CINEMA MOD", m + bs, h - m);
		g.dispose();
		return img;
	}

	private static String fit(String s, FontMetrics m, int width) {
		if (m.stringWidth(s) <= width) return s;
		String cut = s;
		while (cut.length() > 1 && m.stringWidth(cut + "...") > width) cut = cut.substring(0, cut.length() - 1);
		return cut.stripTrailing() + "...";
	}

	private static List<String> wrap(String text, FontMetrics m, int width) {
		List<String> out = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String word : text.split(" ")) {
			if (cur.length() > 0 && m.stringWidth(cur + " " + word) > width) {
				out.add(cur.toString());
				cur.setLength(0);
			}
			if (cur.length() > 0) cur.append(' ');
			cur.append(word);
		}
		if (cur.length() > 0) out.add(cur.toString());
		if (out.size() > 3) {
			out = new ArrayList<>(out.subList(0, 3));
			out.set(2, fit(out.get(2) + " ...", m, width));
		}
		return out;
	}
}
