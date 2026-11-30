package com.pintland.log.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * A sketch: the player's own strokes on three layers, plus an optional "from life" layer
 * underneath made from what they saw, in a look they chose.
 *
 * <p>Storage choice: strokes are vectors (tool, colour, size, layer, points), never pixels, so a
 * busy page is a few KB, every save is a cheap revision, undo is dropping strokes, and it
 * re-renders crisply for export. The life layer is kept as its source (a small capture, at most
 * 256 pixels wide) plus the look and its sliders, and is rebuilt on load. Rebuilding is
 * deterministic, so the look can be re-run any time without touching the strokes, and the client
 * and server draw identical pixels.
 *
 * <p>"sketch-v1" (256x192, one layer, a grayscale life image) still decodes, and its strokes keep
 * drawing exactly as before.
 */
public final class Sketch {

    public static final String FORMAT = "sketch-v1";
    public static final String FORMAT2 = "sketch-v2";
    /** The v1 canvas, still the default "small" size. */
    public static final int W = 256, H = 192;
    /** The ink pots. Index 0 is the default. */
    public static final int[] INKS = Palettes.INKS;

    /** Canvas sizes in sketch pixels at fine grain (id, width, height). */
    public static final String[][] CANVASES = {{"small", "256", "192"}, {"half", "276", "172"}, {"page", "276", "344"}, {"spread", "552", "344"}};
    public static final int LAYERS = 3;
    public static final String[] LAYER_NAMES = {"Wash", "Lines", "Detail"};
    public static final String[] TOOLS = {"pencil", "pen", "quill", "charcoal", "wash", "crayon", "stipple", "hatch", "smudge",
            "spray", "eraser", "soft-eraser", "fill", "line", "rect", "ellipse"};
    private static final int MAX_SOURCE_W = 256;

    /**
     * @param layer 0 wash, 1 lines, 2 detail
     * @param alpha 0-255, multiplies the tool's own strength
     */
    public record Stroke(String tool, int color, int size, int[] points, int layer, int alpha) {
        public Stroke(String tool, int color, int size, int[] points) {
            this(tool, color, size, points, 1, 255);
        }
    }

    /** Words in the player's handwriting, drawn by the client over the picture. */
    public record Label(int x, int y, String text, int color, int size) {}

    /** A faint item silhouette to trace over. A guide, not part of the drawing: never exported. */
    public record Guide(String item, int x, int y, int size) {}

    public int w = W, h = H, grain = 1;
    public final List<Stroke> strokes = new ArrayList<>();
    public final List<Label> labels = new ArrayList<>();
    public final List<Guide> guides = new ArrayList<>();
    public final boolean[] layerVisible = {true, true, true};
    public final int[] layerOpacity = {100, 100, 100};
    /** v1 only: w*h alpha values (0 = nothing, 255 = darkest line), or null. */
    public byte[] life;
    public boolean lifeVisible = true;
    public int lifeOpacity = 100;
    /** The look the life layer is drawn in, and its sliders. Null when there is no life layer. */
    public String look;
    public Looks.Params lookParams;
    /** The capture behind the life layer (opaque RGB), at most 256 wide. */
    public int[] source;
    public int sourceW, sourceH;
    private int[] lifeCache;

    public static Sketch blank(String canvas, int grain) {
        Sketch s = new Sketch();
        for (String[] c : CANVASES) {
            if (c[0].equals(canvas)) {
                s.w = Integer.parseInt(c[1]);
                s.h = Integer.parseInt(c[2]);
            }
        }
        s.grain = grain == 2 || grain == 4 ? grain : 1;
        s.w /= s.grain;
        s.h /= s.grain;
        return s;
    }

