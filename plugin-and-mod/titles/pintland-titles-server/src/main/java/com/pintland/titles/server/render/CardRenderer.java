package com.pintland.titles.server.render;

import static com.pintland.titles.server.render.Pix.M;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.titles.common.Chunks;
import com.pintland.titles.common.Messages;
import com.pintland.titles.server.place.Place;
import com.pintland.titles.server.render.LookLibrary.FontDef;
import com.pintland.titles.server.render.TextDraw.Block;
import com.pintland.titles.server.render.TextDraw.Style;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Draws title cards into PNG layers on a 640x360 canvas, the same canvas and the same steps as the
 * title card editor's renderFirst and renderReturn. The mod receives the layers and animates them;
 * it never draws text itself.
 */
public final class CardRenderer {

    public static final int GW = 640, GH = 360;

    /** One finished image and where it sits on the canvas. */
    public record Layer(String role, byte[] png, String sha1, int x, int y, int w, int h) {
        public Messages.Layer message() {
            return new Messages.Layer(role, sha1, x, y, w, h);
        }
    }

    /** A drawn card plus its timing and sounds. */
    public record Card(String place, String kind, List<Layer> layers, Messages.Rect card, String effect,
                       Messages.Stagger stagger, int openMs, int holdMs, int outMs, List<Messages.Sound> sounds) {}

    private final LookLibrary lib;
    private final Place.PoiTemplate poiTemplate;
    private final Place.TavernTemplate tavernTemplate;

    public CardRenderer(LookLibrary lib, Place.PoiTemplate poiTemplate) {
        this(lib, poiTemplate, Place.TavernTemplate.DEFAULT);
    }

    public CardRenderer(LookLibrary lib, Place.PoiTemplate poiTemplate, Place.TavernTemplate tavernTemplate) {
        this.lib = lib;
        this.poiTemplate = poiTemplate;
        this.tavernTemplate = tavernTemplate;
    }

    // ---- what a place is drawn with --------------------------------------------------------

    private record LookFor(FontDef font, Font awt, Palette pal, JsonObject look, String template, boolean poi,
                           JsonObject town) {}

    private LookFor lookFor(Place p) {
        if (p.town()) {
            JsonObject town = townLook(p.look());
            FontDef font = fontOr(p.font(), town);
            JsonObject look = town != null && town.has("look") ? town.getAsJsonObject("look") : new JsonObject();
            return new LookFor(font, awtFor(font), new Palette(p.palette()), look, LookLibrary.str(look, "template"), false, town);
        }
        JsonObject look = lib.poi().has("look") ? lib.poi().getAsJsonObject("look").deepCopy() : new JsonObject();
        String tpl = poiTemplate.backing();
        if ("plain".equals(tpl)) {
            JsonArray decos = new JsonArray();
            JsonObject rule = new JsonObject();
            rule.addProperty("rule", true);
            rule.addProperty("at", "name.bottom");
            rule.add("off", arr(0, 6));
            rule.addProperty("extend", 14);
            rule.addProperty("diamond", true);
            decos.add(rule);
            look.add("decos", decos);
        } else if ("signboard".equals(tpl)) {
            JsonArray back = new JsonArray();
            JsonObject plank = new JsonObject();
            plank.addProperty("tex", "driftwood");
            plank.addProperty("fit", "name");
            plank.addProperty("pad", 20);
            plank.addProperty("slice", 16);
            plank.addProperty("at", "name.center");
            plank.add("off", arr(0, 2));
            back.add(plank);
            look.add("back", back);
            look.addProperty("noShadow", true);
            look.addProperty("gapName", 20);
        }
        FontDef font = fontOr(poiTemplate.font(), null);
        return new LookFor(font, awtFor(font), new Palette(poiTemplate.palette()), look, tpl, true, null);
    }

    private static JsonArray arr(int a, int b) {
        JsonArray j = new JsonArray();
        j.add(a);
        j.add(b);
        return j;
    }

    private JsonObject townLook(String id) {
        JsonObject t = id == null ? null : lib.towns().get(id);
        if (t == null && !lib.towns().isEmpty()) {
            t = lib.towns().getOrDefault("aleforge", lib.towns().values().iterator().next());
        }
        return t;
    }

