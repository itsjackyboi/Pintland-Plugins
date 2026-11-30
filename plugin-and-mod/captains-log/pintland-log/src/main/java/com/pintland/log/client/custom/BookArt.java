package com.pintland.log.client.custom;

import com.pintland.log.common.Looks;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Drawing the book itself in the player's style: the cover material (tiled at pixel scale, dyed
 * like leather armour when it's leather or sailcloth), the papers and their ruling, metal corners
 * and a clasp, an enchanted glint, frames for pictures, stamps and dividers. All textures come
 * from the bundle, all of it is drawn at 1:1 GUI pixels so it stays crisp and blocky.
 */
public final class BookArt {
    private BookArt() {}

    public static Identifier tex(String id) {
        Identifier base = Identifier.parse(id);
        return Identifier.fromNamespaceAndPath(base.getNamespace(), "textures/" + base.getPath() + ".png");
    }

    /** The open book behind the pages: boards, edges, corners, clasp and glint. */
    public static void drawBook(GuiGraphics g, JournalStyle st, int bx, int by, int bw, int bh, boolean art) {
        int tint = st.coverDyeable() ? st.coverTint() : 0xFFFFFFFF;
        String cover = st.catalogTexture("covers", st.cover());
        String material = st.s("cover-material", null); // a leather, cloth or board picked from the scrapbook tray
        Identifier mat = art && material != null ? Scrap.get().texture(material) : null;
        if (mat != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, mat, bx, by, 0, 0, bw, bh, bw, bh, Scrap.pixelMode() ? 0xFFFFFFFF : 0xFFE8E8E8);
            String frame = st.coverFrameTexture();
            if (frame != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, tex(frame), bx, by, 0, 0, bw, bh, bw, bh, 0x90FFFFFF);
            }
        } else if (art && cover != null) {
            Identifier t = tex(cover);
            for (int y = 0; y < bh; y += 32) {
                for (int x = 0; x < bw; x += 32) {
                    g.blit(RenderPipelines.GUI_TEXTURED, t, bx + x, by + y, 0, 0, Math.min(32, bw - x), Math.min(32, bh - y), 32, 32, tint);
                }
            }
            String frame = st.coverFrameTexture();
            if (frame != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, tex(frame), bx, by, 0, 0, bw, bh, bw, bh, shade(tint, 0.7f));
            }
        } else {
            g.fill(bx, by, bx + bw, by + bh, shade(tint == 0xFFFFFFFF ? 0xFF5A2C18 : tint, 0.8f));
        }
        // spine shadow
        g.fill(bx + bw / 2 - 3, by + 2, bx + bw / 2 + 3, by + bh - 2, 0x50000000);
        String corner = art ? st.cornerTexture() : null;
        if (corner != null) {
            Identifier c = tex(corner);
            corner(g, c, bx - 1, by - 1, false, false);
            corner(g, c, bx + bw - 11, by - 1, true, false);
            corner(g, c, bx - 1, by + bh - 11, false, true);
            corner(g, c, bx + bw - 11, by + bh - 11, true, true);
            if (st.b("clasp", true)) {
                String metal = corner.substring(corner.lastIndexOf('_') + 1);
                String claspId = corner.replace("corner_", "clasp_");
                g.blit(RenderPipelines.GUI_TEXTURED, tex(claspId), bx + bw - 7, by + bh / 2 - 11, 0, 0, 14, 22, 14, 22);
                if (metal.isEmpty()) {
                    return;
                }
            }
        }
        if (st.b("glint", false)) {
            glint(g, bx, by, bw, bh);
        }
    }

    /** Mirroring a GUI quad on one axis flips its winding and it gets culled, so corners turn instead. */
    private static float turn(boolean flipX, boolean flipY) {
        return (float) Math.toRadians(flipX && flipY ? 180 : flipX ? 90 : flipY ? 270 : 0);
    }

    private static void corner(GuiGraphics g, Identifier t, int x, int y, boolean flipX, boolean flipY) {
        g.pose().pushMatrix();
        g.pose().translate(x + 6, y + 6);
        g.pose().rotate(turn(flipX, flipY));
        g.blit(RenderPipelines.GUI_TEXTURED, t, -6, -6, 0, 0, 12, 12, 12, 12);
        g.pose().popMatrix();
    }

    /** The enchanted shimmer, drifting along the cover's edge. */
    static void glint(GuiGraphics g, int bx, int by, int bw, int bh) {
        double t = (System.currentTimeMillis() % 6000L) / 6000.0;
        int[][] borders = {{bx, by, bx + bw, by + 7}, {bx, by + bh - 7, bx + bw, by + bh}, {bx, by, bx + 8, by + bh}, {bx + bw - 8, by, bx + bw, by + bh}};
        int period = bw + bh;
        for (int s = 0; s < 4; s++) {
            int d0 = (int) ((t + s / 4.0) * period) % period;
            for (int[] r : borders) {
                for (int y = r[1]; y < r[3]; y++) {
                    int x0 = bx + d0 - (y - by);
                    int a = Math.max(r[0], x0), b = Math.min(r[2], x0 + 10);
                    if (b > a) {
                        g.fill(a, y, b, y + 1, 0x40B888FF);
                    }
                }
            }
        }
    }

    /** One page's paper and ruling. */
    public static void drawPaper(GuiGraphics g, JournalStyle st, String tab, int x0, int y0, int x1, int y1, int textX, int textY,
                                 int lineH, boolean art) {
        String paper = st.paper(tab);
        String texId = st.catalogTexture("papers", paper);
        if (art && texId != null) {
            g.pose().pushMatrix();
            g.pose().translate(x0, y0);
            g.pose().scale((x1 - x0) / 138f, (y1 - y0) / 172f);
            g.blit(RenderPipelines.GUI_TEXTURED, tex(texId), 0, 0, 0, 0, 138, 172, 138, 172);
            g.pose().popMatrix();
        } else {
            g.fill(x0, y0, x1, y1, 0xFFE8D6AC);
        }
        drawRuling(g, st, st.ruling(tab), x0, y0, x1, y1, textX, textY, lineH);
    }

    public static void drawRuling(GuiGraphics g, JournalStyle st, String ruling, int x0, int y0, int x1, int y1, int textX, int textY, int lineH) {
        int color = JournalStyle.parseColor(st.s("ruling-color", "#7F9CB8"), 0xFF7F9CB8) & 0x00FFFFFF | 0x70000000;
        int red = 0x70B02E26;
        switch (ruling) {
            case "lined", "margin" -> {
                for (int y = textY + lineH - 2; y < y1 - 4; y += lineH) {
                    g.fill(x0 + 4, y, x1 - 4, y + 1, color);
                }
                if ("margin".equals(ruling)) {
                    g.fill(textX - 3, y0 + 4, textX - 2, y1 - 4, red);
                }
            }
            case "grid" -> {
                for (int y = y0 + 4; y < y1 - 4; y += 8) {
                    g.fill(x0 + 4, y, x1 - 4, y + 1, color & 0x50FFFFFF);
                }
                for (int x = x0 + 4; x < x1 - 4; x += 8) {
                    g.fill(x, y0 + 4, x + 1, y1 - 4, color & 0x50FFFFFF);
                }
            }
            case "dot" -> {
                for (int y = y0 + 6; y < y1 - 4; y += 8) {
                    for (int x = x0 + 6; x < x1 - 4; x += 8) {
                        g.fill(x, y, x + 1, y + 1, color);
                    }
                }
            }
            case "ledger" -> {
                for (int y = textY + lineH - 2; y < y1 - 4; y += lineH) {
                    g.fill(x0 + 4, y, x1 - 4, y + 1, color);
                }
                g.fill(textX + 36, y0 + 4, textX + 37, y1 - 4, red);
                g.fill(x1 - 34, y0 + 4, x1 - 33, y1 - 4, red);
                g.fill(x1 - 32, y0 + 4, x1 - 31, y1 - 4, red);
            }
            default -> { }
        }
    }

    /** A divider under a date. */
    public static void drawDivider(GuiGraphics g, String kind, int x, int y, int w, int color) {
        switch (kind) {
            case "none" -> { }
            case "rule" -> g.fill(x, y, x + w, y + 1, color);
            case "wavy" -> {
                for (int i = 0; i < w; i++) {
                    int dy = (int) Math.round(Math.sin(i / 3.0));
                    g.fill(x + i, y + dy, x + i + 1, y + dy + 1, color);
                }
            }
            case "flourish" -> {
                int mid = x + w / 2;
                g.fill(x + 10, y, mid - 6, y + 1, color);
                g.fill(mid + 6, y, x + w - 10, y + 1, color);
                for (int i = -4; i <= 4; i++) {
                    int dy = (int) Math.round(Math.sin(i * 0.8) * 2);
                    g.fill(mid + i, y + dy, mid + i + 1, y + dy + 1, color);
                }
                g.fill(mid - 1, y - 3, mid + 1, y - 2, color);
                g.fill(mid - 1, y + 3, mid + 1, y + 4, color);
            }
            default -> { // dotted
                for (int i = 0; i < w; i += 2) {
                    g.fill(x + i, y, x + i + 1, y + 1, color);
                }
            }
        }
    }

    /** What holds a picture to the page. Drawn in the picture's own (rotated) space. */
    public static void drawFrame(GuiGraphics g, String frame, int dw, int dh, boolean art) {
        String[] info = JournalStyle.current().frameInfo(frame == null ? "tape" : frame);
        String kind = info[0];
        String texture = info[1];
        switch (kind) {
            case "none" -> { }
            case "corners" -> {
                if (art) {
                    Identifier c = tex(texture != null ? texture : "pintland_log:gui/style/photo_corner");
                    corner8(g, c, -2, -2, false, false);
                    corner8(g, c, dw - 6, -2, true, false);
                    corner8(g, c, -2, dh - 6, false, true);
                    corner8(g, c, dw - 6, dh - 6, true, true);
                }
            }
            case "pin" -> {
                if (art) {
                    g.blit(RenderPipelines.GUI_TEXTURED, tex(texture != null ? texture : "pintland_log:gui/style/pin"), dw / 2 - 3, -5, 0, 0, 7, 9, 7, 9);
                }
            }
            case "clip" -> {
                if (art) {
                    g.blit(RenderPipelines.GUI_TEXTURED, tex(texture != null ? texture : "pintland_log:gui/style/paperclip"), 6, -6, 0, 0, 6, 16, 6, 16);
                }
            }
            default -> { // tape: two strips across opposite corners
                if (art && texture != null) {
                    Identifier t = tex(texture);
                    tapeStrip(g, t, -6, -4, -30);
                    tapeStrip(g, t, dw - 18, dh - 4, -30);
                } else {
                    g.fill(-4, -3, 14, 3, 0x90E8E0C8);
                    g.fill(dw - 14, dh - 3, dw + 4, dh + 3, 0x90E8E0C8);
                }
            }
        }
    }

    private static void tapeStrip(GuiGraphics g, Identifier t, int x, int y, float deg) {
        g.pose().pushMatrix();
        g.pose().translate(x + 12, y + 4);
        g.pose().rotate((float) Math.toRadians(deg));
        g.blit(RenderPipelines.GUI_TEXTURED, t, -12, -4, 0, 0, 24, 8, 24, 8, 0xE8FFFFFF);
        g.pose().popMatrix();
    }

    private static void corner8(GuiGraphics g, Identifier t, int x, int y, boolean fx, boolean fy) {
        g.pose().pushMatrix();
        g.pose().translate(x + 4, y + 4);
        g.pose().rotate(turn(fx, fy));
        g.blit(RenderPipelines.GUI_TEXTURED, t, -4, -4, 0, 0, 8, 8, 8, 8);
        g.pose().popMatrix();
    }

    /**
     * An inked stamp. Shapes: round, oval, rect, postage, diamond, shield. Every impression is a
     * little different: patchy ink (seeded by the page), a slight tilt, sometimes a ghost of a
     * second strike.
     */
    public static void drawStamp(GuiGraphics g, Font font, int cx, int cy, String text, int seed, String shape, int color, boolean wear) {
        int ink = (color & 0x00FFFFFF) | 0xB0000000;
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().rotate(((Math.floorMod(seed, 9)) - 4) * 0.05f);
        int r = 12;
        boolean doubleStrike = wear && Math.floorMod(seed, 7) == 0;
        for (int pass = doubleStrike ? 1 : 0; pass >= 0; pass--) {
            int off = pass;
            int c = pass == 1 ? (ink & 0x00FFFFFF) | 0x30000000 : ink;
            for (int a = 0; a < 360; a += 4) {
                double rad = Math.toRadians(a);
                int[] p1 = outline(shape, rad, r), p2 = outline(shape, rad, r - 2);
                if (!wear || Looks.hash(p1[0], p1[1], seed) > 0.18f) {
                    g.fill(p1[0] + off, p1[1] + off, p1[0] + off + 1, p1[1] + off + 1, c);
                }
                if (!wear || Looks.hash(p2[0], p2[1], seed + 1) > 0.25f) {
                    g.fill(p2[0] + off, p2[1] + off, p2[0] + off + 1, p2[1] + off + 1, c);
                }
            }
            if ("postage".equals(shape)) { // perforations
                for (int i = -r; i <= r; i += 3) {
                    g.fill(i, -r - 2, i + 1, -r - 1, c);
                    g.fill(i, r + 1, i + 1, r + 2, c);
                    g.fill(-r - 2, i, -r - 1, i + 1, c);
                    g.fill(r + 1, i, r + 2, i + 1, c);
                }
            }
        }
        String shortName = text.length() > 9 ? text.substring(0, 9) : text;
        g.pose().scale(0.5f, 0.5f);
        g.drawString(font, shortName, -font.width(shortName) / 2, -4, ink, false);
        g.pose().popMatrix();
    }

    private static int[] outline(String shape, double rad, int r) {
        double c = Math.cos(rad), s = Math.sin(rad);
        return switch (shape == null ? "round" : shape) {
            case "oval" -> new int[] {(int) Math.round(c * r * 1.35), (int) Math.round(s * r * 0.8)};
            case "rect", "postage" -> {
                double m = Math.max(Math.abs(c), Math.abs(s));
                yield new int[] {(int) Math.round(c / m * r), (int) Math.round(s / m * r * 0.8)};
            }
            case "diamond" -> {
                double m = Math.abs(c) + Math.abs(s);
                yield new int[] {(int) Math.round(c / m * r * 1.2), (int) Math.round(s / m * r * 1.2)};
            }
            case "shield" -> {
                double y = s * r;
                double x = c * r * (y > 0 ? Math.max(0.2, 1 - y / r * 0.8) : 1);
                yield new int[] {(int) Math.round(x), (int) Math.round(y > 0 ? y * 1.15 : Math.max(y, -r * 0.8))};
            }
            default -> new int[] {(int) Math.round(c * r), (int) Math.round(s * r)};
        };
    }

    public static int shade(int c, float f) {
        int r = (int) (((c >> 16) & 255) * f), g = (int) (((c >> 8) & 255) * f), b = (int) ((c & 255) * f);
        return (c & 0xFF000000) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
    }
}