    public Sketch copy() {
        Sketch s = new Sketch();
        s.w = w;
        s.h = h;
        s.grain = grain;
        s.strokes.addAll(strokes);
        s.labels.addAll(labels);
        s.guides.addAll(guides);
        System.arraycopy(layerVisible, 0, s.layerVisible, 0, LAYERS);
        System.arraycopy(layerOpacity, 0, s.layerOpacity, 0, LAYERS);
        s.life = life == null ? null : life.clone();
        s.lifeVisible = lifeVisible;
        s.lifeOpacity = lifeOpacity;
        s.look = look;
        s.lookParams = lookParams;
        s.source = source;
        s.sourceW = sourceW;
        s.sourceH = sourceH;
        s.lifeCache = lifeCache;
        return s;
    }

    /** Keep a capture as the life layer's source and draw it in a look. Strokes are untouched. */
    public void setSource(int[] argb, int srcW, int srcH) {
        int sw = Math.min(MAX_SOURCE_W, srcW);
        int sh = Math.max(1, (int) Math.round(sw * (double) h / w));
        source = Looks.resample(argb, srcW, srcH, sw, sh);
        sourceW = sw;
        sourceH = sh;
        life = null;
        lifeCache = null;
    }

    public void setLook(String look, Looks.Params params) {
        this.look = look;
        this.lookParams = params;
        lifeCache = null;
    }

    /** The life layer at canvas size (ARGB), or null. */
    public int[] lifeLayer() {
        if (source != null && look != null) {
            if (lifeCache == null) {
                lifeCache = Looks.apply(look, lookParams == null ? Looks.Params.defaults(look) : lookParams, source, sourceW, sourceH, w, h);
            }
            return lifeCache;
        }
        if (life != null && life.length == w * h) {
            int[] out = new int[w * h];
            for (int i = 0; i < out.length; i++) {
                int a = (life[i] & 0xFF) * 115 / 255; // faint, so it can be drawn over
                out[i] = a > 0 ? (a << 24) | 0x403830 : 0;
            }
            return out;
        }
        return null;
    }

    // ---- storage -------------------------------------------------------------------------