    /** The named font, else the look's first font, else IM Fell, else anything that loaded. */
    FontDef fontOr(String key, JsonObject town) {
        FontDef f = key == null ? null : lib.fonts().get(key);
        if (f != null && lib.awt(f) != null) {
            return f;
        }
        if (town != null && town.has("fonts") && !town.getAsJsonArray("fonts").isEmpty()) {
            FontDef d = lib.fonts().get(town.getAsJsonArray("fonts").get(0).getAsString());
            if (d != null && lib.awt(d) != null) {
                return d;
            }
        }
        FontDef fell = lib.fonts().get("fellsc");
        if (fell != null && lib.awt(fell) != null) {
            return fell;
        }
        return lib.fonts().values().stream().filter(d -> lib.awt(d) != null).findFirst()
                .orElseThrow(() -> new IllegalStateException("no usable fonts in looks/fonts.json"));
    }

    Font awtFor(FontDef f) {
        Font a = lib.awt(f);
        return a != null ? a : lib.awt(fontOr(null, null));
    }

    /** The tagline's font and sizes, which every small line under it follows. */
    record Sub(FontDef def, Font awt, double tag, double line, boolean pixel) {}

    Sub subFont(FontDef font, boolean poi) {
        FontDef tagDef = font.tagFont() != null && lib.fonts().containsKey(font.tagFont()) && lib.awt(lib.fonts().get(font.tagFont())) != null
                ? lib.fonts().get(font.tagFont()) : font;
        double tag = poi ? (font.poiTag() != null ? font.poiTag() : Math.max(16, Math.round(font.tag() * 0.85))) : font.tag();
        double line = poi ? (font.poiLine() != null ? font.poiLine() : Math.max(14, Math.round(tag * 0.72))) : font.line();
        return new Sub(tagDef, lib.awt(tagDef), tag, line, tagDef.pixel());
    }

    // ---- first visit -----------------------------------------------------------------------

