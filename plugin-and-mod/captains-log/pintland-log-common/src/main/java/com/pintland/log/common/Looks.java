package com.pintland.log.common;

import com.google.gson.JsonObject;

/**
 * Sketch looks: turn what the player saw into a finished drawing on paper, with no drawing by
 * hand. Every look is built the way an illustrator works:
 * <ul>
 *   <li><b>Contours</b> come from a texture-free copy of the view (an edge-keeping Kuwahara filter
 *       wipes out block-texture speckle but keeps the outline of every block), traced with a
 *       difference of Gaussians.</li>
 *   <li><b>Shading</b> is hand hatching: rows of strokes that wobble, taper, break and vary in
 *       pressure, laid in more directions the darker the tone (cross-hatching).</li>
 *   <li><b>Colour</b> looks put transparent pigment over the paper (washes pool at their edges and
 *       granulate, markers streak, coloured pencil and pastel are strokes of the scene's colour).</li>
 *   <li><b>Paper</b> has fibre and tooth, and the drawing fades out to a ragged, deckled border.</li>
 * </ul>
 * Pure Java and deterministic (all randomness is a hash of the pixel), so the preview, the stored
 * picture and the export match. The result is opaque.
 */
public final class Looks {
    private Looks() {}

    public static final String[] IDS = {"pencil", "pen", "watercolor", "inkwash", "coloredpencil", "charcoal", "marker", "pastel"};
    public static final String[] NAMES = {"Pencil sketch", "Pen sketch", "Watercolour", "Ink wash", "Coloured pencil", "Charcoal",
            "Marker", "Pastel"};

    /**
     * Sliders, all 0 to 100 except {@code line} (1 to 4).
     *
     * @param line     stroke width
     * @param edge     how strong the outlines are
     * @param hatch    how much shading
     * @param contrast 50 is neutral
     * @param color    monochrome looks: tint toward the scene; colour looks: how vivid
     * @param paper    how warm and aged the paper is
     * @param grain    paper tooth breaking up the strokes
     * @param vignette how far the ragged border reaches in
     */
    public record Params(int line, int edge, int hatch, int contrast, int color, int paper, int grain, int vignette) {
        public static Params defaults(String look) {
            return switch (look) {
                case "pen" -> new Params(1, 60, 55, 55, 0, 12, 10, 55);
                case "watercolor" -> new Params(2, 45, 35, 55, 70, 15, 50, 60);
                case "inkwash" -> new Params(2, 55, 55, 55, 0, 15, 45, 60);
                case "coloredpencil" -> new Params(2, 45, 60, 55, 70, 12, 55, 60);
                case "charcoal" -> new Params(3, 70, 75, 60, 0, 20, 60, 60);
                case "marker" -> new Params(2, 60, 40, 55, 80, 6, 15, 55);
                case "pastel" -> new Params(3, 30, 60, 50, 75, 18, 70, 60);
                default -> new Params(2, 55, 60, 55, 0, 15, 45, 60);
            };
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("line", line);
            o.addProperty("edge", edge);
            o.addProperty("hatch", hatch);
            o.addProperty("contrast", contrast);
            o.addProperty("color", color);
            o.addProperty("paper", paper);
            o.addProperty("grain", grain);
            o.addProperty("vignette", vignette);
            return o;
        }

        public static Params fromJson(JsonObject o, String look) {
            Params d = defaults(look);
            if (o == null) {
                return d;
            }
            return new Params(clamp(get(o, "line", d.line), 1, 4), pct(get(o, "edge", d.edge)), pct(get(o, "hatch", d.hatch)),
                    pct(get(o, "contrast", d.contrast)), pct(get(o, "color", d.color)), pct(get(o, "paper", d.paper)),
                    pct(get(o, "grain", d.grain)), pct(get(o, "vignette", d.vignette)));
        }

        private static int get(JsonObject o, String k, int def) {
            try {
                return o.has(k) ? o.get(k).getAsInt() : def;
            } catch (RuntimeException e) {
                return def;
            }
        }
    }

