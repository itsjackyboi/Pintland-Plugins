package com.pintland.titles.server.render;

import static com.pintland.titles.server.render.Pix.M;

import com.pintland.titles.server.render.LookLibrary.FontDef;
import com.pintland.titles.server.render.TextDraw.Block;
import com.pintland.titles.server.render.TextDraw.Style;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.Set;

/**
 * The four ways to set a town's name beyond plain type, ported from the editor: carved from the
 * town's blocks, an atlas map label, a pixel wordmark and a welcome plaque.
 */
final class Lettering {
    private Lettering() {}

    static final Set<String> STYLES = Set.of("classic", "carved", "atlas", "wordmark", "plaque");

    static double snap(double size, FontDef font) {
        return font.step() != null ? Math.max(font.step(), Math.round(size / font.step()) * font.step()) : Math.round(size);
    }

    /** Material colour at one grid cell: the block textures, reduced to their pattern. */
    static String matColor(Map<String, String> mat, int x, int y, long seed) {
        double n = Pix.noise(x, y, seed);
        String grain = mat.getOrDefault("grain", "speckle");
        switch (grain) {
            case "wood": {
                int band = (y + (int) Math.floor(Math.sin(x * 0.35 + seed) * 1.3)) % 4;
                return band == 0 ? mat.get("dark") : n > 0.93 ? mat.get("light") : mat.get("base");
            }
            case "brick": {
                int row = (int) Math.floor(y / 4.0);
                boolean mortar = y % 4 == 3 || (x + (row % 2) * 4) % 8 == 7;
                return mortar ? mat.get("dark") : n > 0.85 ? mat.get("light") : mat.get("base");
            }
            case "stone": {
                double m = Pix.noise((int) Math.floor(x / 3.0), (int) Math.floor(y / 3.0), seed + 7);
                return m < 0.18 ? mat.get("dark") : m > 0.86 ? mat.get("light") : n < 0.08 ? mat.get("dark") : mat.get("base");
            }
            case "lacquer":
                return n > 0.97 ? mat.get("light") : mat.get("base");
            default:
                return n < 0.16 ? mat.get("dark") : n > 0.84 ? mat.get("light") : mat.get("base");
        }
    }

    /** Text as a grid of solid cells, with {@code pad} empty cells around it. */
    record Grid(boolean[] s, int w, int h) {
        boolean at(int x, int y) {
            return x >= 0 && y >= 0 && x < w && y < h && s[y * w + x];
        }
    }

    static Grid gridText(String text, Font font, double size, boolean upper, int tracking, int pad) {
        BufferedImage m = TextDraw.textMask(text, font, size, upper, tracking, true);
        int iw = m.getWidth() - 2 * M, ih = m.getHeight() - 2 * M, w = iw + pad * 2, h = ih + pad * 2;
        boolean[] s = new boolean[w * h];
        for (int y = 0; y < ih; y++) {
            for (int x = 0; x < iw; x++) {
                s[(y + pad) * w + x + pad] = Pix.alpha(m, M + x, M + y) >= 128;
            }
        }
        return new Grid(s, w, h);
    }

    // ---- carved -----------------------------------------------------------------------------

