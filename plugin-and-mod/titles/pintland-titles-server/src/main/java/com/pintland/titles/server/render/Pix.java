package com.pintland.titles.server.render;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Pixel helpers shared by the card renderer. Each one mirrors a function of the same name in the
 * title card editor (tools/editor/title-card-editor.html), including its random numbers, so a card
 * drawn here matches the editor's preview pixel for pixel wherever the fonts rasterise the same.
 */
final class Pix {
    private Pix() {}

    /** Empty margin around every text block, so shadows and effects never clip. */
    static final int M = 14;
    static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    static BufferedImage mk(int w, int h) {
        return new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
    }

    static Graphics2D g(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        return g;
    }

    /** "#RRGGBB" to 0xRRGGBB. */
    static int rgb(String hex) {
        return Integer.parseInt(hex.substring(1, 7), 16);
    }

    static Color color(String hex) {
        return new Color(rgb(hex));
    }

    static Color color(String hex, int alpha) {
        int c = rgb(hex);
        return new Color((c >> 16) & 255, (c >> 8) & 255, c & 255, alpha);
    }

    static String hexOf(double r, double g, double b) {
        return String.format("#%02X%02X%02X", clamp(r), clamp(g), clamp(b));
    }

    private static int clamp(double v) {
        return (int) Math.round(Math.max(0, Math.min(255, v)));
    }

    /** t = 0 gives a, t = 1 gives b. */
    static String mixHex(String a, String b, double t) {
        int x = rgb(a), y = rgb(b);
        double[] A = {(x >> 16) & 255, (x >> 8) & 255, x & 255}, B = {(y >> 16) & 255, (y >> 8) & 255, y & 255};
        return hexOf(A[0] + (B[0] - A[0]) * t, A[1] + (B[1] - A[1]) * t, A[2] + (B[2] - A[2]) * t);
    }

    /** Perceived brightness, 0 (black) to 1 (white). */
    static double lumOf(String hex) {
        int c = rgb(hex);
        return (0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255)) / 255;
    }

    /** A copy of {@code mask} with every visible pixel painted {@code paint}, keeping its alpha. */
    static BufferedImage tint(BufferedImage mask, Paint paint) {
        BufferedImage c = mk(mask.getWidth(), mask.getHeight());
        Graphics2D g = g(c);
        g.drawImage(mask, 0, 0, null);
        g.setComposite(AlphaComposite.SrcIn);
        g.setPaint(paint);
        g.fillRect(0, 0, c.getWidth(), c.getHeight());
        g.dispose();
        return c;
    }

    static BufferedImage tint(BufferedImage mask, String hex) {
        return tint(mask, color(hex));
    }

    /** mulberry32, the editor's seeded random numbers. */
    static final class Rng {
        private int a;

        Rng(long seed) {
            a = (int) seed;
        }

        double next() {
            a += 0x6D2B79F5;
            int t = (a ^ (a >>> 15)) * (1 | a);
            t = (t + ((t ^ (t >>> 7)) * (61 | t))) ^ t;
            return ((t ^ (t >>> 14)) & 0xFFFFFFFFL) / 4294967296.0;
        }
    }

    /** FNV-1a over UTF-16 code units, as the editor's hash(). Returns the unsigned value. */
    static long hash(String s) {
        int h = (int) 2166136261L;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            // JS iterates code points but reads charCodeAt(0): the high surrogate for astral ones
            h ^= cp > 0xFFFF ? Character.highSurrogate(cp) : cp;
            h *= 16777619;
            i += Character.charCount(cp);
        }
        return h & 0xFFFFFFFFL;
    }

    /** Integer hash noise in 0..1 for one grid cell. */
    static double noise(int x, int y, long seed) {
        int h = x * 374761393 + y * 668265263 + (int) seed * 2147483647;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xFFFFFFFFL) / 4294967296.0;
    }

    static int alpha(BufferedImage img, int x, int y) {
        return img.getRGB(x, y) >>> 24;
    }

    /** Pixels with alpha at or above {@code threshold}. */
    static boolean[] solid(BufferedImage m, int threshold) {
        int w = m.getWidth(), h = m.getHeight();
        int[] px = m.getRGB(0, 0, w, h, null, 0, w);
        boolean[] s = new boolean[w * h];
        for (int i = 0; i < s.length; i++) {
            s[i] = (px[i] >>> 24) >= threshold;
        }
        return s;
    }

    /** Grows a pixel set by r in each direction (a square brush, done as two passes). */
    static boolean[] dilate(boolean[] s, int w, int h, int r) {
        boolean[] t = new boolean[s.length], o = new boolean[s.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean v = false;
                for (int k = -r; k <= r && !v; k++) {
                    int xx = x + k;
                    v = xx >= 0 && xx < w && s[y * w + xx];
                }
                t[y * w + x] = v;
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean v = false;
                for (int k = -r; k <= r && !v; k++) {
                    int yy = y + k;
                    v = yy >= 0 && yy < h && t[yy * w + x];
                }
                o[y * w + x] = v;
            }
        }
        return o;
    }

    /** Fills one pixel with a colour at an alpha, blending over what is there (canvas fillRect). */
    static void fill(Graphics2D g, String hex, int x, int y, int w, int h) {
        g.setColor(color(hex));
        g.fillRect(x, y, w, h);
    }

    /** Writes raw ARGB pixels (no blending), like the editor's putImageData layers. */
    static BufferedImage fromPixels(int w, int h, int[] argb) {
        BufferedImage img = mk(w, h);
        img.setRGB(0, 0, w, h, argb, 0, w);
        return img;
    }

    static int argb(String hex, int alpha) {
        return (alpha << 24) | rgb(hex);
    }
}
