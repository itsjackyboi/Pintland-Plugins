package com.pintland.titles.server.render;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.titles.common.Messages;
import com.pintland.titles.server.place.Place;
import com.pintland.titles.server.render.LookLibrary.FontDef;
import com.pintland.titles.server.render.TextDraw.Block;
import com.pintland.titles.server.render.TextDraw.Style;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The tavern card: one shared look for every tavern, bar and inn, so players know at a glance they are
 * walking into one. Header styles: the heraldic pub sign, the lantern sign, the tavern front, the
 * chalkboard and the barrel head. Re-entries always show the heraldic sign hung from a wrought-iron
 * bracket in the top-left corner. Each tavern has its own emblem (or a painted one), shield colour and
 * emblem colouring.
 *
 * <p>A line-for-line port of the editor's tavern section (tavernHeraldic, tavernSign, tavernFront,
 * tavernChalk, tavernBarrel), so keep the two in step.
 */
final class TavernCard {

    private static final int GW = CardRenderer.GW;
    private static final String GILT = "#E2B04A", GILT_LIGHT = "#F7DC8A", GILT_DARK = "#8A5E14";
    private static final String[] CURL = {".###.", "#...#", "#.#.#", "#..##", ".##.."};
    private static final String[] CURL_BIG = {"..#####..", ".#.....#.", "#..###..#", "#.#...#.#", "#.#.#.#.#", "#.#..##.#", "#..#....#", ".#..####.", "..##....."};

    private final CardRenderer r;
    private final LookLibrary lib;
    private final Place.TavernTemplate tpl;

    TavernCard(CardRenderer r, LookLibrary lib, Place.TavernTemplate tpl) {
        this.r = r;
        this.lib = lib;
        this.tpl = tpl;
    }

    private record Spec(Map<String, String> pal, Map<String, String> field, FontDef font, BufferedImage em, String line, String name, boolean mini) {}

    private record Built(BufferedImage under, BufferedImage fixed, Block nb, Block lb, Messages.Rect card, int[] unfurl) {}

    CardRenderer.Card render(Place p, boolean mini) {
        JsonObject look = lib.tavern(), styles = obj(look, "styles"), defaults = obj(look, "defaults");
        String style = mini ? "heraldic" : styles.has(tpl.style()) ? tpl.style() : "heraldic";
        Map<String, String> pal = colours(tpl.palette());
        if (!pal.containsKey("wood")) { // an old file without colours: use the look's first palette
            JsonObject pals = obj(look, "palettes");
            if (!pals.entrySet().isEmpty()) pal = colours(pals.entrySet().iterator().next().getValue().getAsJsonObject());
        }
        Place.Tavern t = p.sign() != null ? p.sign() : Place.Tavern.DEFAULT;
        JsonObject fields = obj(look, "fields");
        String fieldKey = fields.has(t.field()) ? t.field() : LookLibrary.str(defaults, "field");
        Map<String, String> field = colours(fieldKey != null && fields.has(fieldKey) ? fields.getAsJsonObject(fieldKey)
                : fields.entrySet().isEmpty() ? new JsonObject() : fields.entrySet().iterator().next().getValue().getAsJsonObject());
        String line = mini ? (p.returnLines().isEmpty() ? "" : p.returnLines().get(0)) : p.tagline();
        Spec S = new Spec(pal, field, r.fontOr(tpl.font(), null), emblem(look, t), line == null ? "" : line.strip(), p.name(), mini);
        Built b = switch (style) {
            case "chalkboard" -> chalk(S);
            case "barrel" -> barrel(S);
            case "sign" -> sign(S);
            case "front" -> front(S);
            default -> heraldic(S);
        };
        List<CardRenderer.Layer> layers = new ArrayList<>();
        CardRenderer.addCanvas(layers, "under", b.under());
        if (b.fixed() != null) CardRenderer.addCanvas(layers, "fixed", b.fixed());
        CardRenderer.addBlock(layers, "name", b.nb());
        CardRenderer.addBlock(layers, "tag", b.lb());
        JsonObject anim = obj(look, mini ? "returnAnim" : "anim"), st = obj(anim, "stagger");
        Messages.Stagger stagger = new Messages.Stagger((int) LookLibrary.num(st, "underMs", 450), (int) LookLibrary.num(st, "nameMs", 700),
                (int) LookLibrary.num(st, "taglineDelayMs", 700), (int) LookLibrary.num(st, "taglineMs", 550),
                (int) LookLibrary.num(st, "lineDelayMs", 900), (int) LookLibrary.num(st, "lineStepMs", 200), (int) LookLibrary.num(st, "lineMs", 500));
        String effect = LookLibrary.str(obj(styles, style), "effect");
        JsonObject soundsFrom = new JsonObject();
        if (look.has(mini ? "returnSounds" : "sounds")) soundsFrom.add("sounds", look.get(mini ? "returnSounds" : "sounds"));
        // the re-entry card is played like a first-visit card, just smaller and quicker
        return new CardRenderer.Card(p.id(), "first", layers, b.card(), effect == null ? "fade" : effect, stagger, 0,
                (int) LookLibrary.num(anim, "holdMs", mini ? 3000 : 4000), (int) LookLibrary.num(anim, "outMs", mini ? 500 : 700),
                CardRenderer.sounds(soundsFrom));
    }

