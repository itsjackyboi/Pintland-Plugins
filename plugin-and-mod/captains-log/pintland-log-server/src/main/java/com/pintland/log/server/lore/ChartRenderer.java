package com.pintland.log.server.lore;

import com.pintland.log.server.db.ScrapbookRepository;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * Draws a Concept's route as an old sea chart: sepia land, inked coastlines, hatched water,
 * hill shading, a compass rose, a cartouche with the title, the player's own dotted track (others
 * faint), and labelled stops with an X where someone fell.
 *
 * <p>Pure Java2D over a terrain grid sampled from the real world (the same block data Xaero's map
 * shows), so it is unit tested without a server.
 */
public final class ChartRenderer {

    /** One sampled column of the world. {@code rgb} is the block's map colour. */
    public record Cell(int rgb, int height, boolean water, boolean known) {}

    /** The sampled area: {@code cells[gz][gx]}, each covering {@code stride} blocks. */
    public record Terrain(int minX, int minZ, int stride, Cell[][] cells) {
        int width() {
            return cells.length == 0 ? 0 : cells[0].length;
        }

        int height() {
            return cells.length;
        }
    }

    private static final Color PAPER = new Color(232, 214, 172);
    private static final Color INK = new Color(58, 36, 20);
    private static final Color RED_INK = new Color(140, 30, 20);
    private static final int MARGIN = 28;

