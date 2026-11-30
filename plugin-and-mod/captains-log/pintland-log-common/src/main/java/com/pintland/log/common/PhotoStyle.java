package com.pintland.log.common;

/**
 * Camera photos and uploaded pictures, developed in a film look and framed. Pure Java and
 * deterministic: the client shows exactly what the server stores.
 */
public final class PhotoStyle {
    private PhotoStyle() {}

    public static final String[] IDS = {"instant", "tintype", "bw", "postcard", "blockprint", "plain"};
    public static final String[] NAMES = {"Instant photo", "Tintype", "Black and white", "Postcard", "Block print", "Plain"};
    public static final String[] SHAPES = {"square", "4:3", "wide", "portrait"};

    /** All 0 to 100; {@code pixel} 1 to 6 (block size). */
    public record Params(int warmth, int fade, int contrast, int grain, int vignette, int pixel) {
        public static Params defaults(String style) {
            return switch (style) {
                case "instant" -> new Params(60, 35, 50, 10, 15, 1);
                case "tintype" -> new Params(50, 10, 65, 25, 70, 1);
                case "bw" -> new Params(50, 5, 60, 15, 20, 1);
                case "postcard" -> new Params(58, 20, 55, 5, 10, 1);
                case "blockprint" -> new Params(50, 0, 55, 0, 0, 3);
                default -> new Params(50, 0, 50, 0, 0, 1);
            };
        }
    }

    public record Result(int w, int h, int[] argb) {}

    /** Aspect of the picture area, width over height. */
    public static double aspect(String shape) {
        return switch (shape == null ? "" : shape) {
            case "square" -> 1.0;
            case "wide" -> 16 / 9.0;
            case "portrait" -> 3 / 4.0;
            default -> 4 / 3.0;
        };
    }

    /**
     * Develop and frame. {@code longSide} is the picture area's longer side (the frame adds a
     * little); the result is at most 320 pixels on its long side.
     */
    public static Result render(String style, Params p, int[] src, int srcW, int srcH, String shape, int longSide) {
        double ar = aspect(shape);
        int[] border = border(style); // left, top, right, bottom
        int maxArea = Math.min(longSide, 320 - Math.max(border[0] + border[2], border[1] + border[3]));
        int iw = ar >= 1 ? maxArea : (int) Math.round(maxArea * ar);
        int ih = ar >= 1 ? (int) Math.round(maxArea / ar) : maxArea;
        int[] img = Looks.resample(src, srcW, srcH, iw, ih);
        develop(style, p, img, iw, ih);
        int w = iw + border[0] + border[2], h = ih + border[1] + border[3];
        int[] out = new int[w * h];
        int frame = frameColor(style);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int ix = x - border[0], iy = y - border[1];
                int c = ix >= 0 && iy >= 0 && ix < iw && iy < ih ? img[iy * iw + ix] : frame;
                if ("postcard".equals(style) && deckled(x, y, w, h)) {
                    c = 0;
                }
                if ("tintype".equals(style) && (ix < 0 || iy < 0 || ix >= iw || iy >= ih)) {
                    c = Looks.mix(frame, 0xFFB8B4A8, Looks.hash(x, y, 5) * 0.35f); // silvered, uneven edge
                }
                out[y * w + x] = c;
            }
        }
        return new Result(w, h, out);
    }

    static int[] border(String style) {
        return switch (style) {
            case "instant" -> new int[] {10, 10, 10, 34};
            case "tintype" -> new int[] {7, 7, 7, 7};
            case "postcard" -> new int[] {9, 9, 9, 9};
            default -> new int[] {0, 0, 0, 0};
        };
    }

    static int frameColor(String style) {
        return switch (style) {
            case "instant" -> 0xFFF4F1EA;
            case "tintype" -> 0xFF2A2420;
            case "postcard" -> 0xFFEDE3CC;
            default -> 0xFFFFFFFF;
        };
    }

    private static boolean deckled(int x, int y, int w, int h) {
        int d = Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y));
        return d < 2 && Looks.hash(x / 2, y / 2, 9) < (d == 0 ? 0.7f : 0.3f);
    }

    /** Colour work on the picture area, in place. */
    static void develop(String style, Params p, int[] img, int w, int h) {
        float k = 0.5f + p.contrast() / 50f;
        float warm = (p.warmth() - 50) / 50f;
        float fade = p.fade() / 100f;
        int[] dyes = Palettes.DYES;
        int px = Math.max(1, Math.min(6, p.pixel()));
        if (px > 1) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    img[y * w + x] = img[Math.min(h - 1, y / px * px) * w + Math.min(w - 1, x / px * px)];
                }
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int c = img[i];
                float r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                r = (r - 128) * k + 128;
                g = (g - 128) * k + 128;
                b = (b - 128) * k + 128;
                r += warm * 22;
                b -= warm * 22;
                float l = 0.299f * r + 0.587f * g + 0.114f * b;
                switch (style) {
                    case "bw" -> r = g = b = l;
                    case "tintype" -> {
                        r = l * 1.07f + 12;
                        g = l * 0.93f + 4;
                        b = l * 0.78f;
                    }
                    case "instant" -> { // a little cyan in the shadows, soft
                        r = r * 0.95f + 6;
                        b = b * 0.95f + 10 * (1 - l / 255f);
                    }
                    default -> { }
                }
                // fade: lift the blacks and drain a little colour
                r = r * (1 - fade * 0.35f) + fade * 0.3f * 230 + (l - r) * fade * 0.3f;
                g = g * (1 - fade * 0.35f) + fade * 0.3f * 225 + (l - g) * fade * 0.3f;
                b = b * (1 - fade * 0.35f) + fade * 0.3f * 210 + (l - b) * fade * 0.3f;
                if (p.grain() > 0) {
                    float n = (Looks.hash(x, y, 21) - 0.5f) * p.grain() * 0.9f;
                    r += n;
                    g += n;
                    b += n;
                }
                if (p.vignette() > 0) {
                    float dx = (x - w / 2f) / (w / 2f), dy = (y - h / 2f) / (h / 2f);
                    float v = 1 - Math.max(0, dx * dx + dy * dy - 0.35f) * p.vignette() / 110f;
                    r *= v;
                    g *= v;
                    b *= v;
                }
                int out = 0xFF000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
                if ("blockprint".equals(style)) {
                    out = Palettes.nearest(out, dyes);
                }
                img[i] = out;
            }
        }
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }
}