    static Block carved(String text, Font awt, FontDef font, Map<String, String> mat, long seed) {
        // keep the font's own case: blackletter and script turn to noise in all capitals
        int cell = 2;
        Grid g = gridText(text, awt, snap(font.name() / cell, font), false, 1, 2);
        int W = g.w() * cell, H = g.h() * cell;
        BufferedImage c = Pix.mk(W + 2 * M, H + 2 * M);
        Graphics2D x = Pix.g(c);
        x.setColor(new java.awt.Color(0, 0, 0, Math.round(255 * 0.55f)));
        for (int yy = 0; yy < g.h(); yy++) {
            for (int xx = 0; xx < g.w(); xx++) {
                if (g.at(xx, yy)) {
                    x.fillRect(M + xx * cell + 3, M + yy * cell + 3, cell, cell);
                }
            }
        }
        for (int yy = 0; yy < g.h(); yy++) {
            for (int xx = 0; xx < g.w(); xx++) {
                String col = null;
                if (g.at(xx, yy)) {
                    // moss (where the material has it) grows in tufts on the top faces only, like grass on a block
                    if (!g.at(xx, yy - 1)) {
                        col = mat.get("moss") != null && Pix.noise(xx >> 1, yy, seed + 3) > 0.45 ? mat.get("moss") : mat.get("light");
                    } else if (!g.at(xx - 1, yy)) {
                        col = mat.get("light");
                    } else if (!g.at(xx, yy + 1) || !g.at(xx + 1, yy)) {
                        col = mat.get("dark");
                    } else {
                        col = matColor(mat, xx, yy, seed);
                    }
                } else if (g.at(xx - 1, yy) || g.at(xx + 1, yy) || g.at(xx, yy - 1) || g.at(xx, yy + 1)
                        || g.at(xx - 1, yy - 1) || g.at(xx + 1, yy + 1) || g.at(xx + 1, yy - 1) || g.at(xx - 1, yy + 1)) {
                    col = mat.get("edge");
                }
                if (col != null) {
                    x.setColor(Pix.color(col));
                    x.fillRect(M + xx * cell, M + yy * cell, cell, cell);
                }
            }
        }
        x.dispose();
        return new Block(c, W, H);
    }

    // ---- atlas ------------------------------------------------------------------------------

    private static void compass(Graphics2D x, int cx, int cy, String ink, String shade) {
        String[][] passes = {{shade, "1"}, {ink, "0"}};
        for (String[] p : passes) {
            if (p[0] == null) {
                continue;
            }
            int o = Integer.parseInt(p[1]);
            x.setColor(Pix.color(p[0]));
            x.fillRect(cx - 6 + o, cy + o, 13, 1);
            x.fillRect(cx + o, cy - 6 + o, 1, 13);
            for (int i = 1; i <= 3; i++) {
                x.fillRect(cx - i + o, cy - i + o, 1, 1);
                x.fillRect(cx + i + o, cy - i + o, 1, 1);
                x.fillRect(cx - i + o, cy + i + o, 1, 1);
                x.fillRect(cx + i + o, cy + i + o, 1, 1);
            }
            x.fillRect(cx - 1 + o, cy - 7 + o, 3, 1);
            x.fillRect(cx + o, cy - 8 + o, 1, 1);
        }
    }

    static Block atlas(String text, Font awt, FontDef font, Palette pal) {
        double size = snap(font.name() * 0.6, font);
        String ink = pal.first("rule", "tag", null) != null ? pal.first("rule", "tag", null) : pal.fill0();
        String shade = pal.get("shadow") != null ? pal.get("shadow") : "#101010";
        Style st = pal.fillStyle(new Style());
        st.font = awt;
        st.size = size;
        st.pixel = font.pixel();
        st.shadow = shade;
        st.upper = true;
        st.tracking = Math.max(2, (int) Math.round(size * 0.28));
        Block nb = TextDraw.textBlock(text, st);
        int rule = 30, gap = 10, W = nb.w + 2 * (rule + gap), top = 22, H = top + nb.h + 16;
        BufferedImage c = Pix.mk(W + 2 * M, H + 2 * M);
        Graphics2D x = Pix.g(c);
        compass(x, M + W / 2, M + 8, ink, shade);
        x.drawImage(nb.img, M + rule + gap - M, M + top - M, null);
        int mid = M + top + (int) Math.round(nb.h / 2.0);
        for (Object[] p : new Object[][] {{shade, 1}, {ink, 0}}) {
            int o = (Integer) p[1];
            x.setColor(Pix.color((String) p[0]));
            for (int x0 : new int[] {M, M + W - rule}) {
                x.fillRect(x0 + o, mid - 2 + o, rule, 1);
                x.fillRect(x0 + o, mid + 1 + o, rule, 1);
            }
            x.fillRect(M - 2 + o, mid - 1 + o, 2, 2);
            x.fillRect(M + W + o, mid - 1 + o, 2, 2);
            int by = M + top + nb.h + 10, bw = (int) Math.round(nb.w * 0.5), bx = M + (int) Math.round((W - bw) / 2.0);
            x.fillRect(bx + o, by + o, bw, 1);
            x.fillRect(bx + o, by + 3 + o, bw, 1);
            for (int i = 0; i <= bw; i += 8) {
                x.fillRect(bx + i + o, by + o, 1, 4);
                if ((i / 8) % 2 == 0 && i + 8 <= bw) {
                    x.fillRect(bx + i + o, by + 1 + o, 8, 2);
                }
            }
        }
        x.dispose();
        return new Block(c, W, H);
    }