    /** The full card. {@code lines} are the small lines under the tagline (date, rumor), already chosen. */
    public Card first(Place p, List<String> lines) {
        if (p.tavern()) return new TavernCard(this, lib, tavernTemplate).render(p, false);
        LookFor L = lookFor(p);
        JsonObject look = L.look();
        Palette pal = L.pal();
        boolean onPaper = "parchment".equals(L.template()), onPlank = "signboard".equals(L.template());
        String nameColor = onPaper ? pal.get("ink") : onPlank ? "#2A1708" : null;
        double nameSize = L.poi() ? (L.font().poiName() != null ? L.font().poiName() : Math.round(L.font().name() * 0.68)) : L.font().name();
        List<String> fx = strings(look, "fx");
        long seed = Pix.hash(p.id());

        String style = p.town() && p.lettering() != null && Lettering.STYLES.contains(p.lettering()) ? p.lettering() : "classic";
        Block lettered = letteringBlock(style, p, L);
        Block nb = lettered;
        if (nb == null) {
            Style s = new Style();
            s.font = L.awt();
            s.size = nameSize;
            s.pixel = L.font().pixel();
            if (nameColor != null) { s.fill = nameColor; s.pal = pal.asMap(); } else pal.fillStyle(s);
            s.shadow = bool(look, "noShadow") || onPaper ? null : pal.get("shadow");
            if (look.has("shadowOff")) s.shadowOff = ints(look.getAsJsonArray("shadowOff"));
            s.outline = bool(look, "outline") ? pal.get("outline") : null;
            s.fx = fx;
            s.seed = seed;
            nb = TextDraw.textBlock(p.name(), s);
        }
        Sub sub = subFont(L.font(), L.poi());
        Style ts = new Style();
        ts.font = sub.awt();
        ts.size = sub.tag();
        ts.pixel = sub.pixel();
        ts.fill = onPaper ? pal.get("ink") : pal.get("tag");
        ts.shadow = onPaper ? null : pal.get("shadow");
        ts.upper = bool(look, "upperTag");
        ts.tracking = ts.upper ? 1 : 0;
        ts.fx = fx.contains("overspray") ? List.of("overspray") : List.of();
        ts.overColor = pal.get("tag");
        ts.overR = 1;
        ts.overD = 0.12;
        ts.pal = pal.asMap();
        ts.seed = 2;
        Block tb = TextDraw.textBlock(p.tagline() == null ? "" : p.tagline(), ts);
        List<Block> lbs = new ArrayList<>();
        for (String l : lines) {
            Style ls = new Style();
            ls.font = sub.awt();
            ls.size = sub.line();
            ls.pixel = sub.pixel();
            ls.fill = onPaper ? "#5A4A34" : pal.get("line");
            ls.shadow = onPaper ? null : "#121212";
            lbs.add(TextDraw.textBlock(l, ls));
        }

        nb.x = (int) Math.round(GW / 2.0 - nb.w / 2.0);
        nb.y = (int) Math.round(GH * LookLibrary.num(look, "anchorY", L.poi() ? 0.24 : 0.28) - nb.h / 2.0);
        int y = nb.y + nb.h + (int) LookLibrary.num(look, "gapName", 16);
        tb.x = (int) Math.round(GW / 2.0 - tb.w / 2.0);
        tb.y = y;
        y += tb.h + (int) LookLibrary.num(look, "gapTag", 14);
        for (Block lb : lbs) {
            lb.x = (int) Math.round(GW / 2.0 - lb.w / 2.0);
            lb.y = y;
            y += lb.h + (int) LookLibrary.num(look, "gapLine", 7);
        }
        List<Block> all = new ArrayList<>(List.of(nb, tb));
        all.addAll(lbs);
        int cx = all.stream().mapToInt(b -> b.x).min().orElse(0), cy = all.stream().mapToInt(b -> b.y).min().orElse(0);
        int cw = all.stream().mapToInt(b -> b.x + b.w).max().orElse(0) - cx, ch = all.stream().mapToInt(b -> b.y + b.h).max().orElse(0) - cy;
        Block card = new Block(null, cw, ch);
        card.x = cx;
        card.y = cy;
        Map<String, Block> blocks = Map.of("name", nb, "tagline", tb, "card", card);

        BufferedImage under = Pix.mk(GW, GH);
        Graphics2D ug = Pix.g(under);
        if ("panel".equals(L.template())) {
            ug.setColor(new java.awt.Color(14, 14, 16, Math.round(255 * 0.6f)));
            ug.fillRect(cx - 14, cy - 10, cw + 28, ch + 20);
            ug.setColor(new java.awt.Color(255, 255, 255, Math.round(255 * 0.16f)));
            ug.fillRect(cx - 14, cy - 10, cw + 28, 1);
            ug.fillRect(cx - 14, cy + ch + 9, cw + 28, 1);
            ug.fillRect(cx - 14, cy - 10, 1, ch + 20);
            ug.fillRect(cx + cw + 13, cy - 10, 1, ch + 20);
        } else if (onPaper) {
            paperRect(ug, cx - 18, cy - 12, cw + 36, ch + 24, 31);
        } else {
            JsonObject sc = look.has("scrim") ? look.getAsJsonObject("scrim") : new JsonObject();
            scrim(ug, card, (int) LookLibrary.num(sc, "padX", 60), (int) LookLibrary.num(sc, "padY", 22), (int) LookLibrary.num(sc, "alpha", 125));
        }
        // The new lettering styles bring their own ornament, so the town's classic decorations sit them out.
        BufferedImage over = Pix.mk(GW, GH);
        Graphics2D og = Pix.g(over);
        if (lettered == null) {
            for (JsonObject d : objects(look, "back")) drawDeco(ug, d, blocks, pal);
            for (JsonObject d : objects(look, "decos")) drawDeco(og, d, blocks, pal);
        }
        ug.dispose();
        og.dispose();

        List<Layer> layers = new ArrayList<>();
        addCanvas(layers, "under", under);
        addBlock(layers, "name", nb);
        addCanvas(layers, "over", over);
        addBlock(layers, "tag", tb);
        for (Block lb : lbs) addBlock(layers, "line", lb);

        JsonObject anim = L.poi() ? obj(lib.poi(), "anim") : obj(L.town(), "anim");
        JsonObject st = obj(anim, "stagger");
        Messages.Stagger stagger = new Messages.Stagger((int) LookLibrary.num(st, "underMs", 600), (int) LookLibrary.num(st, "nameMs", 1100),
                (int) LookLibrary.num(st, "taglineDelayMs", 450), (int) LookLibrary.num(st, "taglineMs", 650),
                (int) LookLibrary.num(st, "lineDelayMs", 800), (int) LookLibrary.num(st, "lineStepMs", 220), (int) LookLibrary.num(st, "lineMs", 600));
        String effect = L.poi() ? "fade" : LookLibrary.str(anim, "in") != null ? LookLibrary.str(anim, "in") : "fade";
        return new Card(p.id(), "first", layers, new Messages.Rect(cx, cy, cw, ch), effect, stagger, 0,
                (int) LookLibrary.num(anim, "holdMs", 4000), (int) LookLibrary.num(anim, "outMs", 600),
                sounds(L.poi() ? lib.poi() : L.town()));
    }