    public byte[] encode() {
        JsonObject o = new JsonObject();
        o.addProperty("v", 2);
        o.addProperty("w", w);
        o.addProperty("h", h);
        o.addProperty("grain", grain);
        o.addProperty("lifeVisible", lifeVisible);
        o.addProperty("lifeOpacity", lifeOpacity);
        JsonArray layers = new JsonArray();
        for (int i = 0; i < LAYERS; i++) {
            JsonObject l = new JsonObject();
            l.addProperty("on", layerVisible[i]);
            l.addProperty("op", layerOpacity[i]);
            layers.add(l);
        }
        o.add("layers", layers);
        JsonArray arr = new JsonArray();
        for (Stroke s : strokes) {
            JsonObject so = new JsonObject();
            so.addProperty("t", s.tool());
            so.addProperty("c", s.color());
            so.addProperty("s", s.size());
            if (s.layer() != 1) {
                so.addProperty("l", s.layer());
            }
            if (s.alpha() != 255) {
                so.addProperty("a", s.alpha());
            }
            JsonArray pts = new JsonArray();
            for (int p : s.points()) {
                pts.add(p);
            }
            so.add("p", pts);
            arr.add(so);
        }
        o.add("strokes", arr);
        if (!labels.isEmpty()) {
            JsonArray la = new JsonArray();
            for (Label l : labels) {
                JsonObject lo = new JsonObject();
                lo.addProperty("x", l.x());
                lo.addProperty("y", l.y());
                lo.addProperty("t", l.text());
                lo.addProperty("c", l.color());
                lo.addProperty("s", l.size());
                la.add(lo);
            }
            o.add("labels", la);
        }
        if (!guides.isEmpty()) {
            JsonArray ga = new JsonArray();
            for (Guide g : guides) {
                JsonObject go = new JsonObject();
                go.addProperty("i", g.item());
                go.addProperty("x", g.x());
                go.addProperty("y", g.y());
                go.addProperty("s", g.size());
                ga.add(go);
            }
            o.add("guides", ga);
        }
        if (source != null && look != null) {
            ByteBuffer bb = ByteBuffer.allocate(source.length * 3);
            for (int c : source) {
                bb.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c);
            }
            o.addProperty("source", Base64.getEncoder().encodeToString(Envelope.deflate(bb.array())));
            o.addProperty("sw", sourceW);
            o.addProperty("sh", sourceH);
            o.addProperty("look", look);
            if (lookParams != null) {
                o.add("lookParams", lookParams.toJson());
            }
        } else if (life != null) {
            o.addProperty("life", Base64.getEncoder().encodeToString(Envelope.deflate(life)));
        }
        return Envelope.deflate(o.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static Sketch decode(byte[] data) throws ProtocolException {
        Sketch s = new Sketch();
        JsonObject o;
        try {
            o = JsonParser.parseString(new String(Envelope.inflate(data), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new ProtocolException("not a sketch: " + e.getMessage());
        }
        try {
            s.w = o.has("w") ? o.get("w").getAsInt() : W;
            s.h = o.has("h") ? o.get("h").getAsInt() : H;
            if (s.w < 16 || s.h < 16 || s.w > 600 || s.h > 400) {
                throw new ProtocolException("sketch size out of range: " + s.w + "x" + s.h);
            }
            s.grain = o.has("grain") ? o.get("grain").getAsInt() : 1;
            s.lifeVisible = !o.has("lifeVisible") || o.get("lifeVisible").getAsBoolean();
            s.lifeOpacity = o.has("lifeOpacity") ? o.get("lifeOpacity").getAsInt() : 100;
            if (o.has("layers")) {
                JsonArray layers = o.getAsJsonArray("layers");
                for (int i = 0; i < Math.min(LAYERS, layers.size()); i++) {
                    JsonObject l = layers.get(i).getAsJsonObject();
                    s.layerVisible[i] = !l.has("on") || l.get("on").getAsBoolean();
                    s.layerOpacity[i] = l.has("op") ? l.get("op").getAsInt() : 100;
                }
            }
            if (o.has("strokes")) {
                for (JsonElement e : o.getAsJsonArray("strokes")) {
                    JsonObject so = e.getAsJsonObject();
                    JsonArray pts = so.getAsJsonArray("p");
                    int[] p = new int[pts.size()];
                    for (int i = 0; i < p.length; i++) {
                        p[i] = pts.get(i).getAsInt();
                    }
                    int layer = so.has("l") ? Math.max(0, Math.min(LAYERS - 1, so.get("l").getAsInt())) : 1;
                    int alpha = so.has("a") ? Math.max(0, Math.min(255, so.get("a").getAsInt())) : 255;
                    s.strokes.add(new Stroke(so.get("t").getAsString(), so.get("c").getAsInt(), so.get("s").getAsInt(), p, layer, alpha));
                }
            }
            if (o.has("labels")) {
                for (JsonElement e : o.getAsJsonArray("labels")) {
                    JsonObject lo = e.getAsJsonObject();
                    s.labels.add(new Label(lo.get("x").getAsInt(), lo.get("y").getAsInt(), lo.get("t").getAsString(),
                            lo.get("c").getAsInt(), lo.get("s").getAsInt()));
                }
            }
            if (o.has("guides")) {
                for (JsonElement e : o.getAsJsonArray("guides")) {
                    JsonObject go = e.getAsJsonObject();
                    s.guides.add(new Guide(go.get("i").getAsString(), go.get("x").getAsInt(), go.get("y").getAsInt(), go.get("s").getAsInt()));
                }
            }
            if (o.has("source")) {
                byte[] rgb = Envelope.inflate(Base64.getDecoder().decode(o.get("source").getAsString()));
                int sw = o.get("sw").getAsInt(), sh = o.get("sh").getAsInt();
                if (sw > 0 && sh > 0 && sw <= MAX_SOURCE_W && rgb.length == sw * sh * 3) {
                    s.source = new int[sw * sh];
                    for (int i = 0; i < s.source.length; i++) {
                        s.source[i] = 0xFF000000 | (rgb[i * 3] & 255) << 16 | (rgb[i * 3 + 1] & 255) << 8 | (rgb[i * 3 + 2] & 255);
                    }
                    s.sourceW = sw;
                    s.sourceH = sh;
                    s.look = o.has("look") ? o.get("look").getAsString() : "pencil";
                    s.lookParams = Looks.Params.fromJson(o.has("lookParams") ? o.getAsJsonObject("lookParams") : null, s.look);
                }
            } else if (o.has("life")) {
                byte[] l = Envelope.inflate(Base64.getDecoder().decode(o.get("life").getAsString()));
                s.life = l.length == s.w * s.h ? l : null;
            }
        } catch (ProtocolException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ProtocolException("damaged sketch: " + e.getMessage());
        }
        return s;
    }

    // ---- drawing -------------------------------------------------------------------------

    /** ARGB pixels, w*h, transparent where nothing is drawn (the parchment shows through). */
    public int[] raster() {
        int[] out = new int[w * h];
        int[] lifePx = lifeVisible ? lifeLayer() : null;
        if (lifePx != null) {
            for (int i = 0; i < out.length; i++) {
                int c = lifePx[i];
                int a = (c >>> 24) * lifeOpacity / 100;
                out[i] = a == 0 ? 0 : (a << 24) | (c & 0xFFFFFF);
            }
        }
        int[][] layers = new int[LAYERS][];
        int n = 0;
        for (Stroke s : strokes) {
            int l = Math.max(0, Math.min(LAYERS - 1, s.layer()));
            if (layers[l] == null) {
                layers[l] = new int[w * h];
            }
            drawStroke(layers[l], s, n++);
        }
        for (int l = 0; l < LAYERS; l++) {
            if (layers[l] == null || !layerVisible[l]) {
                continue;
            }
            int op = layerOpacity[l];
            for (int i = 0; i < out.length; i++) {
                int c = layers[l][i];
                int a = (c >>> 24) * op / 100;
                if (a > 0) {
                    out[i] = Looks.over(out[i], (a << 24) | (c & 0xFFFFFF));
                }
            }
        }
        for (Label l : labels) {
            PixelFont.draw(out, w, h, l.x(), l.y(), l.text(), 0xFF000000 | l.color(), Math.max(1, l.size()));
        }
        return out;
    }

    private void drawStroke(int[] px, Stroke s, int seed) {
        int[] p = s.points();
        if (p.length < 2) {
            return;
        }
        switch (s.tool()) {
            case "fill" -> {
                fill(px, p[0], p[1], withAlpha(s.color(), s.alpha()));
                return;
            }
            case "line" -> {
                if (p.length >= 4) {
                    segment(px, s, p[0], p[1], p[2], p[3], seed, 0);
                }
                return;
            }
            case "rect" -> {
                if (p.length >= 4) {
                    segment(px, s, p[0], p[1], p[2], p[1], seed, 0);
                    segment(px, s, p[2], p[1], p[2], p[3], seed, 1);
                    segment(px, s, p[2], p[3], p[0], p[3], seed, 2);
                    segment(px, s, p[0], p[3], p[0], p[1], seed, 3);
                }
                return;
            }
            case "ellipse" -> {
                if (p.length >= 4) {
                    double cx = (p[0] + p[2]) / 2.0, cy = (p[1] + p[3]) / 2.0, rx = Math.abs(p[2] - p[0]) / 2.0, ry = Math.abs(p[3] - p[1]) / 2.0;
                    int steps = (int) Math.max(12, (rx + ry) * 2);
                    int lx = (int) Math.round(cx + rx), ly = (int) Math.round(cy);
                    for (int k = 1; k <= steps; k++) {
                        double t = Math.PI * 2 * k / steps;
                        int x = (int) Math.round(cx + Math.cos(t) * rx), y = (int) Math.round(cy + Math.sin(t) * ry);
                        segment(px, s, lx, ly, x, y, seed, k);
                        lx = x;
                        ly = y;
                    }
                }
                return;
            }
            case "wash" -> {
                wash(px, s, seed);
                return;
            }
            default -> { }
        }
        if (p.length == 2) {
            dab(px, p[0], p[1], s, seed * 7919, 1f);
            return;
        }
        int n = 0;
        for (int i = 0; i + 3 < p.length; i += 2) {
            n = segment(px, s, p[i], p[i + 1], p[i + 2], p[i + 3], seed, n);
        }
    }

    /** Dabs along one segment. The quill thins as the hand moves faster (longer segments). */
    private int segment(int[] px, Stroke s, int x0, int y0, int x1, int y1, int seed, int n) {
        int steps = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        float scale = 1f;
        if ("quill".equals(s.tool())) {
            float speed = (float) Math.hypot(x1 - x0, y1 - y0);
            scale = Math.max(0.35f, Math.min(1.4f, 1.6f - speed / 7f));
        }
        for (int k = 0; k <= steps; k++) {
            dab(px, x0 + (x1 - x0) * k / steps, y0 + (y1 - y0) * k / steps, s, seed * 7919 + n++, scale);
        }
        return n;
    }

    private void dab(int[] px, int cx, int cy, Stroke s, int n, float scale) {
        int r = Math.max(0, Math.round(s.size() / 2f * scale));
        String tool = s.tool();
        int color = s.color() & 0xFFFFFF;
        int alpha = s.alpha();
        if ("smudge".equals(tool)) {
            smudge(px, cx, cy, Math.max(1, r));
            return;
        }
        int spread = "spray".equals(tool) ? r * 2 : r;
        for (int dy = -spread; dy <= spread; dy++) {
            for (int dx = -spread; dx <= spread; dx++) {
                if (dx * dx + dy * dy > spread * spread + spread) {
                    continue;
                }
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= w || y >= h) {
                    continue;
                }
                int i = y * w + x;
                float rnd = Looks.hash(x, y, n);
                switch (tool) {
                    case "eraser" -> px[i] = 0;
                    case "soft-eraser" -> px[i] = ((px[i] >>> 24) / 2 << 24) | (px[i] & 0xFFFFFF);
                    case "charcoal" -> { // grainy: skip some texels in a fixed pattern, lighter alpha
                        int hsh = (x * 73856093) ^ (y * 19349663) ^ n;
                        if ((hsh & 3) != 0) {
                            px[i] = Looks.over(px[i], (0x99 * alpha / 255 << 24) | color);
                        }
                    }
                    case "pencil" -> {
                        if (rnd > 0.3f) {
                            px[i] = Looks.over(px[i], (0x8C * alpha / 255 << 24) | color);
                        }
                    }
                    case "crayon" -> {
                        if (Math.floorMod(x - y, 3) != 0 || rnd > 0.6f) {
                            px[i] = Looks.over(px[i], (0xD8 * alpha / 255 << 24) | color);
                        }
                    }
                    case "stipple" -> {
                        if (rnd < 0.16f) {
                            px[i] = (alpha << 24) | color;
                        }
                    }
                    case "spray" -> {
                        if (rnd < 0.07f) {
                            px[i] = Looks.over(px[i], (0xC0 * alpha / 255 << 24) | color);
                        }
                    }
                    case "hatch" -> {
                        if (Math.floorMod(x + y, 4) == 0) {
                            px[i] = Looks.over(px[i], (0xE0 * alpha / 255 << 24) | color);
                        }
                    }
                    default -> px[i] = (alpha << 24) | color; // pen, quill
                }
            }
        }
    }

    /** Watercolour: the whole stroke as one translucent wash, darker where it pools at the edge. */
    private void wash(int[] px, Stroke s, int seed) {
        boolean[] mask = new boolean[w * h];
        int[] p = s.points();
        Stroke solid = new Stroke("pen", 0xFFFFFFFF, s.size(), p, s.layer(), 255);
        int[] tmp = new int[w * h];
        if (p.length == 2) {
            dab(tmp, p[0], p[1], solid, 0, 1f);
        } else {
            for (int i = 0; i + 3 < p.length; i += 2) {
                segment(tmp, solid, p[i], p[i + 1], p[i + 2], p[i + 3], seed, 0);
            }
        }
        for (int i = 0; i < tmp.length; i++) {
            mask[i] = tmp[i] != 0;
        }
        int color = s.color() & 0xFFFFFF;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!mask[i]) {
                    continue;
                }
                boolean edge = x == 0 || y == 0 || x == w - 1 || y == h - 1 || !mask[i - 1] || !mask[i + 1] || !mask[i - w] || !mask[i + w];
                int a = (edge ? 0x9A : 0x58) * s.alpha() / 255;
                a = Math.max(0, a - (int) (Looks.hash(x, y, seed) * 18));
                px[i] = Looks.over(px[i], (a << 24) | color);
            }
        }
    }

    private void smudge(int[] px, int cx, int cy, int r) {
        int[] copy = px.clone();
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                int x = cx + dx, y = cy + dy;
                if (dx * dx + dy * dy > r * r || x < 1 || y < 1 || x >= w - 1 || y >= h - 1) {
                    continue;
                }
                int sa = 0, sr = 0, sg = 0, sb = 0;
                for (int k = -1; k <= 1; k++) {
                    for (int j = -1; j <= 1; j++) {
                        int c = copy[(y + k) * w + x + j];
                        int a = c >>> 24;
                        sa += a;
                        sr += ((c >> 16) & 255) * a;
                        sg += ((c >> 8) & 255) * a;
                        sb += (c & 255) * a;
                    }
                }
                px[y * w + x] = sa == 0 ? 0 : ((sa / 9) << 24) | (sr / sa) << 16 | (sg / sa) << 8 | (sb / sa);
            }
        }
    }

    /** Flood fill on this layer: the connected area of the clicked colour. */
    private void fill(int[] px, int sx, int sy, int color) {
        if (sx < 0 || sy < 0 || sx >= w || sy >= h) {
            return;
        }
        int target = px[sy * w + sx];
        if (target == color) {
            return;
        }
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(sy * w + sx);
        boolean[] seen = new boolean[w * h];
        int painted = 0;
        while (!q.isEmpty() && painted < w * h) {
            int i = q.poll();
            if (seen[i] || !similar(px[i], target)) {
                continue;
            }
            seen[i] = true;
            px[i] = color;
            painted++;
            int x = i % w, y = i / w;
            if (x > 0) {
                q.add(i - 1);
            }
            if (x < w - 1) {
                q.add(i + 1);
            }
            if (y > 0) {
                q.add(i - w);
            }
            if (y < h - 1) {
                q.add(i + w);
            }
        }
    }

    private static boolean similar(int a, int b) {
        if ((a >>> 24) < 24 && (b >>> 24) < 24) {
            return true;
        }
        return Math.abs((a >>> 24) - (b >>> 24)) < 24 && Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) < 24
                && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) < 24 && Math.abs((a & 255) - (b & 255)) < 24;
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0xFFFFFF);
    }

    // ---- sketch from life (v1, kept for old sketches and tests) ------------------------------

    /**
     * Turn a screen capture into a v1 pencil-sketch layer (256x192 alpha): crop, grayscale, Sobel
     * edges, light hatching in dark areas. New sketches use {@link #setSource} and a look instead.
     */
    public static byte[] lifeFromPixels(int[] argb, int srcW, int srcH) {
        int[] col = Looks.resample(argb, srcW, srcH, W, H);
        float[] gray = new float[W * H];
        for (int i = 0; i < col.length; i++) {
            gray[i] = Palettes.lum(col[i]);
        }
        byte[] out = new byte[W * H];
        for (int y = 1; y < H - 1; y++) {
            for (int x = 1; x < W - 1; x++) {
                float gx = gray[y * W + x + 1] - gray[y * W + x - 1];
                float gy = gray[(y + 1) * W + x] - gray[(y - 1) * W + x];
                float edge = Math.min(1f, (float) Math.hypot(gx, gy) / 70f);
                float tone = Math.max(0, (140 - gray[y * W + x]) / 140f) * 0.4f;
                boolean hatch = (x + y) % 4 == 0;
                float v = Math.min(1f, edge + (hatch ? tone : 0));
                out[y * W + x] = (byte) Math.round(v * 255);
            }
        }
        return out;
    }
}