    public static byte[] render(Terrain t, List<ScrapbookRepository.Point> points, List<ScrapbookRepository.Stop> stops,
                                String focusPlayer, String title, String subtitle) throws IOException {
        int cw = t.width(), ch = t.height();
        int scale = Math.max(1, 512 / Math.max(cw, ch));
        int w = cw * scale + MARGIN * 2, h = ch * scale + MARGIN * 2 + 24;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(PAPER);
        g.fillRect(0, 0, w, h);
        paperNoise(img, 466);

        int ox = MARGIN, oy = MARGIN + 24;
        // terrain wash
        for (int z = 0; z < ch; z++) {
            for (int x = 0; x < cw; x++) {
                Cell c = t.cells()[z][x];
                if (c == null || !c.known()) {
                    continue;
                }
                int rgb;
                if (c.water()) {
                    rgb = ((x + z * 3) % 6 == 0 && z % 3 == 0) ? 0x8C9A9C : 0xC9CDBE; // pale wash with hatch strokes
                } else {
                    int lum = (((c.rgb() >> 16) & 255) * 299 + ((c.rgb() >> 8) & 255) * 587 + (c.rgb() & 255) * 114) / 1000;
                    int shade = shading(t, x, z);
                    int v = Math.max(0, Math.min(255, 150 + (lum - 128) / 3 + shade));
                    rgb = sepia(v);
                }
                g.setColor(new Color(rgb));
                g.fillRect(ox + x * scale, oy + z * scale, scale, scale);
            }
        }
        // coastlines in ink
        g.setColor(INK);
        for (int z = 0; z < ch; z++) {
            for (int x = 0; x < cw; x++) {
                Cell c = t.cells()[z][x];
                if (c != null && c.known() && !c.water() && touchesWater(t, x, z)) {
                    g.fillRect(ox + x * scale, oy + z * scale, scale, scale);
                }
            }
        }
        // a faint grid every 64 blocks
        g.setColor(new Color(58, 36, 20, 40));
        int gridStep = Math.max(1, 64 / t.stride()) * scale;
        for (int x = ox; x < ox + cw * scale; x += gridStep) {
            g.drawLine(x, oy, x, oy + ch * scale);
        }
        for (int y = oy; y < oy + ch * scale; y += gridStep) {
            g.drawLine(ox, y, ox + cw * scale, y);
        }

        // routes: others faint, the focus player's own bold and dashed
        Map<String, List<ScrapbookRepository.Point>> byPlayer = new LinkedHashMap<>();
        for (ScrapbookRepository.Point p : points) {
            byPlayer.computeIfAbsent(p.player(), k -> new ArrayList<>()).add(p);
        }
        for (var e : byPlayer.entrySet()) {
            boolean mine = e.getKey().equals(focusPlayer);
            if (mine) {
                continue;
            }
            g.setColor(new Color(58, 36, 20, 80));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {2f, 4f}, 0f));
            g.draw(path(t, e.getValue(), ox, oy, scale));
        }
        List<ScrapbookRepository.Point> mine = byPlayer.get(focusPlayer);
        if (mine != null) {
            g.setColor(RED_INK);
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {6f, 4f}, 0f));
            g.draw(path(t, mine, ox, oy, scale));
        }

        // stops and deaths
        g.setStroke(new BasicStroke(2f));
        Font labelFont = new Font(Font.SERIF, Font.ITALIC, 12);
        g.setFont(labelFont);
        for (ScrapbookRepository.Stop s : stops) {
            int[] p = toImage(t, s.x(), s.z(), ox, oy, scale);
            boolean death = "death".equals(s.kind());
            if (death && s.player() != null && !s.player().equals(focusPlayer)) {
                continue; // only my own deaths
            }
            g.setColor(death ? RED_INK : INK);
            g.drawLine(p[0] - 4, p[1] - 4, p[0] + 4, p[1] + 4);
            g.drawLine(p[0] - 4, p[1] + 4, p[0] + 4, p[1] - 4);
            if (!death || s.label() != null) {
                g.drawString(death ? "fell here" : s.label(), p[0] + 7, p[1] + 4);
            }
        }

        compass(g, w - MARGIN - 30, oy + 34);
        // frame and cartouche
        g.setColor(INK);
        g.setStroke(new BasicStroke(2f));
        g.drawRect(ox - 6, oy - 6, cw * scale + 12, ch * scale + 12);
        g.setStroke(new BasicStroke(1f));
        g.drawRect(ox - 9, oy - 9, cw * scale + 18, ch * scale + 18);
        Font titleFont = new Font(Font.SERIF, Font.BOLD | Font.ITALIC, 18);
        g.setFont(titleFont);
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(title);
        int tx = (w - tw) / 2;
        g.setColor(PAPER);
        g.fillRect(tx - 12, 6, tw + 24, 28);
        g.setColor(INK);
        g.drawRect(tx - 12, 6, tw + 24, 28);
        g.drawRect(tx - 9, 9, tw + 18, 22);
        g.drawString(title, tx, 26);
        if (subtitle != null) {
            // Long Pintland dates would run off small charts: shrink the caption until it fits.
            float size = labelFont.getSize2D();
            Font cap = labelFont;
            int room = w - 2 * Math.max(ox - 9, 4);
            while (size > 7f && g.getFontMetrics(cap).stringWidth(subtitle) > room) {
                size -= 0.5f;
                cap = labelFont.deriveFont(size);
            }
            g.setFont(cap);
            g.drawString(subtitle, (w - g.getFontMetrics(cap).stringWidth(subtitle)) / 2, h - 10);
        }
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static Path2D path(Terrain t, List<ScrapbookRepository.Point> pts, int ox, int oy, int scale) {
        Path2D path = new Path2D.Double();
        boolean first = true;
        for (ScrapbookRepository.Point p : pts) {
            int[] xy = toImage(t, p.x(), p.z(), ox, oy, scale);
            if (first) {
                path.moveTo(xy[0], xy[1]);
                first = false;
            } else {
                path.lineTo(xy[0], xy[1]);
            }
        }
        return path;
    }

    static int[] toImage(Terrain t, int x, int z, int ox, int oy, int scale) {
        return new int[] {ox + (x - t.minX()) / t.stride() * scale + scale / 2, oy + (z - t.minZ()) / t.stride() * scale + scale / 2};
    }

    private static int shading(Terrain t, int x, int z) {
        if (x == 0 || z == 0) {
            return 0;
        }
        Cell c = t.cells()[z][x], nw = t.cells()[z - 1][x - 1];
        if (c == null || nw == null || !nw.known()) {
            return 0;
        }
        int d = c.height() - nw.height();
        int s = Math.max(-40, Math.min(40, d * 8));
        // steep slopes get hatched a little darker in a pattern
        if (Math.abs(d) >= 3 && (x + z) % 3 == 0) {
            s -= 25;
        }
        return s;
    }

    private static boolean touchesWater(Terrain t, int x, int z) {
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = x + d[0], nz = z + d[1];
            if (nz >= 0 && nz < t.height() && nx >= 0 && nx < t.width()) {
                Cell n = t.cells()[nz][nx];
                if (n != null && n.known() && n.water()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int sepia(int v) {
        int r = Math.min(255, v + 18), g = Math.min(255, v + 2), b = Math.max(0, v - 30);
        return (r << 16) | (g << 8) | b;
    }

    private static void paperNoise(BufferedImage img, long seed) {
        Random r = new Random(seed);
        for (int i = 0; i < img.getWidth() * img.getHeight() / 9; i++) {
            int x = r.nextInt(img.getWidth()), y = r.nextInt(img.getHeight());
            int c = img.getRGB(x, y);
            int d = r.nextInt(14) - 7;
            int red = Math.max(0, Math.min(255, ((c >> 16) & 255) + d));
            int gr = Math.max(0, Math.min(255, ((c >> 8) & 255) + d));
            int bl = Math.max(0, Math.min(255, (c & 255) + d));
            img.setRGB(x, y, (red << 16) | (gr << 8) | bl);
        }
    }

    private static void compass(Graphics2D g, int cx, int cy) {
        g.setColor(INK);
        g.setStroke(new BasicStroke(1.2f));
        int r = 22;
        g.drawOval(cx - r, cy - r, r * 2, r * 2);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            int len = i % 2 == 0 ? r + 6 : r - 6;
            Path2D star = new Path2D.Double();
            star.moveTo(cx + Math.sin(a) * len, cy - Math.cos(a) * len);
            star.lineTo(cx + Math.sin(a + 0.25) * 5, cy - Math.cos(a + 0.25) * 5);
            star.lineTo(cx, cy);
            star.lineTo(cx + Math.sin(a - 0.25) * 5, cy - Math.cos(a - 0.25) * 5);
            star.closePath();
            if (i % 2 == 0) {
                g.fill(star);
            } else {
                g.draw(star);
            }
        }
        g.setFont(new Font(Font.SERIF, Font.BOLD, 11));
        g.drawString("N", cx - 4, cy - r - 8);
    }
}