    // ---- emblems ---------------------------------------------------------------------------

    /** The tavern's emblem: a library one or one painted in the editor, then gilded or silvered if asked. */
    private BufferedImage emblem(JsonObject look, Place.Tavern t) {
        BufferedImage base;
        if ("custom".equals(t.emblem()) && t.art() != null) {
            base = art(look, t.art());
        } else {
            JsonObject emblems = obj(look, "emblems");
            JsonObject e = emblems.has(t.emblem()) ? emblems.getAsJsonObject(t.emblem()) : obj(emblems, "tankard");
            base = lib.texture(LookLibrary.str(e, "tex"));
        }
        if (base == null) return null;
        JsonObject ramps = obj(look, "ramps");
        if (!ramps.has(t.tone()) || !ramps.get(t.tone()).isJsonArray()) return base;
        JsonArray ramp = ramps.getAsJsonArray(t.tone());
        int w = base.getWidth(), h = base.getHeight();
        int[] px = base.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) {
            int a = px[i] >>> 24;
            if (a == 0) continue;
            double l = (0.299 * ((px[i] >> 16) & 255) + 0.587 * ((px[i] >> 8) & 255) + 0.114 * (px[i] & 255)) / 255;
            px[i] = (a << 24) | Pix.rgb(ramp.get(Math.min(ramp.size() - 1, (int) Math.floor(l * ramp.size()))).getAsString());
        }
        return Pix.fromPixels(w, h, px);
    }

    /** A painted emblem: 256 characters, "." for empty or a hex digit picking from the paint palette. */
    private static BufferedImage art(JsonObject look, String art) {
        JsonArray pal = look.has("artPalette") && look.get("artPalette").isJsonArray() ? look.getAsJsonArray("artPalette") : new JsonArray();
        int[] px = new int[256];
        for (int i = 0; i < 256 && i < art.length(); i++) {
            int k = Character.digit(art.charAt(i), 16);
            if (k >= 0 && k < pal.size()) px[i] = 0xFF000000 | Pix.rgb(pal.get(k).getAsString());
        }
        return Pix.fromPixels(16, 16, px);
    }

    // ---- shared pieces ---------------------------------------------------------------------

    private Block[] text(Spec S, String name, String line, String shadow, String lineShadow, List<String> fx, Map<String, String> fxPal,
                         Double nameSize, Double lineSize) {
        CardRenderer.Sub sub = r.subFont(S.font(), true);
        Style ns = new Style();
        ns.font = r.awtFor(S.font());
        ns.size = nameSize != null ? nameSize : S.font().poiName() != null ? S.font().poiName() : Math.round(S.font().name() * 0.68);
        ns.pixel = S.font().pixel(); ns.fill = name; ns.shadow = shadow; ns.fx = fx; ns.pal = fxPal; ns.seed = 7;
        Style ls = new Style();
        ls.font = sub.awt(); ls.size = lineSize != null ? lineSize : sub.tag(); ls.pixel = sub.pixel(); ls.fill = line; ls.shadow = lineShadow;
        ls.fx = fx; ls.pal = fxPal; ls.seed = 8;
        return new Block[] {TextDraw.textBlock(S.name(), ns), TextDraw.textBlock(S.line(), ls)};
    }

    private static void drawScaled(BufferedImage canvas, BufferedImage img, int x, int y, int w, int h) {
        Graphics2D g = Pix.g(canvas);
        g.drawImage(img, x, y, w, h, null);
        g.dispose();
    }

    /** Minecraft-style planks: rows of planks with staggered seams and a little grain. */
    private static String plankAt(Map<String, String> pal, int x, int y, int p) {
        int row = Math.floorDiv(y, p), iy = y - row * p;
        boolean seam = (x + row * 7 * Math.max(1, p >> 2)) % (p * 4) == 0;
        return iy == p - 1 || seam ? pal.get("dark") : Pix.noise(x >> 1, y, 51) > 0.82 ? pal.get("light") : Pix.noise(x, y, 52) < 0.06 ? pal.get("dark") : pal.get("wood");
    }

    /** A lit lantern's warm glow into {@code glow}; returns a step that draws the lantern itself, at 2x. */
    private Runnable lantern(PixBuf glow, BufferedImage[] canvas, int x, int y) {
        for (int dy = -16; dy <= 16; dy++) for (int dx = -16; dx <= 16; dx++) {
            double rr = Math.hypot(dx, dy);
            if (rr < 16) glow.set(x + 8 + dx, y + 12 + dy, "#FFC860", (int) Math.round(70 * (1 - rr / 16)));
        }
        return () -> {
            BufferedImage t = lib.texture("lantern");
            if (t != null && canvas[0] != null) drawScaled(canvas[0], t, x, y, t.getWidth() * 2, t.getHeight() * 2);
        };
    }

    private interface Art {
        void at(PixBuf b, int ax, int ay, String c, int a);
    }

    private static void curl(Art at, PixBuf b, int cx, int cy, String c, String[] shape) {
        for (int ry = 0; ry < shape.length; ry++) for (int rx = 0; rx < shape[ry].length(); rx++) {
            if (shape[ry].charAt(rx) == '#') at.at(b, cx + rx, cy + ry, c, 255);
        }
    }

    // ---- the heraldic sign -----------------------------------------------------------------

    private Built heraldic(Spec S) {
        Map<String, String> pal = S.pal(), f = S.field();
        int k = S.mini() ? 1 : 2;
        CardRenderer.Sub sub = r.subFont(S.font(), true);
        Block[] T = text(S, GILT_LIGHT, pal.get("ink"), "#120A04", pal.get("shadow"), List.of(), Map.of(),
                S.mini() ? sub.line() : sub.tag(), S.mini() ? sub.line() : sub.tag());
        Block nb = T[0], lb = T[1];
        boolean hasLine = !S.line().isEmpty();
        // the board stays upright round the shield; a long name gets a longer ribbon, which runs past the board
        int shW = 36, shH = 40, sw = shW + 16;
        int ribW0 = Math.max(sw + 10, (int) Math.ceil((nb.w + 16) / (double) k)), ribW = ribW0 + ribW0 % 2, ribH = (int) Math.ceil((nb.h + 6) / (double) k);
        int riderW0 = hasLine ? (int) Math.ceil((lb.w + 12) / (double) k) : 0, riderW = riderW0 + riderW0 % 2, riderH = hasLine ? (int) Math.ceil((lb.h + 6) / (double) k) : 0;
        int over = Math.max((ribW - sw) / 2, (riderW - sw) / 2), left = Math.max(S.mini() ? 22 : 16, over + 4), barY = 2, top = barY + 3 + 5, crest = 7;
        int shTop = top + crest + 3, ribTop = shTop + shH - 6, boardBot = ribTop + ribH + 3, riderTop = boardBot + 4 + 3;
        int ox = S.mini() ? 0 : (int) Math.round(GW / 2.0 - (left + sw / 2.0) * k);
        PixBuf P = new PixBuf(), F = new PixBuf();
        Art at = (bb, ax, ay, c, a) -> { for (int j = 0; j < k; j++) for (int i = 0; i < k; i++) bb.set(ox + ax * k + i, ay * k + j, c, a); };
        String I = pal.get("metal"), IL = pal.get("metalLight");
        int bar0 = S.mini() ? 0 : left - 12, bar1 = left + sw + Math.max(6, over + 4);
        for (int x = bar0; x < bar1; x++) { at.at(F, x, barY, IL, 255); at.at(F, x, barY + 1, I, 255); at.at(F, x, barY + 2, pal.get("edge"), 255); }
        for (int d = 0; d < 4; d++) for (int y = barY - d; y <= barY + 2 + d; y++) at.at(F, bar1 + 3 - d, y, I, 255); // the spear tip
        if (S.mini()) { // fixed to the left edge of the screen: a wall plate, a brace and two scroll curls
            for (int y = 0; y < 30; y++) { at.at(F, 0, y, I, 255); at.at(F, 1, y, IL, 255); at.at(F, 2, y, I, 255); }
            for (int dy = 0; dy <= 1; dy++) DayCard.line(2, 28 + dy, left - 4, barY + 2 + dy, (x, y) -> at.at(F, x, y, I, 255));
            curl(at, F, 4, 5, I, CURL_BIG);
            curl(at, F, 11, 4, I, CURL);
        } else {
            for (int y = 0; y < barY; y++) at.at(F, left + sw / 2, y, I, 255);
            for (int d = 0; d < 3; d++) for (int y = barY - d; y <= barY + 1 + d; y++) at.at(F, bar0 - 2 + d, y, I, 255);
            curl(at, F, left - 9, barY + 2, I, CURL);
            curl(at, F, left + sw + 4, barY + 2, I, CURL);
        }
        for (int cx : new int[] {left + 3, left + sw - 4}) {
            for (int y = barY + 3; y < top + crest; y++) at.at(P, cx, y, (y - barY) % 2 != 0 ? IL : I, 255); // chains
        }
        // the board, with a domed crest on top
        final int topF = top, crestF = crest, boardBotF = boardBot, swF = sw;
        java.util.function.BiPredicate<Integer, Integer> inBoard = (x, y) -> {
            if (y >= topF + crestF) return y < boardBotF && x >= 0 && x < swF;
            if (y < topF) return false;
            double q = (topF + crestF - y) / (double) crestF, dome = 12 * Math.sqrt(Math.max(0, 1 - q * q));
            return Math.abs(x + 0.5 - swF / 2.0) <= dome;
        };
        final int shTopF = shTop;
        java.util.function.BiPredicate<Integer, Integer> inShield = (x, y) -> {
            int sx = x - (swF - shW) / 2, sy = y - shTopF;
            if (sx < 0 || sx >= shW || sy < 0 || sy >= shH) return false;
            if (sy < shH * 0.55) return true;
            double t = (sy - shH * 0.55) / (shH * 0.45);
            return Math.abs(sx + 0.5 - shW / 2.0) <= (shW / 2.0) * (1 - t * t);
        };
        for (int y = top; y < boardBot; y++) for (int x = 0; x < sw; x++) if (inBoard.test(x, y)) at.at(P, left + x + 2, y + 2, "#000000", 90);
        for (int y = top; y < boardBot; y++) for (int x = 0; x < sw; x++) {
            if (!inBoard.test(x, y)) continue;
            boolean edge = !inBoard.test(x - 1, y) || !inBoard.test(x + 1, y) || !inBoard.test(x, y - 1) || !inBoard.test(x, y + 1);
            boolean gilt = !edge && (!inBoard.test(x - 2, y) || !inBoard.test(x + 2, y) || !inBoard.test(x, y - 2) || !inBoard.test(x, y + 2));
            String c;
            if (edge) c = "#1A0E06";
            else if (gilt) c = y < (top + boardBot) / 2.0 && x < sw / 2.0 ? GILT_LIGHT : GILT_DARK;
            else if (inShield.test(x, y)) c = !inShield.test(x - 1, y) || !inShield.test(x + 1, y) || !inShield.test(x, y - 1) || !inShield.test(x, y + 1) ? GILT : f.get("dark");
            else c = Pix.noise(x, y, 53) < 0.05 ? f.get("dark") : Pix.noise(x >> 1, y >> 1, 54) > 0.9 ? f.get("light") : f.get("base");
            at.at(P, left + x, y, c, 255);
        }
        curl(at, P, left - 2, top + crest - 2, GILT, CURL);      // gilt scrolls at the shoulders
        curl(at, P, left + sw - 3, top + crest - 2, GILT, CURL);
        // the ribbon across the foot of the board, its ends notched and folded back
        int rx0 = left + (sw - ribW) / 2;
        double mid = ribTop + (ribH - 1) / 2.0;
        for (int x = 0; x < ribW; x++) for (int y = ribTop; y < ribTop + ribH; y++) {
            int end = Math.min(x, ribW - 1 - x);
            if (end < 3 && Math.abs(y - mid) < 3 - end) continue; // the notch
            String c = y == ribTop || y == ribTop + ribH - 1 ? GILT : end < 4 ? "#121A15" : "#1C2620";
            at.at(P, rx0 + x, y, c, 255);
        }
        for (int rr = 0; rr < 4; rr++) { // the flourish
            int w = 14 - rr * 4;
            for (int x = -w / 2; x < w / 2; x++) at.at(P, left + sw / 2 + x, boardBot + rr, rr == 0 ? GILT_DARK : GILT, 255);
        }
        if (hasLine) { // the rider board for the line, on two short chains
            int r0 = left + (sw - riderW) / 2;
            for (int cx : new int[] {r0 + 2, r0 + riderW - 3}) for (int y = boardBot + 4; y < riderTop; y++) at.at(P, cx, y, y % 2 != 0 ? IL : I, 255);
            for (int y = 0; y < riderH; y++) for (int x = 0; x < riderW; x++) {
                int e = Math.min(Math.min(x, y), Math.min(riderW - 1 - x, riderH - 1 - y));
                at.at(P, r0 + x + 1, riderTop + y + 1, "#000000", 80);
                at.at(P, r0 + x, riderTop + y, e == 0 ? pal.get("edge") : plankAt(pal, x, y, 4), 255);
            }
        }
        BufferedImage under = P.done();
        if (S.em() != null) drawScaled(under, S.em(), ox + (left + sw / 2) * k - 16 * k, (shTop + 2) * k, 32 * k, 32 * k);
        nb.x = (int) Math.round(ox + (left + sw / 2.0) * k - nb.w / 2.0); nb.y = (int) Math.round((ribTop + ribH / 2.0) * k - nb.h / 2.0);
        lb.x = (int) Math.round(ox + (left + sw / 2.0) * k - lb.w / 2.0); lb.y = (int) Math.round((riderTop + riderH / 2.0) * k - lb.h / 2.0);
        int bottom = hasLine ? riderTop + riderH : boardBot + 4;
        return new Built(under, F.done(), nb, lb, new Messages.Rect(ox + rx0 * k, barY * k, ribW * k, (bottom - barY) * k), null);
    }

    // ---- the lantern sign ------------------------------------------------------------------

    private Built sign(Spec S) {
        Map<String, String> pal = S.pal();
        Block[] T = text(S, pal.get("ink"), pal.get("ink"), pal.get("shadow"), pal.get("shadow"), List.of(), Map.of(), null, null);
        Block nb = T[0], lb = T[1];
        boolean hasLine = !S.line().isEmpty();
        int emW = S.em() != null ? 32 : 0, emH = emW;
        int W = Math.max(180, Math.max(Math.max(nb.w, lb.w), emW) + 48);
        W += W % 2;
        int cx = GW / 2, x0 = cx - W / 2, armY = 10, top = armY + 12, pad = 10, emY = top + pad;
        nb.x = (int) Math.round(cx - nb.w / 2.0); nb.y = emY + emH + 4;
        lb.x = (int) Math.round(cx - lb.w / 2.0); lb.y = nb.y + nb.h + 6;
        int H = (hasLine ? lb.y + lb.h : nb.y + nb.h) + pad + 2 - top;
        PixBuf P = new PixBuf(), F = new PixBuf();
        int a0 = x0 - 26, a1 = x0 + W + 24;
        for (int y = 0; y < armY; y++) { F.set(cx - 1, y, pal.get("metal")); F.set(cx, y, pal.get("metalLight")); }
        for (int x = a0; x < a1; x++) { F.set(x, armY, pal.get("metalLight")); F.set(x, armY + 1, pal.get("metal")); }
        BufferedImage[] fixedCanvas = new BufferedImage[1];
        Runnable l1 = lantern(F, fixedCanvas, a0 + 2, armY + 2), l2 = lantern(F, fixedCanvas, a1 - 18, armY + 2);
        for (int chx : new int[] {x0 + 6, x0 + W - 7}) for (int y = armY + 2; y < top; y++) {
            int m = (y - armY) % 3;
            if (m != 2) P.set(chx, y, m == 0 ? pal.get("metalLight") : pal.get("metal"));
        }
        for (int y = top; y < top + H; y++) for (int x = 0; x < W; x++) P.set(x0 + x + 3, y + 3, "#000000", 90);
        for (int yy = 0; yy < H; yy++) for (int x = 0; x < W; x++) {
            int e = Math.min(Math.min(x, yy), Math.min(W - 1 - x, H - 1 - yy));
            String c = e == 0 ? pal.get("edge") : e < 3 ? ((x < 3 || yy < 3) && !(W - 1 - x < 3 || H - 1 - yy < 3) ? pal.get("light") : pal.get("dark"))
                    : plankAt(pal, x >> 1, (yy - 3) >> 1, 4);
            P.set(x0 + x, top + yy, c);
        }
        for (int[] n : new int[][] {{4, 4}, {W - 5, 4}, {4, H - 5}, {W - 5, H - 5}}) {
            P.set(x0 + n[0], top + n[1], pal.get("metalLight"));
            P.set(x0 + n[0] + 1, top + n[1] + 1, pal.get("metal"));
        }
        BufferedImage under = P.done();
        fixedCanvas[0] = F.done();
        l1.run();
        l2.run();
        if (S.em() != null) drawScaled(under, S.em(), (int) Math.round(cx - emW / 2.0), emY, emW, emH);
        return new Built(under, fixedCanvas[0], nb, lb, new Messages.Rect(x0, armY, W, top + H - armY), null);
    }

    // ---- the tavern front ------------------------------------------------------------------

    private Built front(Spec S) {
        Map<String, String> pal = S.pal(), f = S.field();
        int k = 2;
        Block[] T = text(S, pal.get("ink"), pal.get("ink"), pal.get("shadow"), pal.get("shadow"), List.of(), Map.of(), null, null);
        Block nb = T[0], lb = T[1];
        boolean hasLine = !S.line().isEmpty();
        int W = Math.max(150, (int) Math.ceil((Math.max(nb.w, lb.w) + 170) / (double) k)); // room for an emblem at each end
        W += W % 2;
        int ox = (int) Math.round(GW / 2.0 - W * k / 2.0), aw = 11, faceTop = aw + 2;
        int faceH = Math.max(22, (int) Math.ceil((nb.h + (hasLine ? lb.h + 4 : 0) + 12) / (double) k));
        PixBuf P = new PixBuf();
        Art at = (bb, ax, ay, c, a) -> { for (int j = 0; j < k; j++) for (int i = 0; i < k; i++) bb.set(ox + ax * k + i, ay * k + j, c, a); };
        for (int y = faceTop; y < faceTop + faceH; y++) for (int x = 0; x < W; x++) at.at(P, x + 2, y + 2, "#000000", 90);
        for (int y = faceTop; y < faceTop + faceH; y++) for (int x = 0; x < W; x++) {
            int e = Math.min(Math.min(x, y - faceTop), Math.min(W - 1 - x, faceTop + faceH - 1 - y));
            at.at(P, x, y, e == 0 ? pal.get("edge") : e == 1 ? pal.get("dark") : plankAt(pal, x, y - faceTop, 4), 255);
        }
        for (int x = -1; x <= W; x++) at.at(P, x, 0, pal.get("metal"), 255); // the rail the awning hangs from
        for (int x = 0; x < W; x++) {
            boolean stripe = (x / 4) % 2 == 0;
            String c = stripe ? f.get("base") : "#EFE3C8", cd = stripe ? f.get("dark") : "#C9BC9E";
            int sx = x % 4, drop = aw + (sx == 1 || sx == 2 ? 2 : 1); // a scalloped edge
            for (int y = 1; y < drop; y++) at.at(P, x, y, y < 3 ? cd : y == drop - 1 ? cd : c, 255);
        }
        BufferedImage under = P.done();
        PixBuf L = new PixBuf();
        BufferedImage[] canvas = {under};
        Runnable l1 = lantern(L, canvas, ox + 6, (faceTop + 2) * k), l2 = lantern(L, canvas, ox + W * k - 22, (faceTop + 2) * k);
        Graphics2D g = Pix.g(under);
        g.drawImage(L.done(), 0, 0, null);
        g.dispose();
        l1.run();
        l2.run();
        if (S.em() != null) {
            for (int ex : new int[] {ox + 30, ox + W * k - 30 - 32}) drawScaled(under, S.em(), ex, (int) Math.round((faceTop + faceH / 2.0) * k - 16), 32, 32);
        }
        double inner = (faceTop + faceH / 2.0) * k;
        int textH = nb.h + (hasLine ? 4 + lb.h : 0);
        nb.x = (int) Math.round(GW / 2.0 - nb.w / 2.0); nb.y = (int) Math.round(inner - textH / 2.0);
        lb.x = (int) Math.round(GW / 2.0 - lb.w / 2.0); lb.y = nb.y + nb.h + 4;
        return new Built(under, null, nb, lb, new Messages.Rect(ox, 0, W * k, (faceTop + faceH) * k), new int[] {0, (faceTop + faceH + 3) * k});
    }

    // ---- the chalkboard and the barrel head ------------------------------------------------

    private Built chalk(Spec S) {
        Map<String, String> pal = S.pal();
        Block[] T = text(S, "#EEEDE6", "#D9D8D0", null, null, List.of(), Map.of(), null, null);
        Block nb = T[0], lb = T[1];
        DayCard.chalkify(nb);
        DayCard.chalkify(lb);
        boolean hasLine = !S.line().isEmpty();
        int emW = S.em() != null ? 32 : 0, emH = emW;
        int W = Math.max(180, Math.max(nb.w, lb.w) + 44);
        W += W % 2;
        int cx = GW / 2, x0 = cx - W / 2, top = 14, F = 5, pad = 10;
        nb.x = (int) Math.round(cx - nb.w / 2.0); nb.y = top + F + pad;
        lb.x = (int) Math.round(cx - lb.w / 2.0); lb.y = nb.y + nb.h + 6;
        int H = (hasLine ? lb.y + lb.h : nb.y + nb.h) + pad + F - top;
        PixBuf P = new PixBuf();
        for (int y = top; y < top + H; y++) for (int x = 0; x < W; x++) P.set(x0 + x + 3, y + 3, "#000000", 90);
        for (int yy = 0; yy < H; yy++) for (int x = 0; x < W; x++) {
            int e = Math.min(Math.min(x, yy), Math.min(W - 1 - x, H - 1 - yy)), y = top + yy;
            String c;
            if (e == 0 || e == F - 1) c = pal.get("edge");
            else if (e < F - 1) c = (W - 1 - x < F || H - 1 - yy < F) ? pal.get("dark") : (x < F || yy < F) ? pal.get("light") : pal.get("wood");
            else c = Pix.noise(x >> 2, y >> 2, 65) > 0.8 ? "#2E3C34" : Pix.noise(x, y, 66) < 0.05 ? "#1E2822" : Pix.noise(x, y, 67) > 0.985 ? "#6E7A72" : "#26322B";
            P.set(x0 + x, y, c);
        }
        BufferedImage under = P.done();
        if (S.em() != null) drawScaled(under, S.em(), x0 + W - (int) Math.round(emW * 0.6), top + H - (int) Math.round(emH * 0.75), emW, emH);
        return new Built(under, null, nb, lb, new Messages.Rect(x0, top, W + (int) Math.round(emW * 0.4), H + (int) Math.round(emH * 0.25)), null);
    }

    private Built barrel(Spec S) {
        Map<String, String> pal = S.pal();
        Map<String, String> burn = Map.of("edge", pal.get("accent"), "hi", pal.get("light"));
        Block[] T = text(S, "#24120A", "#2E180C", null, null, List.of("burn"), burn, null, null);
        Block nb = T[0], lb = T[1];
        boolean hasLine = !S.line().isEmpty();
        // the lid is pale planed wood, so the burned letters read; the trim keeps the palette's own colours
        String lid = Pix.mixHex(pal.get("wood"), "#E8C890", 0.45), lidLight = Pix.mixHex(pal.get("light"), "#F4DCA8", 0.45);
        int emW = S.em() != null ? 32 : 0, emH = emW, gap = 4;
        int cw = Math.max(Math.max(nb.w, lb.w), emW), ch = emH + gap + nb.h + (hasLine ? gap + 2 + lb.h : 0);
        int rx = Math.max(70, (int) Math.round(cw / 2.0) + 30), ry = Math.min(rx, Math.max(42, (int) Math.round(ch / 2.0) + 22));
        int cx = GW / 2, top = 12, cy = top + ry, emY = (int) Math.round(cy - ch / 2.0);
        nb.x = (int) Math.round(cx - nb.w / 2.0); nb.y = emY + emH + gap;
        lb.x = (int) Math.round(cx - lb.w / 2.0); lb.y = nb.y + nb.h + gap + 2;
        PixBuf P = new PixBuf();
        int x0 = cx - rx, x1 = cx + rx;
        for (int y = top; y <= top + 2 * ry; y++) for (int x = x0; x <= x1; x++) if (at(x, y, cx, cy, rx, ry) <= 1) P.set(x + 3, y + 3, "#000000", 90);
        for (int y = top; y <= top + 2 * ry; y++) for (int x = x0; x <= x1; x++) {
            double d = at(x, y, cx, cy, rx, ry);
            if (d > 1) continue;
            double kk = (1 - Math.sqrt(d)) * ry; // roughly how many pixels in from the edge
            String c;
            if (kk < 4) c = y < cy ? pal.get("metalLight") : pal.get("metal"); // the iron hoop
            else if (kk < 6) c = pal.get("edge");                              // the rim under it
            else if ((x - x0) % 12 == 0) c = pal.get("wood");                  // stave seams
            else c = Pix.noise(x, y >> 2, 41) > 0.9 ? lidLight : Pix.noise(x, y, 42) < 0.05 ? pal.get("wood") : lid;
            P.set(x, y, c);
        }
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            P.set((int) Math.round(cx + Math.cos(a) * (rx - 2)), (int) Math.round(cy + Math.sin(a) * (ry - 2)), "#D8D8E0"); // rivets on the hoop
        }
        BufferedImage under = P.done();
        if (S.em() != null) drawScaled(under, Pix.tint(S.em(), "#3A200C"), (int) Math.round(cx - emW / 2.0), emY, emW, emH); // branded in
        return new Built(under, null, nb, lb, new Messages.Rect(x0, top, x1 - x0, 2 * ry), null);
    }

    private static double at(int x, int y, double cx, double cy, double rx, double ry) {
        double dx = (x + 0.5 - cx) / rx, dy = (y + 0.5 - cy) / ry;
        return dx * dx + dy * dy;
    }

    private static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : new JsonObject();
    }

    private static Map<String, String> colours(JsonObject o) {
        Map<String, String> m = new LinkedHashMap<>();
        if (o != null) for (Map.Entry<String, JsonElement> e : o.entrySet()) if (e.getValue().isJsonPrimitive()) m.put(e.getKey(), e.getValue().getAsString());
        return m;
    }
}