    private Block letteringBlock(String style, Place p, LookFor L) {
        JsonObject lt = L.town() == null ? null : obj(L.town(), "lettering");
        if (lt == null || lt.size() == 0 || "classic".equals(style)) {
            return null;
        }
        long seed = Pix.hash(p.id());
        Map<String, String> carve = colours(obj(lt, "carve")), plaque = colours(obj(lt, "plaque"));
        BufferedImage emblem = LookLibrary.str(lt, "emblem") == null ? null : lib.texture(LookLibrary.str(lt, "emblem"));
        return switch (style) {
            case "carved" -> Lettering.carved(p.name(), L.awt(), L.font(), carve, seed);
            case "atlas" -> Lettering.atlas(p.name(), L.awt(), L.font(), L.pal());
            case "wordmark" -> Lettering.wordmark(p.name(), L.awt(), L.font(), L.pal(), carve);
            default -> Lettering.plaque(p.name(), L.awt(), L.font(), plaque, emblem, seed);
        };
    }

    // ---- day card --------------------------------------------------------------------------

    /** The card shown on join: today's date from the Seasons plugin, in the look picked in the editor. */
    public Card day(com.pintland.titles.server.date.DayInfo info, Place.DaySettings settings) {
        return new DayCard(this, lib).render(info, settings);
    }

    // ---- return visit ----------------------------------------------------------------------

