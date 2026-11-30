package com.pintland.titles.server.render;

import com.google.gson.JsonObject;
import com.pintland.titles.common.Messages;
import com.pintland.titles.server.date.DayInfo;
import com.pintland.titles.server.place.Place;
import com.pintland.titles.server.render.LookLibrary.FontDef;
import com.pintland.titles.server.render.TextDraw.Block;
import com.pintland.titles.server.render.TextDraw.Style;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * The day card shown on join: today's day, keg, season and year from the Seasons plugin, as a
 * season banner, an almanac page, a keg dial or a harbour slate. A line-for-line port of the
 * editor's day card section (dayBanner, dayAlmanac, dayDial, daySlate), so keep the two in step.
 */
final class DayCard {

    private static final int GW = CardRenderer.GW, GH = CardRenderer.GH;

    private final CardRenderer r;
    private final LookLibrary lib;

    DayCard(CardRenderer r, LookLibrary lib) {
        this.r = r;
        this.lib = lib;
    }

    /** One season's colours from looks/day.json. */
    private record Sea(String label, String sigil, String cloth, String dark, String light, String edge, String stitch,
                       String fill, String shadow, String tag, String line, String ink) {
        static Sea of(JsonObject o) {
            return new Sea(s(o, "label", "Season"), s(o, "sigil", null), s(o, "cloth", "#4B2E6E"), s(o, "dark", "#2E1A47"),
                    s(o, "light", "#7452A0"), s(o, "edge", "#160A24"), s(o, "stitch", "#D8C6F2"), s(o, "fill", "#F4EDFF"),
                    s(o, "shadow", "#160A24"), s(o, "tag", "#E2D6F5"), s(o, "line", "#C7B8E0"), s(o, "ink", "#4B2E6E"));
        }

        private static String s(JsonObject o, String k, String d) {
            String v = LookLibrary.str(o, k);
            return v == null ? d : v;
        }
    }

    private record Words(String day, String keg, List<String> lines, int dayOfKeg) {}

    private record Built(Block nb, Block tb, List<Block> lbs, BufferedImage under) {}

    CardRenderer.Card render(DayInfo d, Place.DaySettings s) {
        JsonObject look = lib.day();
        JsonObject seasons = obj(look, "seasons");
        JsonObject so = seasons.has(d.season()) ? seasons.getAsJsonObject(d.season())
                : seasons.has("veilfrost") ? seasons.getAsJsonObject("veilfrost") : new JsonObject();
        Sea sea = Sea.of(so);
        List<String> lines = new ArrayList<>();
        if (s.showYear()) lines.add("Year " + d.year() + ", Cycle " + d.cycle());
        if (s.showDaysLeft()) lines.add("holiday-keg".equals(d.season()) ? d.daysLeft() + " days of the Holiday Keg left" : d.daysLeft() + " days left in " + sea.label());
        Words w = new Words(d.day(), d.keg(), lines, Math.max(1, Math.min(9, d.dayOfKeg())));
        FontDef font = r.fontOr(s.font(), null);
        Built b = switch (s.style()) {
            case "almanac" -> almanac(w, font, sea);
            case "dial" -> dial(w, font, sea);
            case "slate" -> slate(w, font, sea);
            default -> banner(w, font, sea, s.shape());
        };
        List<Block> all = new ArrayList<>(List.of(b.nb(), b.tb()));
        all.addAll(b.lbs());
        int cx = all.stream().mapToInt(x -> x.x).min().orElse(0), cy = all.stream().mapToInt(x -> x.y).min().orElse(0);
        int cw = all.stream().mapToInt(x -> x.x + x.w).max().orElse(0) - cx, ch = all.stream().mapToInt(x -> x.y + x.h).max().orElse(0) - cy;
        List<CardRenderer.Layer> layers = new ArrayList<>();
        CardRenderer.addCanvas(layers, "under", b.under());
        CardRenderer.addBlock(layers, "name", b.nb());
        CardRenderer.addBlock(layers, "tag", b.tb());
        for (Block lb : b.lbs()) CardRenderer.addBlock(layers, "line", lb);
        JsonObject anim = obj(look, "anim"), st = obj(anim, "stagger");
        Messages.Stagger stagger = new Messages.Stagger((int) LookLibrary.num(st, "underMs", 700), (int) LookLibrary.num(st, "nameMs", 900),
                (int) LookLibrary.num(st, "taglineDelayMs", 650), (int) LookLibrary.num(st, "taglineMs", 600),
                (int) LookLibrary.num(st, "lineDelayMs", 950), (int) LookLibrary.num(st, "lineStepMs", 220), (int) LookLibrary.num(st, "lineMs", 550));
        String effect = LookLibrary.str(anim, "in") != null ? LookLibrary.str(anim, "in") : "unfurl";
        return new CardRenderer.Card("day", "day", layers, new Messages.Rect(cx, cy, cw, ch), effect, stagger, 0,
                (int) LookLibrary.num(anim, "holdMs", 4200), (int) LookLibrary.num(anim, "outMs", 800), CardRenderer.sounds(look));
    }

