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
import java.awt.geom.Arc2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** What a screen shows while a video loads, or when something is wrong: title, status, spinner and progress. */
final class Card {
	private static final Color BACK = new Color(10, 8, 9);
	private static final Color GOLD = new Color(245, 184, 65);
	private static final Color EMBER = new Color(232, 93, 63);
	private static final Color RED = new Color(239, 68, 68);

	private Card() {}

	static BufferedImage paint(int w, int h, String title, String status, double progress, String error, long ms) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setColor(BACK);
		g.fillRect(0, 0, w, h);
		double t = ms / 1000.0;
		// a warm glow drifting behind everything, like light through a curtain
		float gx = (float) (w * (0.5 + 0.16 * Math.sin(t * 0.4))), gy = (float) (h * (0.42 + 0.08 * Math.cos(t * 0.3)));
		g.setPaint(new RadialGradientPaint(gx, gy, Math.max(w, h) * 0.6f, new float[] { 0f, 1f },
				new Color[] { error != null ? new Color(130, 20, 30, 150) : new Color(170, 90, 30, 120), new Color(10, 8, 9, 0) }));
		g.fillRect(0, 0, w, h);
		int u = Math.max(1, Math.min(w, h * 16 / 9) / 64);
		int cx = w / 2, ring = (int) (Math.min(h, w * 9 / 16.0) * 0.12), cy = (int) (h * 0.36);

		if (error == null) {
			g.setStroke(new BasicStroke(Math.max(2, ring / 6f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.setColor(new Color(255, 255, 255, 24));
			g.drawOval(cx - ring, cy - ring, ring * 2, ring * 2);
			double start = (t * 300) % 360, sweep = 70 + 50 * Math.sin(t * 2.2);
			g.setPaint(new GradientPaint(cx - ring, cy, GOLD, cx + ring, cy, EMBER));
			g.draw(new Arc2D.Double(cx - ring, cy - ring, ring * 2.0, ring * 2.0, -start, -sweep, Arc2D.OPEN));
			if (progress > 0) {
				String pct = Math.round(progress * 100) + "%";
				g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(8, ring * 2 / 3)));
				FontMetrics m = g.getFontMetrics();
				g.setColor(Color.WHITE);
				g.drawString(pct, cx - m.stringWidth(pct) / 2, cy + m.getAscent() / 2 - m.getDescent() / 2);
			}
		} else {
			g.setColor(RED);
			g.setStroke(new BasicStroke(Math.max(2, ring / 7f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			java.awt.geom.Path2D tri = new java.awt.geom.Path2D.Double();
			tri.moveTo(cx, cy - ring);
			tri.lineTo(cx + ring * 1.1, cy + ring * 0.85);
			tri.lineTo(cx - ring * 1.1, cy + ring * 0.85);
			tri.closePath();
			g.draw(tri);
			g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(8, ring)));
			FontMetrics m = g.getFontMetrics();
			g.drawString("!", cx - m.stringWidth("!") / 2, (int) (cy + ring * 0.6));
		}

		int size = Math.max(10, (int) (Math.min(h, w * 9 / 16.0) / 14));
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, size));
		String head = title == null || title.isBlank() ? "Loading video" : title;
		while (head.length() > 4 && g.getFontMetrics().stringWidth(head) > w * 0.86) head = head.substring(0, head.length() - 4) + "...";
		FontMetrics bm = g.getFontMetrics();
		int y = cy + ring + u * 4 + bm.getAscent();
		g.setColor(Color.WHITE);
		g.drawString(head, (w - bm.stringWidth(head)) / 2, y);

		g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(9, size * 3 / 5)));
		FontMetrics sm = g.getFontMetrics();
		String line = error != null ? error : status == null ? "" : status;
		y += sm.getHeight() + u;
		g.setColor(error != null ? new Color(252, 165, 165) : new Color(253, 224, 171));
		for (String part : wrap(line, sm, (int) (w * 0.82))) {
			g.drawString(part, (w - sm.stringWidth(part)) / 2, y);
			y += sm.getHeight();
		}

		if (error == null && progress > 0) {
			int bw = (int) (w * 0.42), bh = Math.max(3, u), bx = (w - bw) / 2, by = y + u * 2;
			g.setColor(new Color(255, 255, 255, 30));
			g.fillRoundRect(bx, by, bw, bh, bh, bh);
			g.setPaint(new GradientPaint(bx, by, GOLD, bx + bw, by, EMBER));
			g.fillRoundRect(bx, by, (int) Math.max(bh, bw * Math.min(1, progress)), bh, bh, bh);
		}

		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(8, size / 2)));
		g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
		g.setColor(GOLD);
		String brand = "THE CINEMA MOD";
		g.drawString(brand, (w - g.getFontMetrics().stringWidth(brand)) / 2, h - u * 4);
		g.dispose();
		return img;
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
		return out.size() > 3 ? out.subList(0, 3) : out;
	}
}