    /** The corner scroll: the place's name and one return line on a strip of paper that unrolls. */
    public Card ret(Place p, String line) {
        if (p.tavern()) return new TavernCard(this, lib, tavernTemplate).render(p, true); // a small tavern sign, top left
        LookFor L = lookFor(p);
        JsonObject sc = lib.scroll();
        Sub sub = subFont(L.font(), L.poi());
        Style ns = new Style();
        ns.font = L.awt();
        ns.size = L.font().corner();
        ns.pixel = L.font().pixel();
        ns.fill = L.pal().get("ink");
        Block nb = TextDraw.textBlock(p.name(), ns);
        Block lb = null;
        if (line != null && !line.isBlank()) {
            Style ls = new Style();
            ls.font = sub.awt();
            ls.size = sub.line();
            ls.pixel = sub.pixel();
            ls.fill = LookLibrary.str(sc, "lineInk") != null ? LookLibrary.str(sc, "lineInk") : "#5C4A30";
            lb = TextDraw.textBlock(line, ls);
        }
        int[] pad = sc.has("pad") ? ints(sc.getAsJsonArray("pad")) : new int[] {16, 8};
        int padX = pad[0], padY = pad[1], gap = (int) LookLibrary.num(sc, "gap", 5);
        int contentW = Math.max(nb.w, lb != null ? lb.w : 0), contentH = nb.h + (lb != null ? gap + lb.h : 0);
        int paperW = contentW + padX * 2, paperH = Math.max((int) LookLibrary.num(sc, "minHeight", 40), contentH + padY * 2 + 6);
        int[] margin = sc.has("margin") ? ints(sc.getAsJsonArray("margin")) : new int[] {12, 12};
        int x0 = margin[0], y0 = margin[1];
        BufferedImage roller = lib.texture("scroll_roller"), paper = lib.texture("scroll_paper");
        if (roller == null || paper == null) {
            throw new IllegalStateException("scroll_paper.png or scroll_roller.png is missing from textures/");
        }
        int cap = (int) LookLibrary.num(obj(sc, "paper"), "capY", 6);
        BufferedImage pc = Pix.mk(paperW, paperH);
        Graphics2D px = Pix.g(pc);
        int midH = paper.getHeight() - cap * 2;
        for (int x = 0; x < paperW; x += paper.getWidth()) {
            int w = Math.min(paper.getWidth(), paperW - x);
            px.drawImage(paper, x, 0, x + w, cap, 0, 0, w, cap, null);
            for (int y = cap; y < paperH - cap; y += midH) {
                int h = Math.min(midH, paperH - cap - y);
                px.drawImage(paper, x, y, x + w, y + h, 0, cap, w, cap + h, null);
            }
            px.drawImage(paper, x, paperH - cap, x + w, paperH, 0, paper.getHeight() - cap, w, paper.getHeight(), null);
        }
        int top = (int) Math.round((paperH - contentH) / 2.0);
        px.drawImage(nb.img, padX - M, top - M, null);
        if (lb != null) {
            px.drawImage(lb.img, (int) Math.round(paperW / 2.0 - lb.w / 2.0) - M, top + nb.h + gap - M, null);
        }
        px.dispose();
        // rollers: 3-slice vertically so they always overhang the paper by their knobs
        int knob = (int) LookLibrary.num(obj(sc, "roller"), "knob", 6), overhang = (int) LookLibrary.num(obj(sc, "roller"), "overhang", 5);
        int rh = paperH + overhang * 2, rmid = roller.getHeight() - knob * 2, rw = roller.getWidth();
        BufferedImage rc = Pix.mk(rw, rh);
        Graphics2D rx = Pix.g(rc);
        rx.drawImage(roller, 0, 0, rw, knob, 0, 0, rw, knob, null);
        for (int y = knob; y < rh - knob; y += rmid) {
            int h = Math.min(rmid, rh - knob - y);
            rx.drawImage(roller, 0, y, rw, y + h, 0, knob, rw, knob + h, null);
        }
        rx.drawImage(roller, 0, rh - knob, rw, rh, 0, roller.getHeight() - knob, rw, roller.getHeight(), null);
        rx.dispose();

        List<Layer> layers = new ArrayList<>();
        layers.add(layer("paper", pc, x0 + rw / 2, y0 + overhang));
        layers.add(layer("roller", rc, x0, y0));
        JsonObject anim = obj(sc, "anim");
        return new Card(p.id(), "return", layers, new Messages.Rect(x0, y0, paperW + rw, rh), "fade", null,
                (int) LookLibrary.num(anim, "openMs", 650), (int) LookLibrary.num(anim, "holdMs", 3200),
                (int) LookLibrary.num(anim, "closeMs", 450), sounds(sc));
    }

    // ---- decorations and backings ----------------------------------------------------------

    private static int[] place(int w, int h, Block b, String at, int[] off) {
        String edge = at.contains(".") ? at.split("\\.")[1] : "center";
        double x, y;
        switch (edge) {
            case "top" -> { x = b.x + b.w / 2.0 - w / 2.0; y = b.y - h; }
            case "bottom" -> { x = b.x + b.w / 2.0 - w / 2.0; y = b.y + b.h; }
            case "left" -> { x = b.x - w; y = b.y + b.h / 2.0 - h / 2.0; }
            case "right" -> { x = b.x + b.w; y = b.y + b.h / 2.0 - h / 2.0; }
            default -> { x = b.x + b.w / 2.0 - w / 2.0; y = b.y + b.h / 2.0 - h / 2.0; }
        }
        return new int[] {(int) Math.round(x + off[0]), (int) Math.round(y + off[1])};
    }

    private static BufferedImage threeSlice(BufferedImage tex, int width, int cap) {
        width = Math.max(width, cap * 2 + 1);
        int th = tex.getHeight(), mid = tex.getWidth() - cap * 2;
        BufferedImage c = Pix.mk(width, th);
        Graphics2D x = Pix.g(c);
        x.drawImage(tex, 0, 0, cap, th, 0, 0, cap, th, null);
        for (int p = cap; p < width - cap; p += mid) {
            int w = Math.min(mid, width - cap - p);
            x.drawImage(tex, p, 0, p + w, th, cap, 0, cap + w, th, null);
        }
        x.drawImage(tex, width - cap, 0, width, th, tex.getWidth() - cap, 0, tex.getWidth(), th, null);
        x.dispose();
        return c;
    }

