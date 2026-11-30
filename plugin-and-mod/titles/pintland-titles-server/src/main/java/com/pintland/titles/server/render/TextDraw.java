package com.pintland.titles.server.render;

import static com.pintland.titles.server.render.Pix.M;

import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Text as pixels: the editor's textMask and textBlock, with their effects. */
final class TextDraw {
    private TextDraw() {}

    /** A drawn piece of the card. img carries an M-pixel margin; w and h are the inner size. */
    static final class Block {
        final BufferedImage img;
        final int w, h;
        int x, y;

        Block(BufferedImage img, int w, int h) {
            this.img = img;
            this.w = w;
            this.h = h;
        }
    }

    /** How to draw one text block. Fields left null are off. */
    static final class Style {
        Font font;
        double size;
        boolean pixel;
        String fill;          // one colour...
        String[] gradient;    // ...or top and bottom
        String shadow;
        int[] shadowOff = {1, 1};
        String outline;
        List<String> fx = List.of();
        Map<String, String> pal = Map.of();
        long seed;
        boolean upper;
        int tracking;
        String overColor;
        int overR = 3;
        double overD = 0.22;
    }

    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    static double advance(Font f, String s) {
        return f.getStringBounds(s, FRC).getWidth();
    }

    /**
     * White text on transparent, cropped to its ink with an M margin. Pixel fonts are thresholded
     * to hard edges so they stay crisp when scaled up.
     */
    static BufferedImage textMask(String text, Font base, double size, boolean upper, int tracking, boolean pixel) {
        if (upper) {
            text = text.toUpperCase();
        }
        Font f = base.deriveFont((float) size);
        int em = (int) Math.ceil(size);
        int w = (int) Math.ceil(advance(f, text) + tracking * text.length()) + em * 4, h = em * 3;
        BufferedImage c = Pix.mk(w, h);
        Graphics2D g = c.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setFont(f);
        g.setColor(Color.WHITE);
        if (tracking != 0) {
            double px = em;
            for (int i = 0; i < text.length(); ) {
                String ch = new String(Character.toChars(text.codePointAt(i)));
                g.drawString(ch, (float) px, em * 2);
                px += advance(f, ch) + tracking;
                i += ch.length();
            }
        } else {
            g.drawString(text, (float) em, em * 2);
        }
        g.dispose();
        int[] a = c.getRGB(0, 0, w, h, null, 0, w);
        if (pixel) {
            for (int i = 0; i < a.length; i++) {
                a[i] = (a[i] >>> 24) >= 110 ? 0xFFFFFFFF : 0;
            }
        }
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int yy = 0; yy < h; yy++) {
            for (int xx = 0; xx < w; xx++) {
                if ((a[yy * w + xx] >>> 24) > 8) {
                    x0 = Math.min(x0, xx); x1 = Math.max(x1, xx); y0 = Math.min(y0, yy); y1 = Math.max(y1, yy);
                }
            }
        }
        if (x1 < 0) {
            x0 = y0 = 0;
            x1 = y1 = 1;
        }
        BufferedImage src = Pix.fromPixels(w, h, a);
        BufferedImage out = Pix.mk(x1 - x0 + 1 + 2 * M, y1 - y0 + 1 + 2 * M);
        Graphics2D o = Pix.g(out);
        o.drawImage(src, M - x0, M - y0, null);
        o.dispose();
        return out;
    }

    static Block textBlock(String text, Style s) {
        BufferedImage m = textMask(text, s.font, s.size, s.upper, s.tracking, s.pixel);
        BufferedImage c = Pix.mk(m.getWidth(), m.getHeight());
        Graphics2D x = Pix.g(c);
        BufferedImage[] burn = null;
        if (s.fx.contains("burn")) {
            burn = burnLayers(m, s.pal.get("edge"), s.pal.get("hi"));
            x.drawImage(burn[1], 0, 0, null);
        }
        if (s.shadow != null) {
            x.drawImage(Pix.tint(m, s.shadow), s.shadowOff[0], s.shadowOff[1], null);
        }
        if (s.outline != null) {
            BufferedImage t = Pix.tint(m, s.outline);
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                x.drawImage(t, d[0], d[1], null);
            }
        }
        String first = s.gradient != null ? s.gradient[0] : s.fill;
        if (s.fx.contains("overspray")) {
            x.drawImage(overspray(m, s.overColor != null ? s.overColor : first, s.overR, s.overD, s.seed == 0 ? 5 : s.seed), 0, 0, null);
        }
        Paint fill = s.gradient != null
                ? new GradientPaint(0, M, Pix.color(s.gradient[0]), 0, m.getHeight() - M, Pix.color(s.gradient[1]))
                : Pix.color(s.fill);
        x.drawImage(Pix.tint(m, fill), 0, 0, null);
        if (s.fx.contains("drips")) {
            x.drawImage(drips(m, s.pal.get("drip"), 5, 9, s.seed == 0 ? 5 : s.seed), 0, 0, null);
        }
        if (s.fx.contains("moss")) {
            x.drawImage(moss(m, s.pal.get("mossTop"), s.pal.get("drip"), s.seed == 0 ? 4 : s.seed), 0, 0, null);
        }
        if (burn != null) {
            x.drawImage(burn[0], 0, 0, null);
        }
        x.dispose();
        return new Block(c, m.getWidth() - 2 * M, m.getHeight() - 2 * M);
    }

    // ---- effects ---------------------------------------------------------------------------

    /** Spray-paint dust in a ring around the letters. */
    static BufferedImage overspray(BufferedImage m, String color, int r, double density, long seed) {
        int w = m.getWidth(), h = m.getHeight();
        boolean[] s = Pix.solid(m, 100), near = Pix.dilate(s, w, h, r);
        Pix.Rng R = new Pix.Rng(seed);
        int[] out = new int[w * h];
        int[] alphas = {120, 170, 220};
        for (int i = 0; i < s.length; i++) {
            if (near[i] && !s[i] && R.next() < density) {
                out[i] = Pix.argb(color, alphas[(int) Math.floor(R.next() * 3)]);
            }
        }
        return Pix.fromPixels(w, h, out);
    }

    /** Top and bottom inked row of every column, ascending by column (the editor's object keys). */
    private static TreeMap<Integer, Integer>[] columnEdges(BufferedImage m) {
        int w = m.getWidth(), h = m.getHeight();
        boolean[] s = Pix.solid(m, 100);
        TreeMap<Integer, Integer> tops = new TreeMap<>(), bots = new TreeMap<>();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                if (s[y * w + x]) {
                    tops.putIfAbsent(x, y);
                    bots.put(x, y);
                }
            }
        }
        @SuppressWarnings("unchecked")
        TreeMap<Integer, Integer>[] r = new TreeMap[] {tops, bots};
        return r;
    }

    static BufferedImage drips(BufferedImage m, String color, int count, int maxLen, long seed) {
        Pix.Rng R = new Pix.Rng(seed);
        TreeMap<Integer, Integer> bots = columnEdges(m)[1];
        BufferedImage c = Pix.mk(m.getWidth(), m.getHeight());
        if (bots.isEmpty()) {
            return c;
        }
        int lowest = Collections_max(bots.values());
        List<Integer> cols = new ArrayList<>();
        bots.forEach((k, v) -> { if (v >= lowest - 3) cols.add(k); });
        for (int i = cols.size() - 1; i > 0; i--) {
            int j = (int) Math.floor(R.next() * (i + 1));
            Integer t = cols.get(i);
            cols.set(i, cols.get(j));
            cols.set(j, t);
        }
        List<Integer> picked = new ArrayList<>();
        for (int k : cols) {
            if (picked.size() >= count) {
                break;
            }
            if (picked.stream().allMatch(p -> Math.abs(p - k) > 6)) {
                picked.add(k);
            }
        }
        Graphics2D x = Pix.g(c);
        x.setColor(Pix.color(color));
        for (int k : picked) {
            int y0 = bots.get(k) + 1, len = 3 + (int) Math.floor(R.next() * (maxLen - 2)), end = Math.min(m.getHeight() - 2, y0 + len);
            x.fillRect(k, y0, 1, end - y0 + 1);
            x.fillRect(k - 1, end, 3, 1);
            x.fillRect(k, end + 1, 1, 1);
        }
        x.dispose();
        return c;
    }

    private static int Collections_max(java.util.Collection<Integer> v) {
        int m = Integer.MIN_VALUE;
        for (int i : v) {
            m = Math.max(m, i);
        }
        return m;
    }

    static BufferedImage moss(BufferedImage m, String top, String drip, long seed) {
        Pix.Rng R = new Pix.Rng(seed);
        TreeMap<Integer, Integer> tops = columnEdges(m)[0];
        BufferedImage c = drips(m, drip, 7, 6, seed);
        Graphics2D x = Pix.g(c);
        Color solid = Pix.color(top), soft = Pix.color(top, Math.round(255 * 0.8f));
        for (Map.Entry<Integer, Integer> e : tops.entrySet()) {
            x.setColor(solid);
            x.fillRect(e.getKey(), e.getValue(), 1, 1);
            if (R.next() < 0.5) {
                x.setColor(soft);
                x.fillRect(e.getKey(), e.getValue() - 1, 1, 1);
            }
        }
        x.dispose();
        return c;
    }

    /** [inner edge glow, lip highlight below and right]: letters burned into wood. */
    static BufferedImage[] burnLayers(BufferedImage m, String edge, String hi) {
        int w = m.getWidth(), h = m.getHeight();
        boolean[] s = Pix.solid(m, 100);
        int[] inner = new int[w * h], lip = new int[w * h];
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                if (s[i] && (!s[i - 1] || !s[i + 1] || !s[i - w] || !s[i + w])) {
                    inner[i] = Pix.argb(edge, 150);
                }
            }
        }
        for (int y = 1; y < h; y++) {
            for (int x = 1; x < w; x++) {
                int i = y * w + x;
                if (!s[i] && s[i - w - 1]) {
                    lip[i] = Pix.argb(hi, 200);
                }
            }
        }
        return new BufferedImage[] {Pix.fromPixels(w, h, inner), Pix.fromPixels(w, h, lip)};
    }
}