    // ---- shared pieces ---------------------------------------------------------------------

    interface Plot {
        void set(int x, int y);
    }

    static void line(int x0, int y0, int x1, int y1, Plot p) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, e = dx + dy;
        for (;;) {
            p.set(x0, y0);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * e;
            if (e2 >= dy) { e += dy; x0 += sx; }
            if (e2 <= dx) { e += dx; y0 += sy; }
        }
    }

    private void sigil(BufferedImage canvas, String name, int x, int y) {
        BufferedImage t = name == null ? null : lib.texture(name);
        if (t == null) return;
        Graphics2D g = Pix.g(canvas);
        g.drawImage(t, x, y, t.getWidth() * 2, t.getHeight() * 2, null);
        g.dispose();
    }

    private int sigilH(Sea sea) {
        BufferedImage t = sea.sigil() == null ? null : lib.texture(sea.sigil());
        return t == null ? 0 : t.getHeight() * 2;
    }

    private Built blocks(Words w, FontDef font, String name, String tag, String line, String shadow) {
        CardRenderer.Sub sub = r.subFont(font, false);
        Font awt = r.awtFor(font);
        Style ns = new Style();
        ns.font = awt; ns.size = Lettering.snap(font.name() * 0.72, font); ns.pixel = font.pixel(); ns.fill = name; ns.shadow = shadow;
        Style ts = new Style();
        ts.font = sub.awt(); ts.size = sub.tag(); ts.pixel = sub.pixel(); ts.fill = tag; ts.shadow = shadow;
        List<Block> lbs = new ArrayList<>();
        for (String l : w.lines()) {
            Style ls = new Style();
            ls.font = sub.awt(); ls.size = sub.line(); ls.pixel = sub.pixel(); ls.fill = line; ls.shadow = shadow;
            lbs.add(TextDraw.textBlock(l, ls));
        }
        return new Built(TextDraw.textBlock(w.day(), ns), TextDraw.textBlock(w.keg(), ts), lbs, null);
    }

    /** Centres the blocks top to bottom from y and returns the bottom of the last one. */
    private int stack(Built b, int y) {
        JsonObject L = obj(lib.day(), "look");
        int gName = (int) LookLibrary.num(L, "gapName", 6), gTag = (int) LookLibrary.num(L, "gapTag", 8), gLine = (int) LookLibrary.num(L, "gapLine", 5);
        List<Object[]> list = new ArrayList<>();
        list.add(new Object[] {b.nb(), gName});
        list.add(new Object[] {b.tb(), gTag});
        for (Block lb : b.lbs()) list.add(new Object[] {lb, gLine});
        int bottom = y;
        for (Object[] e : list) {
            Block k = (Block) e[0];
            k.x = (int) Math.round(GW / 2.0 - k.w / 2.0);
            k.y = y;
            bottom = y + k.h;
            y += k.h + (Integer) e[1];
        }
        return bottom;
    }

    private static int contentWidth(Built b) {
        int w = Math.max(b.nb().w, b.tb().w);
        for (Block lb : b.lbs()) w = Math.max(w, lb.w);
        return w;
    }

    // ---- the four styles -------------------------------------------------------------------

    private Built banner(Words w, FontDef font, Sea sea, String shape) {
        Built b = blocks(w, font, sea.fill(), sea.tag(), sea.line(), sea.shadow());
        int W = Math.max(200, contentWidth(b) + 56);
        W += W % 2;
        int x0 = (int) Math.round(GW / 2.0 - W / 2.0), rodY = 16, top = rodY + 5, sigY = top + 10, cx = GW / 2, sigH = sigilH(sea);
        int body = stack(b, sigY + sigH + 6) + 14, tail = "straight".equals(shape) ? 0 : 18;
        double half = (W - 1) / 2.0;
        int[] yb = new int[W];
        for (int x = 0; x < W; x++) {
            yb[x] = "swallowtail".equals(shape) ? body + (int) Math.round(tail * Math.abs(x - half) / half)
                    : "point".equals(shape) ? body + (int) Math.round(tail * (1 - Math.abs(x - half) / half)) : body;
        }
        PixBuf P = new PixBuf();
        for (int x = 0; x < W; x++) for (int y = top; y < yb[x]; y++) P.set(x0 + x + 3, y + 3, "#000000", 90);
        for (int x = 0; x < W; x++) {
            int bt = yb[x];
            for (int y = top; y < bt; y++) {
                String c;
                if (x == 0 || x == W - 1 || y == bt - 1) c = sea.edge();
                else if (y < top + 3) c = sea.dark();
                else if ((x == 4 || x == W - 5) && y >= top + 5 && y < bt - 5 && ((y >> 1) & 1) == 0) c = sea.stitch();
                else if (y == bt - 5 && x > 4 && x < W - 5 && ((x >> 1) & 1) == 0) c = sea.stitch();
                else if (x < 3) c = sea.light();
                else if (x >= W - 3) c = sea.dark();
                else c = y % 4 == 0 && Pix.noise(x >> 2, y, 77) > 0.55 ? sea.light() : Pix.noise(x, y, 78) < 0.03 ? sea.dark() : sea.cloth(); // faint threads
                P.set(x0 + x, y, c);
            }
        }
        if ("straight".equals(shape)) {
            for (int x = 3; x < W - 3; x += 6) {
                for (int y = body; y < body + 6; y++) P.set(x0 + x, y, sea.stitch());
                for (int[] o : new int[][] {{-1, 6}, {0, 6}, {-1, 7}, {0, 7}}) P.set(x0 + x + o[0], body + o[1], sea.light());
            }
        }
        int r0 = x0 - 10, r1 = x0 + W + 10;
        line(r0 + 4, rodY, cx - 1, 4, (px, py) -> P.set(px, py, "#3A2414"));
        line(r1 - 5, rodY, cx, 4, (px, py) -> P.set(px, py, "#3A2414"));
        for (int x = r0; x < r1; x++) {
            P.set(x, rodY, "#B07A44");
            for (int y = rodY + 1; y < rodY + 4; y++) P.set(x, y, "#7A4E26");
            P.set(x, rodY + 4, "#4A2C12");
        }
        for (int kx : new int[] {r0 - 4, r1}) {
            for (int y = rodY - 1; y < rodY + 6; y++) for (int x = kx; x < kx + 4; x++) {
                P.set(x, y, y == rodY - 1 ? "#9C6E42" : x == kx + 3 || y == rodY + 5 ? "#3A2412" : "#6A4422");
            }
        }
        for (int y = 2; y < 5; y++) for (int x = cx - 1; x < cx + 2; x++) P.set(x, y, "#5A5A5A");
        BufferedImage under = P.done();
        sigil(under, sea.sigil(), cx - sigH / 2, sigY);
        return new Built(b.nb(), b.tb(), b.lbs(), under);
    }

    private Built almanac(Words w, FontDef font, Sea sea) {
        Built b = blocks(w, font, sea.ink(), "#4A3A28", "#6A5A44", null);
        int W = Math.max(200, contentWidth(b) + 80); // 40 each side keeps the corner sigil clear of the words
        W += W % 2;
        int x0 = (int) Math.round(GW / 2.0 - W / 2.0), top = 14, paperTop = top + 10, cx = GW / 2;
        int pb = stack(b, paperTop + 16) + 14;
        int[] ext = new int[W];
        for (int x = 0; x < W; x++) ext[x] = (int) Math.floor(Pix.noise(x >> 1, 5, 91) * 5);
        PixBuf P = new PixBuf();
        for (int x = -2; x < W + 2; x++) {
            int e = ext[Math.max(0, Math.min(W - 1, x))];
            for (int y = top; y < pb + e; y++) P.set(x0 + x + 3, y + 3, "#000000", 90);
        }
        for (int x = 0; x < W; x++) {
            int end = pb + ext[x];
            for (int y = paperTop; y < end; y++) {
                int e = Math.min(x, W - 1 - x);
                int n = (int) Math.floor(Pix.noise(x, y, 92) * 13) - 6;
                if (e < 3) n -= 24 - 7 * e;
                if (y >= end - 2) n -= 18;
                if (Pix.noise(x, y, 93) < 0.03) n -= 16;
                P.set(x0 + x, y, e == 0 ? "#8A6A40" : String.format("#%02X%02X%02X", cl(233 + n), cl(214 + n), cl(168 + n)));
            }
        }
        for (int y = top; y < paperTop; y++) for (int x = -2; x < W + 2; x++) P.set(x0 + x, y, y == top ? "#A83A2E" : y == paperTop - 1 ? "#4A100C" : "#7A1E1A");
        String[] ring = {".##.", "#..#", "#..#", "#..#", "#..#", ".##."};
        for (int rx : new int[] {(int) Math.round(W * 0.3), (int) Math.round(W * 0.7)}) {
            for (int ry = 0; ry < ring.length; ry++) for (int i = 0; i < 4; i++) {
                if (ring[ry].charAt(i) == '#') P.set(x0 + rx - 2 + i, top - 3 + ry, "#BDB6A4");
            }
        }
        int rw = (int) Math.round(contentWidth(b) * 0.25), ry = b.nb().y + b.nb().h + 2;
        for (int x = cx - rw; x <= cx + rw; x++) {
            P.set(x, ry, sea.cloth());
            P.set(x, ry + 1, sea.dark());
        }
        BufferedImage under = P.done();
        sigil(under, sea.sigil(), x0 + W - 30, paperTop + 6);
        return new Built(b.nb(), b.tb(), b.lbs(), under);
    }

    private static int cl(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private Built dial(Words w, FontDef font, Sea sea) {
        Built b = blocks(w, font, sea.fill(), sea.tag(), sea.line(), sea.shadow());
        int cx = GW / 2, cy = 14 + 38, R = 30;
        int bottom = stack(b, cy + R + 14), cw = Math.max(contentWidth(b), 2 * R + 20);
        BufferedImage under = Pix.mk(GW, GH);
        Graphics2D ctx = Pix.g(under);
        Block card = new Block(null, cw, bottom - (cy - R - 8));
        card.x = cx - (int) Math.round(cw / 2.0);
        card.y = cy - R - 8;
        CardRenderer.scrim(ctx, card, 60, 22, 125);
        PixBuf P = new PixBuf();
        for (int a = 0; a < 360; a += 6) {
            P.set(cx + (int) Math.round(R * Math.cos(a * Math.PI / 180)), cy + (int) Math.round(R * Math.sin(a * Math.PI / 180)), sea.line(), 150);
        }
        for (int i = 0; i < 9; i++) {
            double ang = (-90 + i * 40) * Math.PI / 180;
            int mx = cx + (int) Math.round(R * Math.cos(ang)), my = cy + (int) Math.round(R * Math.sin(ang)), day = i + 1;
            for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
                int m = Math.abs(dx) + Math.abs(dy);
                if (day == w.dayOfKeg()) {
                    if (m < 3) P.set(mx + dx, my + dy, sea.fill());
                    else if (m == 3) P.set(mx + dx, my + dy, sea.edge());
                    else if (m == 4) P.set(mx + dx, my + dy, sea.light(), 160);
                } else if (day < w.dayOfKeg()) {
                    if (m < 2) P.set(mx + dx, my + dy, sea.light());
                    else if (m == 2) P.set(mx + dx, my + dy, sea.edge());
                } else if (m == 2) {
                    P.set(mx + dx, my + dy, sea.line());
                }
            }
        }
        ctx.drawImage(P.done(), 0, 0, null);
        ctx.dispose();
        BufferedImage t = sea.sigil() == null ? null : lib.texture(sea.sigil());
        if (t != null) sigil(under, sea.sigil(), cx - t.getWidth(), cy - t.getHeight());
        return new Built(b.nb(), b.tb(), b.lbs(), under);
    }

    /** Chalk: some pixels of each letter only half there. */
    static void chalkify(Block b) {
        BufferedImage c = b.img;
        int w = c.getWidth(), h = c.getHeight();
        int[] px = c.getRGB(0, 0, w, h, null, 0, w);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x, a = px[i] >>> 24;
            if (a != 0 && Pix.noise(x, y, 58) < 0.14) px[i] = ((int) Math.round(a * 0.35) << 24) | (px[i] & 0xFFFFFF);
        }
        c.setRGB(0, 0, w, h, px, 0, w);
    }

    private Built slate(Words w, FontDef font, Sea sea) {
        Built b = blocks(w, font, "#EEEDE6", "#D9D8D0", "#BEBDB4", null);
        chalkify(b.nb());
        chalkify(b.tb());
        b.lbs().forEach(DayCard::chalkify);
        int W = Math.max(220, contentWidth(b) + 48);
        W += W % 2;
        int x0 = (int) Math.round(GW / 2.0 - W / 2.0), top = 14, F = 5;
        int bottom = stack(b, top + F + 12), tallyY = bottom + 8, sb = tallyY + 9 + 10, H = sb + F - top;
        PixBuf P = new PixBuf();
        for (int x = 0; x < W; x++) for (int y = top; y < top + H; y++) P.set(x0 + x + 3, y + 3, "#000000", 90);
        for (int x = 0; x < W; x++) for (int y = top; y < top + H; y++) {
            int yy = y - top, e = Math.min(Math.min(x, yy), Math.min(W - 1 - x, H - 1 - yy));
            String c;
            if (e == 0 || e == F - 1) c = "#2E1C0C";
            else if (e < F - 1) c = (W - 1 - x < F || H - 1 - yy < F) ? "#573818" : (x < F || yy < F) ? "#9C6E42" : "#7A5230";
            else c = Pix.noise(x >> 2, y >> 2, 55) > 0.8 ? "#363D42" : Pix.noise(x, y, 56) < 0.05 ? "#262B2E" : Pix.noise(x, y, 57) > 0.985 ? "#6E7478" : "#2E3438";
            P.set(x0 + x, y, c);
        }
        Block tb = b.tb();
        for (int x = tb.x; x < tb.x + tb.w; x++) if (Pix.noise(x, 0, 59) > 0.15) P.set(x, tb.y + tb.h + 2, sea.light());
        int n = Math.max(1, 10 - w.dayOfKeg()), groups = (n + 4) / 5, tw = groups * 12 + (groups - 1) * 6, gx0 = (int) Math.round(GW / 2.0 - tw / 2.0);
        for (int g = 0; g < groups; g++) {
            int gx = gx0 + g * 18, inGroup = Math.min(5, n - g * 5);
            for (int k = 0; k < Math.min(4, inGroup); k++) {
                for (int y = tallyY; y < tallyY + 9; y++) if (Pix.noise(gx + k * 3, y, 60) > 0.15) P.set(gx + k * 3, y, "#E6E5DC");
            }
            if (inGroup == 5) line(gx - 1, tallyY + 7, gx + 10, tallyY + 1, (px, py) -> { if (Pix.noise(px, py, 61) > 0.15) P.set(px, py, "#E6E5DC"); });
        }
        return new Built(b.nb(), b.tb(), b.lbs(), P.done());
    }

    private static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : new JsonObject();
    }
}