    // ---- wordmark ---------------------------------------------------------------------------

    static BufferedImage ditherFill(BufferedImage mask, String top, String bot) {
        int w = mask.getWidth(), h = mask.getHeight();
        int[] a = mask.getRGB(0, 0, w, h, null, 0, w), out = new int[w * h];
        int t1 = Pix.rgb(top), t2 = Pix.rgb(bot);
        for (int y = 0; y < h; y++) {
            for (int xx = 0; xx < w; xx++) {
                int i = y * w + xx, al = a[i] >>> 24;
                if (al == 0) {
                    continue;
                }
                double t = (y - M) / (double) Math.max(1, h - 2 * M);
                boolean useBot = t * 16 > Pix.BAYER[(xx % 4) + (y % 4) * 4]; // 1px cells: a fine blend
                out[i] = (al << 24) | (useBot ? t2 : t1);
            }
        }
        return Pix.fromPixels(w, h, out);
    }

    /**
     * The wordmark's colours: a soft blend of two close shades of the town's own colour, so the
     * dither reads as a gradient, not dots. Two-colour palettes already are one. Dark fills get a
     * pale rim so they read on dark backgrounds, like a brand burned into wood.
     */
    static String[] wordmarkColors(Palette pal, Map<String, String> mat) {
        String fill = pal.gradient() != null ? pal.gradient()[1] : pal.get("fill");
        String shade = pal.get("shadow") != null ? pal.get("shadow") : mat.get("edge");
        String accent = pal.first("rule", "tag", null) != null ? pal.first("rule", "tag", null) : mat.get("light");
        String top = pal.gradient() != null ? pal.gradient()[0] : Pix.mixHex(fill, "#FFFFFF", 0.22);
        String rim = Pix.lumOf(fill) < 0.3 ? (pal.first("hi", "tag", null) != null ? pal.first("hi", "tag", null) : mat.get("light")) : null;
        return new String[] {top, fill, rim, shade, accent};
    }