    /** Resample a capture to w*h, cropping to the shape (centre), box-averaged. */
    public static int[] resample(int[] argb, int srcW, int srcH, int w, int h) {
        double ar = (double) w / h;
        int cw = srcW, ch = srcH, ox = 0, oy = 0;
        if ((double) srcW / srcH > ar) {
            cw = Math.max(1, (int) (srcH * ar));
            ox = (srcW - cw) / 2;
        } else {
            ch = Math.max(1, (int) (srcW / ar));
            oy = (srcH - ch) / 2;
        }
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int sy0 = oy + y * ch / h, sy1 = Math.max(sy0 + 1, oy + (y + 1) * ch / h);
            for (int x = 0; x < w; x++) {
                int sx0 = ox + x * cw / w, sx1 = Math.max(sx0 + 1, ox + (x + 1) * cw / w);
                long r = 0, g = 0, b = 0;
                int n = 0;
                for (int sy = sy0; sy < sy1 && sy < srcH; sy++) {
                    for (int sx = sx0; sx < sx1 && sx < srcW; sx++) {
                        int c = argb[sy * srcW + sx];
                        r += (c >> 16) & 255;
                        g += (c >> 8) & 255;
                        b += c & 255;
                        n++;
                    }
                }
                out[y * w + x] = n == 0 ? 0xFF000000 : 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            }
        }
        return out;
    }

    /** Everything a look draws from, worked out once. */
    private static final class Scene {
        int w, h;
        float s;            // stroke scale: 1 at 360 px wide
        int[] col;          // texture-free colour
        float[] lum;        // 0..1 after levels and contrast
        float[] tone;       // 0..1 darkness, softened
        float[] line;       // 0..1 outline strength
        float[] mask;       // 0..1 inside the deckled border
        float[] tooth;      // 0..1 paper grain
        int[] paper;        // the paper itself
        float[] lift;       // 0..1 lightness after the artist's reading of the light
        float[] liftSoft;   // the same, with block-texture speckle smoothed out (for monochrome tone)
    }

    /** The finished drawing at w*h, opaque. */
    public static int[] apply(String look, Params p, int[] src, int srcW, int srcH, int w, int h) {
        // Drawn at twice the size and scaled down, so lines and strokes come out fine and smooth.
        int ss = 2;
        Scene sc = scene(look, p, src, srcW, srcH, w * ss, h * ss);
        int[] big = switch (look) {
            case "pen" -> pen(sc, p);
            case "watercolor" -> watercolor(sc, p);
            case "inkwash" -> inkwash(sc, p);
            case "coloredpencil" -> coloredPencil(sc, p);
            case "charcoal" -> charcoal(sc, p);
            case "marker" -> marker(sc, p);
            case "pastel" -> pastel(sc, p);
            default -> pencil(sc, p);
        };
        return shrink(big, w * ss, h * ss, ss);
    }

    /** Box-average down by a whole factor. */
    static int[] shrink(int[] big, int bw, int bh, int f) {
        int w = bw / f, h = bh / f;
        int[] out = new int[w * h];
        int n = f * f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0;
                for (int dy = 0; dy < f; dy++) {
                    for (int dx = 0; dx < f; dx++) {
                        int c = big[(y * f + dy) * bw + x * f + dx];
                        r += (c >> 16) & 255;
                        g += (c >> 8) & 255;
                        b += c & 255;
                    }
                }
                out[y * w + x] = 0xFF000000 | (r / n) << 16 | (g / n) << 8 | (b / n);
            }
        }
        return out;
    }

    private static Scene scene(String look, Params p, int[] src, int srcW, int srcH, int w, int h) {
        Scene sc = new Scene();
        sc.w = w;
        sc.h = h;
        sc.s = Math.max(0.35f, w / 360f);
        int[] raw = resample(src, srcW, srcH, w, h);
        // Block textures are busy (grass, leaves, stone speckle): flatten them, keep the outlines.
        sc.col = kuwahara(raw, w, h, Math.max(1, Math.round(1.0f * sc.s)));
        int n = w * h;
        int[] hist = new int[256];
        for (int c : sc.col) {
            hist[Palettes.lum(c)]++;
        }
        int lo = percentile(hist, n, 0.02f), hi = Math.max(lo + 1, percentile(hist, n, 0.98f));
        float k = 0.5f + p.contrast() / 50f;
        sc.lum = new float[n];
        float[] lum255 = new float[n];
        for (int i = 0; i < n; i++) {
            float l = (Palettes.lum(sc.col[i]) - lo) / (float) (hi - lo);
            l = clampF01((l - 0.5f) * k + 0.5f);
            sc.lum[i] = l;
            lum255[i] = l * 255f;
        }
        // Read the scene like an artist: big dark areas are lifted, local differences are kept
        // and strengthened, so detail shows in the shadows instead of drowning in hatching.
        float[] big = blur(sc.lum, w, h, 22f * sc.s);
        for (int i = 0; i < n; i++) {
            float local = sc.lum[i] - big[i];
            sc.lum[i] = clampF01(0.5f + (big[i] - 0.5f) * 0.6f + local * 1.4f + 0.1f);
            lum255[i] = sc.lum[i] * 255f;
        }
        sc.lift = sc.lum.clone();
        sc.liftSoft = blur(sc.lift, w, h, 1.3f * sc.s);
        float[] soft = blur(sc.lum, w, h, 1.2f * sc.s);
        sc.tone = new float[n];
        for (int i = 0; i < n; i++) {
            sc.tone[i] = smooth(0.38f, 1f, 1 - soft[i]); // mid-tones and lights stay paper, shadows go deep
        }
        // Outlines: difference of Gaussians on the flattened view, dark side only (one line per edge).
        float sigma = (0.35f + p.line() * 0.2f) * sc.s;
        float[] g1 = blur(lum255, w, h, sigma), g2 = blur(lum255, w, h, sigma * 1.8f);
        float t0 = 3.2f - p.edge() * 0.025f, t1 = 5f;
        sc.line = new float[n];
        for (int i = 0; i < n; i++) {
            float d = g2[i] - g1[i]; // positive on the dark side of an edge
            sc.line[i] = (float) Math.pow(clampF01((d - t0) / (t1 + 12f)), 0.8) * (0.5f + p.edge() / 90f);
        }
        float[] rawLum = new float[n];
        for (int i = 0; i < n; i++) {
            rawLum[i] = clampF01((Palettes.lum(raw[i]) - lo) / (float) (hi - lo)) * 255f;
        }
        float[] r1 = blur(rawLum, w, h, 0.6f * sc.s), r2 = blur(rawLum, w, h, 1.1f * sc.s);
        float strong = 16f - p.edge() * 0.06f;
        for (int i = 0; i < n; i++) {
            float d = r2[i] - r1[i];
            sc.line[i] = Math.max(sc.line[i], clampF01((d - strong) / 24f) * (0.5f + p.edge() / 90f));
        }
        // Texture speckle (grass, leaves, gravel) is tiny: it vanishes when the view is blurrier.
        // Real edges (blocks, roofs, windows, creatures) survive. Lines are kept as strongly as an
        // edge exists nearby at the coarser scale, so speckle stays as light marks.
        float[] c1 = blur(lum255, w, h, 2.2f * sc.s), c2 = blur(lum255, w, h, 4f * sc.s);
        float[] coarse = new float[n];
        for (int i = 0; i < n; i++) {
            coarse[i] = clampF01((Math.abs(c2[i] - c1[i]) - 1.5f) / 6f);
        }
        coarse = blur(dilate(dilate(coarse, w, h), w, h), w, h, 1f * sc.s);
        for (int i = 0; i < n; i++) {
            sc.line[i] *= 0.12f + 0.88f * coarse[i];
        }
        if ("charcoal".equals(look)) {
            sc.line = blur(dilate(sc.line, w, h), w, h, 0.6f * sc.s);
        }
        sc.tooth = new float[n];
        sc.mask = new float[n];
        sc.paper = new int[n];
        int base = mix(0xFFF6F1E5, 0xFFE9D9B5, p.paper() / 100f);
        float margin = (0.01f + p.vignette() / 100f * 0.06f) * Math.min(w, h);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float fx = x / sc.s, fy = y / sc.s;
                float fibre = fbm(fx / 2.5f, fy / 2.5f, 7) * 0.6f + fbm(fx / 14f, fy / 14f, 8) * 0.4f;
                sc.tooth[i] = clampF01(fbm(fx / 1.4f, fy / 1.4f, 9) * 0.7f + hash(x, y, 10) * 0.3f);
                int pc = mix(base, 0xFFFFFFFF, 0.25f * (1 - fibre));
                pc = mix(pc, darkerRgb(base, 0.9f), 0.25f * fibre);
                sc.paper[i] = pc;
                float d = Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y));
                float ragged = fbm(fx / 7f, fy / 7f, 12) * 0.7f + fbm(fx / 2f, fy / 2f, 13) * 0.3f;
                sc.mask[i] = margin <= 0 ? 1 : smooth(margin * 0.15f, margin, d - ragged * margin * 0.95f);
            }
        }
        return sc;
    }

    // ---- the looks ------------------------------------------------------------------------------

    /** Darkness to draw, 0..1, from the lifted, detail-keeping view (the same reading the colour looks use). */
    static float darkness(Scene sc, int i, Params p, float lo, float hi) {
        float amt = 0.55f + p.hatch() / 100f * 0.75f;
        float d = clampF01((1 - sc.liftSoft[i] - lo) / (hi - lo));
        return clampF01(d * d * (1.6f - 0.6f * d) * amt); // high key: most of a sunny scene stays paper
    }

    /** Graphite: a soft tonal underlay, strokes that thicken in the shadows, and outlines. */
    static int[] pencil(Scene sc, Params p) {
        int n = sc.w * sc.h;
        float[] under = new float[n];
        for (int i = 0; i < n; i++) {
            under[i] = darkness(sc, i, p, 0.3f, 1f);
        }
        under = blur(under, sc.w, sc.h, 0.8f * sc.s);
        int[] out = new int[n];
        float grain = p.grain() / 100f;
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int graphite = monoInk(0xFF3A3A40, sc, i, p);
                float t = under[i];
                float strokes = screen(tonalStrokes(x, y, sc, t, 45, 3.0f, 0.9f, 21, 0.7f),
                        tonalStrokes(x, y, sc, (t - 0.5f) * 2f, -45, 3.4f, 0.9f, 22, 0.7f));
                float tooth = 1 - grain * 0.55f * smooth(0.4f, 0.85f, sc.tooth[i]);
                float dark = screen(screen(strokes * 0.6f, t * 0.28f), sc.line[i] * 0.8f) * tooth;
                out[i] = mix(sc.paper[i], graphite, dark * sc.mask[i]);
            }
        }
        return out;
    }

    /** Fine black ink: outlines, and hatching whose strokes widen with the shadow, cross-hatched in the darkest parts. */
    static int[] pen(Scene sc, Params p) {
        int n = sc.w * sc.h;
        int[] out = new int[n];
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int ink = monoInk(0xFF17130F, sc, i, p);
                float t = darkness(sc, i, p, 0.36f, 1.02f) * 0.85f;
                float strokes = screen(tonalStrokes(x, y, sc, t, 40, 3.4f, 0.7f, 31, 0.35f),
                        tonalStrokes(x, y, sc, (t - 0.55f) * 2.2f, -50, 3.8f, 0.7f, 32, 0.35f));
                float dark = screen(strokes * 0.92f, sc.line[i] * 1.05f) * (1 - p.grain() / 100f * 0.2f * sc.tooth[i]);
                out[i] = mix(sc.paper[i], ink, dark * sc.mask[i]);
            }
        }
        return out;
    }

    /** Charcoal: a thumb-smudged tonal base, broad strokes broken by the paper's grain, soft dark outlines. */
    static int[] charcoal(Scene sc, Params p) {
        int n = sc.w * sc.h;
        float[] base = new float[n];
        for (int i = 0; i < n; i++) {
            base[i] = (float) Math.pow(darkness(sc, i, p, 0.22f, 0.97f), 0.9);
        }
        float[] smudge = blur(base, sc.w, sc.h, 2.2f * sc.s);
        int[] out = new int[n];
        float grain = p.grain() / 100f;
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int coal = monoInk(0xFF1E1B19, sc, i, p);
                float t = base[i];
                float strokes = tonalStrokes(x, y, sc, t, 62, 3.6f, 1.6f, 41, 1.0f);
                float tooth = 1 - grain * 0.7f * smooth(0.35f, 0.8f, sc.tooth[i]);
                float dark = screen(screen(smudge[i] * 0.55f, strokes * 0.6f * tooth), sc.line[i] * 0.75f);
                out[i] = mix(sc.paper[i], coal, Math.min(1f, dark) * sc.mask[i]);
            }
        }
        return out;
    }

    /** Ink wash: grey washes painted like the watercolour (pooling at their edges, granulating), with fine pen lines. */
    static int[] inkwash(Scene sc, Params p) {
        int n = sc.w * sc.h;
        float[] wash = new float[n];
        for (int i = 0; i < n; i++) {
            wash[i] = darkness(sc, i, p, 0.26f, 1f);
        }
        wash = blur(wash, sc.w, sc.h, 0.9f * sc.s);
        float[] edge = pooling(wash, sc.w, sc.h);
        int[] out = new int[n];
        float grain = p.grain() / 100f;
        int pen = 0xFF1C1915;
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int ink = monoInk(0xFF2E2A26, sc, i, p);
                float gran = (fbm(x / (1.3f * sc.s), y / (1.3f * sc.s), 51) - 0.5f) * 0.3f * grain;
                float bloom = 0.15f * smooth(0.55f, 0.9f, fbm(x / (16f * sc.s), y / (16f * sc.s), 52));
                float w = clampF01(wash[i] * 0.85f * (1 + gran) - bloom * wash[i] + edge[i] * 0.4f);
                int painted = multiply(sc.paper[i], mix(0xFFFFFFFF, ink, w));
                int lined = mix(painted, pen, sc.line[i] * 0.8f);
                out[i] = mix(sc.paper[i], lined, wetMask(sc, x, y, i));
            }
        }
        return out;
    }

    /** The ink for a monochrome look, tinted toward the scene's colour by the Colour slider. */
    static int monoInk(int ink, Scene sc, int i, Params p) {
        return p.color() <= 0 ? ink : mix(ink, scaleRgb(sc.col[i], 0.55f), p.color() / 100f);
    }

    /**
     * Hatching that carries tone in the width of its strokes (like an engraver): light tones get
     * thin lines, dark ones fat lines that close up. Strokes wobble, taper and break like a hand's.
     */
    static float tonalStrokes(int x, int y, Scene sc, float tone, float angleDeg, float spacing, float wobble, int seed, float soft) {
        if (tone <= 0.1f) {
            return 0; // the lightest tones stay bare paper
        }
        tone = clampF01(tone);
        float fx = x / sc.s, fy = y / sc.s;
        float bend = (fbm(fx / 90f, fy / 90f, seed + 5) - 0.5f) * 7f;
        double rad = Math.toRadians(angleDeg + bend);
        float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
        float along = -fx * s + fy * c, across = fx * c + fy * s;
        int rowGuess = (int) Math.floor(across / spacing);
        across += (vnoise(along / (spacing * 6f), rowGuess * 0.37f, seed) - 0.5f) * wobble * 2f;
        float u = across / spacing;
        int row = (int) Math.floor(u);
        float d = Math.abs(u - row - 0.5f) * spacing;
        float segLen = spacing * (7f + 6f * hash(row, 3, seed));
        float v = along + hash(row, 1, seed) * segLen * 3f;
        int seg = (int) Math.floor(v / segLen);
        float t = v / segLen - seg;
        if (tone < 0.85f && hash(row, seg, seed + 1) < 0.07f) {
            return 0; // where the hand lifted (dark areas close up regardless)
        }
        float half = Math.max(0.28f, tone * spacing * 0.42f); // never quite closes: lines stay visible
        float core = 1 - smooth(half - soft * 0.5f, half + soft * 0.5f + 0.25f, d);
        float taper = tone > 0.7f ? 1 : smooth(0f, 0.12f, t) * (1 - smooth(0.85f, 1f, t));
        float faint = Math.min(1f, (tone - 0.1f) * 3f + 0.25f); // the lightest strokes are lighter, not just thinner
        return core * (0.4f + 0.6f * taper) * faint * (0.8f + 0.2f * hash(row, seg, seed + 2));
    }

    /** Transparent pigment over light pencil: soft washes that pool, granulate and bloom. */
    static int[] watercolor(Scene sc, Params p) {
        int n = sc.w * sc.h;
        int[] pig = kuwahara(sc.col, sc.w, sc.h, Math.max(1, Math.round(2 * sc.s)));
        float vivid = 0.7f + p.color() / 100f * 0.7f;
        float[] lumB = new float[n];
        for (int i = 0; i < n; i++) {
            pig[i] = saturate(pig[i], vivid);
            lumB[i] = Palettes.lum(pig[i]) / 255f;
        }
        float[] soft = blur(lumB, sc.w, sc.h, 1.4f * sc.s);
        float[] edge = pooling(soft, sc.w, sc.h);
        int[] out = new int[n];
        float grain = p.grain() / 100f;
        int pencil = 0xFF4E463F;
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                // wet edges wander a little: sample the pigment from a nearby spot
                int dx = Math.round((fbm(x / (6f * sc.s), y / (6f * sc.s), 61) - 0.5f) * 3 * sc.s);
                int dy = Math.round((fbm(x / (6f * sc.s), y / (6f * sc.s), 62) - 0.5f) * 3 * sc.s);
                int j = clamp(y + dy, 0, sc.h - 1) * sc.w + clamp(x + dx, 0, sc.w - 1);
                int c = mix(lifted(pig[j], sc, j), 0xFFFFFFFF, 0.12f * (1 - sc.tone[j]));
                float gran = (fbm(x / (1.2f * sc.s), y / (1.2f * sc.s), 63) - 0.5f) * 0.3f * grain;
                float bloom = 0.25f * smooth(0.55f, 0.9f, fbm(x / (16f * sc.s), y / (16f * sc.s), 64));
                float strength = clampF01(0.82f + gran - bloom);
                int painted = multiply(sc.paper[i], mix(0xFFFFFFFF, c, strength));
                if (edge[j] > 0) {
                    painted = mix(painted, darkerRgb(painted, 0.85f), Math.min(1, edge[j] * 1.2f));
                }
                int withLines = mix(painted, pencil, sc.line[i] * 0.42f * (p.edge() / 50f));
                out[i] = mix(sc.paper[i], withLines, wetMask(sc, x, y, i));
            }
        }
        return out;
    }

    /** Flat, vivid marker colour laid in streaky passes, with bold ink outlines. */
    static int[] marker(Scene sc, Params p) {
        int n = sc.w * sc.h;
        int[] pig = kuwahara(sc.col, sc.w, sc.h, Math.max(1, Math.round(2 * sc.s)));
        float vivid = 0.8f + p.color() / 100f * 0.6f;
        int[] out = new int[n];
        int ink = 0xFF15120F;
        float sp = 5.5f * sc.s;
        float c30 = (float) Math.cos(Math.toRadians(28)), s30 = (float) Math.sin(Math.toRadians(28));
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int c = saturate(lifted(pig[i], sc, i), vivid);
                // markers come in a few values: lean the lightness toward steps, keep the hue
                float l = Palettes.lum(c) / 255f;
                float q = Math.round(l * 6) / 6f;
                c = scaleRgb(c, l <= 0.01f ? 1 : Math.min(1.5f, (0.3f * q + 0.7f * l) / l));
                float u = (x * c30 + y * s30) / sp;
                int row = (int) Math.floor(u);
                float f = u - row;
                float overlap = smooth(0.8f, 1f, f) * 0.18f; // where two passes overlap the ink doubles up
                float gap = (1 - l) < 0.35f ? smooth(0.0f, 0.12f, f) : 1f; // light passes leave slivers of paper
                float pass = (0.9f + 0.12f * hash(row, 0, 71)) * gap;
                int laid = multiply(sc.paper[i], mix(0xFFFFFFFF, c, Math.min(1f, pass)));
                laid = mix(laid, darkerRgb(laid, 0.8f), overlap);
                if (l > 0.9f) {
                    laid = mix(laid, sc.paper[i], smooth(0.9f, 0.97f, l)); // highlights left as bare paper
                }
                int lined = mix(laid, ink, Math.min(1f, sc.line[i] * 0.95f));
                out[i] = mix(sc.paper[i], lined, sc.mask[i]);
            }
        }
        return out;
    }

    /** Strokes of the scene's own colours, cross-hatched more where it's darker, over light graphite. */
    static int[] coloredPencil(Scene sc, Params p) {
        int n = sc.w * sc.h;
        float vivid = 0.8f + p.color() / 100f * 0.7f;
        float amt = 0.4f + p.hatch() / 100f * 1.0f;
        float[] angles = {38, -42, 75};
        float[] th = {0.0f, 0.3f, 0.58f};
        int[] out = new int[n];
        float grain = p.grain() / 100f;
        int graphite = 0xFF3C3A3E;
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int c = saturate(lifted(sc.col[i], sc, i), vivid);
                float t = clampF01(sc.tone[i] * amt + 0.15f + chroma(c) * 0.5f);
                float strokes = hatching(x, y, sc, t, angles, th, 2.6f, 0.8f + p.line() * 0.15f, 1.0f, 81);
                float tooth = 1 - grain * 0.55f * smooth(0.4f, 0.85f, sc.tooth[i]);
                int lead = darkerRgb(c, 1.05f - sc.tone[i] * 0.3f);
                int base = multiply(sc.paper[i], mix(0xFFFFFFFF, c, 0.22f)); // a light first layer
                int laid = multiply(base, mix(0xFFFFFFFF, lead, Math.min(1f, strokes * 0.9f) * tooth));
                int lined = mix(laid, graphite, sc.line[i] * 0.45f * tooth);
                out[i] = mix(sc.paper[i], lined, sc.mask[i]);
            }
        }
        return out;
    }

    /** Chalky, broad strokes of soft colour that break up on the paper's tooth. */
    static int[] pastel(Scene sc, Params p) {
        int n = sc.w * sc.h;
        float vivid = 0.8f + p.color() / 100f * 0.6f;
        float amt = 0.4f + p.hatch() / 100f * 0.9f;
        float[] angles = {55, -25, 10};
        float[] th = {0.0f, 0.25f, 0.55f};
        int[] pig = kuwahara(sc.col, sc.w, sc.h, Math.max(1, Math.round(2 * sc.s)));
        int[] out = new int[n];
        float grain = p.grain() / 100f;
        for (int y = 0; y < sc.h; y++) {
            for (int x = 0; x < sc.w; x++) {
                int i = y * sc.w + x;
                int c = mix(saturate(lifted(pig[i], sc, i), vivid), 0xFFFFFFFF, 0.1f);
                float t = clampF01(sc.tone[i] * amt + 0.1f + chroma(c) * 0.5f);
                float strokes = hatching(x, y, sc, t, angles, th, 3.2f, 1.7f + p.line() * 0.2f, 1.5f, 91);
                float tooth = 1 - grain * 0.6f * smooth(0.4f, 0.75f, sc.tooth[i]);
                int chalk = darkerRgb(c, 1.02f - sc.tone[i] * 0.3f);
                int base = mix(sc.paper[i], c, 0.32f * tooth);
                int laid = mix(base, chalk, Math.min(1f, strokes) * tooth * 0.9f);
                int lined = mix(laid, darkerRgb(c, 0.45f), sc.line[i] * 0.4f * tooth);
                out[i] = mix(sc.paper[i], lined, sc.mask[i]);
            }
        }
        return out;
    }

    // ---- strokes ----------------------------------------------------------------------------------

    /**
     * Hand hatching for a tone: each layer is a set of parallel strokes at its own angle that
     * fades in above its threshold, so light areas get one direction and dark ones cross-hatching.
     */
    static float hatching(int x, int y, Scene sc, float tone, float[] angles, float[] th, float spacing, float width, float wobble,
                          int seed) {
        float total = 0;
        for (int k = 0; k < angles.length; k++) {
            float a = smooth(th[k], th[k] + 0.2f, tone);
            if (a <= 0) {
                continue;
            }
            // each patch of the drawing leans a little differently, like a real hand moving across
            float bend = (fbm(x / (90f * sc.s), y / (90f * sc.s), seed + k * 7) - 0.5f) * 7f;
            float st = stroke(x / sc.s, y / sc.s, angles[k] + bend, spacing, width, wobble, seed + k * 13);
            total = screen(total, a * st);
        }
        return total;
    }

    /** One set of parallel hand-drawn strokes: 0..1 ink at (x, y), in units of a 360 px drawing. */
    static float stroke(float x, float y, float angleDeg, float spacing, float width, float wobble, int seed) {
        double rad = Math.toRadians(angleDeg);
        float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
        float along = -x * s + y * c;
        float across = x * c + y * s;
        int rowGuess = (int) Math.floor(across / spacing);
        across += (vnoise(along / (spacing * 6f), rowGuess * 0.37f, seed) - 0.5f) * wobble * 2f;
        float u = across / spacing;
        int row = (int) Math.floor(u);
        float d = Math.abs(u - row - 0.5f) * spacing; // distance from the stroke's middle
        float segLen = spacing * (6f + 5f * hash(row, 3, seed));
        float v = along + hash(row, 1, seed) * segLen * 3f;
        int seg = (int) Math.floor(v / segLen);
        float t = v / segLen - seg;
        if (hash(row, seg, seed + 1) < 0.12f) {
            return 0; // a gap where the pencil lifted
        }
        float half = width * 0.5f;
        float core = 1 - smooth(half - 0.3f, half + 0.55f, d);
        float taper = smooth(0f, 0.15f, t) * (1 - smooth(0.82f, 1f, t));
        float pressure = 0.65f + 0.35f * hash(row, seg, seed + 2);
        return core * (0.35f + 0.65f * taper) * pressure;
    }

    /** Darker rims where a wash changes value: pigment pools at the edge as it dries. */
    static float[] pooling(float[] wash, int w, int h) {
        float[] e = new float[w * h];
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                float gx = wash[i + 1] - wash[i - 1], gy = wash[i + w] - wash[i - w];
                e[i] = clampF01((float) Math.hypot(gx, gy) * 2.2f - 0.04f);
            }
        }
        return e;
    }

    /** The border for washes: like the deckle, but the paint creeps in unevenly. */
    static float wetMask(Scene sc, int x, int y, int i) {
        float m = sc.mask[i];
        float creep = fbm(x / (11f * sc.s), y / (11f * sc.s), 99);
        return clampF01(m * (0.85f + creep * 0.3f) - (1 - m) * 0.2f);
    }

    /** The scene's colour at the lightness the drawing reads it at: shadows open up, hue kept. */
    static int lifted(int c, Scene sc, int i) {
        float target = sc.lift[i] * 235f + 15f;
        float f = target / Math.max(18f, Palettes.lum(c));
        return scaleRgb(c, Math.max(0.75f, Math.min(2.4f, f)));
    }

    /** How colourful a colour is, 0..1. */
    static float chroma(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b))) / 255f;
    }

    static int tintMono(int ink, Params p) {
        return ink; // the scene's colour is mixed in per pixel by the caller where it applies
    }

    // ---- noise -------------------------------------------------------------------------------------

    /** Deterministic 0..1 noise for a pixel. */
    public static float hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    /** Smooth value noise, 0..1. */
    static float vnoise(float x, float y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        float sx = fx * fx * (3 - 2 * fx), sy = fy * fy * (3 - 2 * fy);
        float a = hash(x0, y0, seed), b = hash(x0 + 1, y0, seed), c = hash(x0, y0 + 1, seed), d = hash(x0 + 1, y0 + 1, seed);
        return a + (b - a) * sx + (c - a) * sy + (a - b - c + d) * sx * sy;
    }

    /** Three octaves of value noise, 0..1. */
    static float fbm(float x, float y, int seed) {
        return (vnoise(x, y, seed) * 0.57f + vnoise(x * 2.03f, y * 2.03f, seed + 1) * 0.29f + vnoise(x * 4.1f, y * 4.1f, seed + 2) * 0.14f);
    }

    // ---- image helpers -------------------------------------------------------------------------------

    static float[] blur(float[] src, int w, int h, float sigma) {
        int r = Math.max(1, (int) Math.ceil(sigma * 2.5f));
        float[] kernel = new float[r * 2 + 1];
        float sum = 0;
        for (int i = -r; i <= r; i++) {
            kernel[i + r] = (float) Math.exp(-(i * i) / (2 * sigma * sigma));
            sum += kernel[i + r];
        }
        for (int i = 0; i < kernel.length; i++) {
            kernel[i] /= sum;
        }
        float[] tmp = new float[src.length], out = new float[src.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float acc = 0;
                for (int k = -r; k <= r; k++) {
                    acc += src[y * w + clamp(x + k, 0, w - 1)] * kernel[k + r];
                }
                tmp[y * w + x] = acc;
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float acc = 0;
                for (int k = -r; k <= r; k++) {
                    acc += tmp[clamp(y + k, 0, h - 1) * w + x] * kernel[k + r];
                }
                out[y * w + x] = acc;
            }
        }
        return out;
    }

    static float[] dilate(float[] src, int w, int h) {
        float[] out = new float[src.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float m = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        m = Math.max(m, src[clamp(y + dy, 0, h - 1) * w + clamp(x + dx, 0, w - 1)]);
                    }
                }
                out[y * w + x] = m;
            }
        }
        return out;
    }

    /**
     * Kuwahara filter: each pixel takes the mean colour of whichever of its four neighbouring
     * squares is most even. Flattens texture into painterly patches but keeps edges sharp.
     */
    static int[] kuwahara(int[] col, int w, int h, int r) {
        int W = w + 1;
        long[] sr = new long[W * (h + 1)], sg = new long[W * (h + 1)], sb = new long[W * (h + 1)], sl = new long[W * (h + 1)], sl2 = new long[W * (h + 1)];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = col[y * w + x];
                int rr = (c >> 16) & 255, gg = (c >> 8) & 255, bb = c & 255, l = (rr * 299 + gg * 587 + bb * 114) / 1000;
                int i = (y + 1) * W + x + 1, up = y * W + x + 1, left = (y + 1) * W + x, ul = y * W + x;
                sr[i] = rr + sr[up] + sr[left] - sr[ul];
                sg[i] = gg + sg[up] + sg[left] - sg[ul];
                sb[i] = bb + sb[up] + sb[left] - sb[ul];
                sl[i] = l + sl[up] + sl[left] - sl[ul];
                sl2[i] = (long) l * l + sl2[up] + sl2[left] - sl2[ul];
            }
        }
        int[] out = new int[w * h];
        int[][] quads = {{-r, -r, 0, 0}, {0, -r, r, 0}, {-r, 0, 0, r}, {0, 0, r, r}};
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double best = Double.MAX_VALUE;
                int bestC = col[y * w + x];
                for (int[] q : quads) {
                    int x0 = clamp(x + q[0], 0, w - 1), y0 = clamp(y + q[1], 0, h - 1), x1 = clamp(x + q[2], 0, w - 1), y1 = clamp(y + q[3], 0, h - 1);
                    int n = (x1 - x0 + 1) * (y1 - y0 + 1);
                    long l = rect(sl, W, x0, y0, x1, y1), l2 = rect(sl2, W, x0, y0, x1, y1);
                    double mean = (double) l / n, var = (double) l2 / n - mean * mean;
                    if (var < best) {
                        best = var;
                        bestC = 0xFF000000 | (int) (rect(sr, W, x0, y0, x1, y1) / n) << 16 | (int) (rect(sg, W, x0, y0, x1, y1) / n) << 8
                                | (int) (rect(sb, W, x0, y0, x1, y1) / n);
                    }
                }
                out[y * w + x] = bestC;
            }
        }
        return out;
    }

    private static long rect(long[] s, int W, int x0, int y0, int x1, int y1) {
        return s[(y1 + 1) * W + x1 + 1] - s[y0 * W + x1 + 1] - s[(y1 + 1) * W + x0] + s[y0 * W + x0];
    }

    static int percentile(int[] hist, int total, float q) {
        int want = (int) (total * q), seen = 0;
        for (int i = 0; i < 256; i++) {
            seen += hist[i];
            if (seen >= want) {
                return i;
            }
        }
        return 255;
    }

    static float smooth(float e0, float e1, float v) {
        float t = clampF01((v - e0) / (e1 - e0));
        return t * t * (3 - 2 * t);
    }

    /** Two inks over each other: 1 - (1 - a)(1 - b). */
    static float screen(float a, float b) {
        return 1 - (1 - clampF01(a)) * (1 - clampF01(b));
    }

    static int multiply(int a, int b) {
        int r = ((a >> 16) & 255) * ((b >> 16) & 255) / 255, g = ((a >> 8) & 255) * ((b >> 8) & 255) / 255, bl = (a & 255) * (b & 255) / 255;
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    static int saturate(int c, float s) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        float l = 0.299f * r + 0.587f * g + 0.114f * b;
        return 0xFF000000 | clamp(Math.round(l + (r - l) * s), 0, 255) << 16 | clamp(Math.round(l + (g - l) * s), 0, 255) << 8
                | clamp(Math.round(l + (b - l) * s), 0, 255);
    }

    static int darkerRgb(int c, float f) {
        return scaleRgb(c, f);
    }

    static int scaleRgb(int c, float f) {
        return 0xFF000000 | clamp(Math.round(((c >> 16) & 255) * f), 0, 255) << 16 | clamp(Math.round(((c >> 8) & 255) * f), 0, 255) << 8
                | clamp(Math.round((c & 255) * f), 0, 255);
    }

    public static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** {@code top} over {@code under}, alpha compositing. */
    public static int over(int under, int top) {
        int at = top >>> 24, au = under >>> 24;
        if (at == 255 || au == 0) {
            return top;
        }
        if (at == 0) {
            return under;
        }
        int a = at + au * (255 - at) / 255;
        int r = (((top >> 16) & 255) * at + ((under >> 16) & 255) * au * (255 - at) / 255) / a;
        int g = (((top >> 8) & 255) * at + ((under >> 8) & 255) * au * (255 - at) / 255) / a;
        int b = ((top & 255) * at + (under & 255) * au * (255 - at) / 255) / a;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static float clampF01(float v) {
        return Math.max(0, Math.min(1, v));
    }

    static int pct(int v) {
        return clamp(v, 0, 100);
    }
}