    /** Re-inks a grey texture in a colour, keeping its shading (grey 178 = the colour itself). */
    private static BufferedImage recolor(BufferedImage tex, String color) {
        int w = tex.getWidth(), h = tex.getHeight(), c = Pix.rgb(color);
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        int[] px = tex.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) {
            int a = px[i] >>> 24;
            if (a == 0) continue;
            double f = ((px[i] >> 16) & 255) / 178.0;
            px[i] = (a << 24) | (clamp(r * f) << 16) | (clamp(g * f) << 8) | clamp(b * f);
        }
        return Pix.fromPixels(w, h, px);
    }

    private static int clamp(double v) {
        return (int) Math.round(Math.min(255, v));
    }

    private void drawDeco(Graphics2D ctx, JsonObject d, Map<String, Block> blocks, Palette pal) {
        String at = LookLibrary.str(d, "at");
        Block b = blocks.get(at == null ? "name" : at.split("\\.")[0]);
        if (b == null) return;
        int[] off = d.has("off") ? ints(d.getAsJsonArray("off")) : new int[] {0, 0};
        if (bool(d, "rule")) {
            int w = d.has("width") ? (int) LookLibrary.num(d, "width", 0) : b.w + 2 * (int) LookLibrary.num(d, "extend", 10);
            BufferedImage c = Pix.mk(w + 1, 8);
            Graphics2D x = Pix.g(c);
            String[][] passes = {{pal.get("shadow"), "1"}, {pal.get("rule") != null ? pal.get("rule") : pal.fill0(), "0"}};
            for (String[] p : passes) {
                if (p[0] == null) continue;
                int o = Integer.parseInt(p[1]);
                x.setColor(Pix.color(p[0]));
                x.fillRect(o, 3 + o, w, 1);
                if (bool(d, "diamond")) {
                    int cx = w / 2 + o;
                    x.fillRect(cx - 1, 2 + o, 3, 3);
                    x.fillRect(cx, 1 + o, 1, 5);
                    x.fillRect(cx - 2, 3 + o, 5, 1);
                }
            }
            x.dispose();
            int[] at2 = place(c.getWidth(), c.getHeight(), b, at, off);
            ctx.drawImage(c, at2[0], at2[1], null);
            return;
        }
        BufferedImage t = lib.texture(LookLibrary.str(d, "tex"));
        if (t == null) return;
        if (LookLibrary.str(d, "tint") != null && pal.get(LookLibrary.str(d, "tint")) != null) t = recolor(t, pal.get(LookLibrary.str(d, "tint")));
        if (LookLibrary.str(d, "fit") != null && blocks.get(LookLibrary.str(d, "fit")) != null) {
            t = threeSlice(t, blocks.get(LookLibrary.str(d, "fit")).w + 2 * (int) LookLibrary.num(d, "pad", 0), (int) LookLibrary.num(d, "slice", 8));
        }
        int repeat = (int) LookLibrary.num(d, "repeat", 1), gap = (int) LookLibrary.num(d, "gap", 0);
        if (repeat > 1) {
            BufferedImage r = Pix.mk(t.getWidth() * repeat + gap * (repeat - 1), t.getHeight());
            Graphics2D x = Pix.g(r);
            for (int i = 0; i < repeat; i++) x.drawImage(t, i * (t.getWidth() + gap), 0, null);
            x.dispose();
            t = r;
        }
        int[] p = place(t.getWidth(), t.getHeight(), b, at, off);
        ctx.drawImage(t, p[0], p[1], null);
    }

    /** A soft dark oval behind the text, banded in steps of 6 so it reads as pixel art. */
    static void scrim(Graphics2D ctx, Block card, int padX, int padY, int alpha) {
        double cx = card.x + card.w / 2.0, cy = card.y + card.h / 2.0, rx = card.w / 2.0 + padX, ry = card.h / 2.0 + padY;
        double R = ry * 1.35, a0 = alpha / 255.0;
        int[] px = new int[GW * GH];
        for (int y = 0; y < GH; y++) {
            for (int x = 0; x < GW; x++) {
                // the editor scales x by rx/ry, so in gradient space a pixel sits at ((x - cx) * ry / rx, y - cy)
                double gx = (x + 0.5 - cx) * ry / rx, gy = y + 0.5 - cy, t = Math.hypot(gx, gy) / R;
                double a = t >= 1 ? 0 : t <= 0.62 ? a0 + (a0 * 0.8 - a0) * (t / 0.62) : a0 * 0.8 * (1 - (t - 0.62) / 0.38);
                int ai = (int) Math.floor(Math.round(a * 255) / 6.0) * 6;
                px[y * GW + x] = ai << 24;
            }
        }
        ctx.drawImage(Pix.fromPixels(GW, GH, px), 0, 0, null);
    }

    private static void paperRect(Graphics2D ctx, int x0, int y0, int w, int h, long seed) {
        Pix.Rng R = new Pix.Rng(seed);
        int[] px = new int[Math.max(1, w) * Math.max(1, h)];
        for (int y = 0; y < h; y++) {
            for (int xx = 0; xx < w; xx++) {
                int e = Math.min(Math.min(xx, y), Math.min(w - 1 - xx, h - 1 - y));
                int n = (int) Math.floor(R.next() * 13) - 6;
                if (e < 3) n -= 24 - 7 * e;
                if (R.next() < 0.03) n -= 16;
                int r = 233 + n, g = 214 + n, b = 168 + n, a = e == 0 ? 255 : 250;
                if (e == 0) { r = 138; g = 106; b = 64; }
                px[y * w + xx] = (a << 24) | (Math.max(0, Math.min(255, r)) << 16) | (Math.max(0, Math.min(255, g)) << 8) | Math.max(0, Math.min(255, b));
            }
        }
        ctx.drawImage(Pix.fromPixels(w, h, px), x0, y0, null);
    }

    // ---- layers ----------------------------------------------------------------------------

    static void addBlock(List<Layer> out, String role, Block b) {
        addCropped(out, role, b.img, b.x - M, b.y - M);
    }

    static void addCanvas(List<Layer> out, String role, BufferedImage img) {
        addCropped(out, role, img, 0, 0);
    }

    /** Crops an image to its visible pixels and adds it, or adds nothing when it is empty. */
    private static void addCropped(List<Layer> out, String role, BufferedImage img, int ox, int oy) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((px[y * w + x] >>> 24) != 0) {
                    x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                }
            }
        }
        if (x1 < 0) return;
        out.add(layer(role, img.getSubimage(x0, y0, x1 - x0 + 1, y1 - y0 + 1), ox + x0, oy + y0));
    }

    private static Layer layer(String role, BufferedImage img, int x, int y) {
        BufferedImage copy = Pix.mk(img.getWidth(), img.getHeight());
        copy.getGraphics().drawImage(img, 0, 0, null);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            ImageIO.write(copy, "png", bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] png = bytes.toByteArray();
        return new Layer(role, png, Chunks.sha1Hex(png), x, y, copy.getWidth(), copy.getHeight());
    }

    // ---- JSON helpers ----------------------------------------------------------------------

    private static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : new JsonObject();
    }

    private static boolean bool(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    private static List<String> strings(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        if (o != null && o.has(k) && o.get(k).isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray(k)) out.add(e.getAsString());
        }
        return out;
    }

    private static List<JsonObject> objects(JsonObject o, String k) {
        List<JsonObject> out = new ArrayList<>();
        if (o != null && o.has(k) && o.get(k).isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray(k)) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        }
        return out;
    }

    private static int[] ints(JsonArray a) {
        int[] r = new int[a.size()];
        for (int i = 0; i < r.length; i++) r[i] = a.get(i).getAsInt();
        return r;
    }

    private static Map<String, String> colours(JsonObject o) {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (e.getValue().isJsonPrimitive()) m.put(e.getKey(), e.getValue().getAsString());
        }
        return m;
    }

    static List<Messages.Sound> sounds(JsonObject o) {
        List<Messages.Sound> out = new ArrayList<>();
        for (JsonObject s : objects(o, "sounds")) {
            String id = LookLibrary.str(s, "id");
            if (id != null) {
                out.add(new Messages.Sound(id, (float) LookLibrary.num(s, "volume", 1), (float) LookLibrary.num(s, "pitch", 1), (int) LookLibrary.num(s, "delayMs", 0)));
            }
        }
        return out;
    }
}