    private static Block piece(String str, Font awt, double size, String[] col) {
        BufferedImage m = TextDraw.textMask(str, awt, size, false, 0, true);
        BufferedImage c = Pix.mk(m.getWidth(), m.getHeight());
        Graphics2D x = Pix.g(c);
        x.drawImage(Pix.tint(m, col[3]), 2, 2, null);
        if (col[2] != null) {
            BufferedImage t = Pix.tint(m, col[2]);
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                x.drawImage(t, d[0], d[1], null);
            }
        }
        x.drawImage(ditherFill(m, col[0], col[1]), 0, 0, null);
        x.dispose();
        return new Block(c, m.getWidth() - 2 * M, m.getHeight() - 2 * M);
    }

    static Block wordmark(String text, Font awt, FontDef font, Palette pal, Map<String, String> mat) {
        String[] col = wordmarkColors(pal, mat);
        int firstLen = Character.charCount(text.codePointAt(0));
        Block ini = piece(text.substring(0, firstLen), awt, snap(font.name() * 1.25, font), col);
        Block rest = text.length() > firstLen ? piece(text.substring(firstLen), awt, snap(font.name() * 0.82, font), col) : null;
        int restW = rest != null ? rest.w : 0, gap = 3, W = ini.w + gap + restW + 4, swash = 7;
        int H = Math.max(ini.h, (rest != null ? rest.h : 0) + swash + 4);
        BufferedImage c = Pix.mk(W + 2 * M, H + 2 * M);
        Graphics2D x = Pix.g(c);
        x.drawImage(ini.img, 0, H - ini.h, null);
        if (rest != null) {
            int ry = M + H - swash - 4 - rest.h;
            x.drawImage(rest.img, M + ini.w + gap - M, ry - M, null);
            int sy = ry + rest.h + 4, sx = M + ini.w - 2, sw = restW + 6;
            for (Object[] p : new Object[][] {{col[3], 1}, {col[4], 0}}) {
                int o = (Integer) p[1];
                x.setColor(Pix.color((String) p[0]));
                x.fillRect(sx + o, sy + o, sw, 2);
                x.fillRect(sx + sw + o, sy - 1 + o, 3, 4);
                x.fillRect(sx + sw + 3 + o, sy + o, 2, 2);
            }
        }
        x.dispose();
        return new Block(c, W, H);
    }

    // ---- plaque -----------------------------------------------------------------------------

    static Block plaque(String text, Font awt, FontDef font, Map<String, String> plq, BufferedImage em, long seed) {
        Style st = new Style();
        st.font = awt;
        st.size = snap(font.name() * 0.85, font);
        st.pixel = font.pixel();
        st.fill = plq.get("ink");
        st.shadow = plq.get("edge");
        Block nb = TextDraw.textBlock(text, st);
        int padX = 24, padY = 13, PW = nb.w + 2 * padX, PH = nb.h + 2 * padY;
        // small emblems are doubled (whole-pixel scale keeps them crisp); large ones are capped
        int emH = em == null ? 0 : em.getHeight() <= 16 ? em.getHeight() * 2 : Math.min(32, em.getHeight());
        int emOver = (int) Math.round(emH * 0.6), W = PW, H = PH + emOver;
        BufferedImage c = Pix.mk(W + 2 * M, H + 2 * M);
        Graphics2D x = Pix.g(c);
        int ox = M, oy = M + emOver;
        for (int yy = 0; yy < PH; yy++) {
            for (int xx = 0; xx < PW; xx++) {
                int cx = Math.min(xx, PW - 1 - xx), cy = Math.min(yy, PH - 1 - yy);
                if (cx < 2 && cy < 2 && cx + cy < 2) {
                    continue; // notched corners
                }
                String col;
                if (cx == 0 || cy == 0 || (cx < 2 && cy < 2)) col = plq.get("edge");
                else if (yy <= 2 || xx <= 2) col = (yy <= 2 && xx >= PW - 3) || (xx <= 2 && yy >= PH - 3) ? plq.get("base") : plq.get("light");
                else if (yy >= PH - 3 || xx >= PW - 3) col = plq.get("dark");
                else if ((cx == 5 || cy == 5) && cx >= 5 && cy >= 5) col = plq.get("dark");
                else if ((cx == 6 || cy == 6) && cx >= 6 && cy >= 6 && (xx > PW / 2.0 || yy > PH / 2.0)) col = plq.get("light");
                else col = matColor(plq, xx / 2, yy / 2, seed);
                x.setColor(Pix.color(col));
                x.fillRect(ox + xx, oy + yy, 1, 1);
            }
        }
        if (PW >= 60) {
            for (int[] r : new int[][] {{9, 9}, {PW - 11, 9}, {9, PH - 11}, {PW - 11, PH - 11}}) {
                x.setColor(Pix.color(plq.get("light"))); x.fillRect(ox + r[0], oy + r[1], 1, 1);
                x.setColor(Pix.color(plq.get("base"))); x.fillRect(ox + r[0] + 1, oy + r[1], 1, 1); x.fillRect(ox + r[0], oy + r[1] + 1, 1, 1);
                x.setColor(Pix.color(plq.get("dark"))); x.fillRect(ox + r[0] + 1, oy + r[1] + 1, 1, 1);
            }
        }
        x.drawImage(nb.img, ox + padX - M, oy + padY - M, null);
        if (em != null) {
            double s = emH / (double) em.getHeight();
            int ew = (int) Math.round(em.getWidth() * s);
            x.drawImage(em, ox + (int) Math.round((PW - ew) / 2.0), M, ew, emH, null);
        }
        x.dispose();
        return new Block(c, W, H);
    }
}
