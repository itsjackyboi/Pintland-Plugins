package com.pintland.log.common;

/**
 * The camera's exposure. Minecraft at night (and in caves) is far darker than any real camera
 * would record, so a dark frame is brightened the way a long exposure would: in linear light,
 * with a soft shoulder so torches and the moon don't burn out, and a cool moonlit tint that grows
 * with how much it had to brighten, so a night shot is easy to see but still reads as night.
 *
 * <p>With the flash on, a bright pool of light falls on what's in front of the lens and fades
 * towards the edges, over a gentler base exposure, so the distance stays dark like a real flash.
 */
public final class Exposure {
    private Exposure() {}

    /** Frames brighter than this (mean brightness, 0 to 1) are left exactly as they are. */
    static final double BRIGHT_ENOUGH = 0.30;
    static final double TARGET = 0.47, FLASH_BASE_TARGET = 0.20, MAX_GAIN = 64;

    /** Mean perceived brightness, 0 to 1. */
    public static double meanLuma(int[] argb) {
        double sum = 0;
        for (int c : argb) {
            sum += luma(c);
        }
        return argb.length == 0 ? 0 : sum / argb.length;
    }

    private static double luma(int c) {
        return (0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255)) / 255.0;
    }

    private static double toLin(int v) {
        return Math.pow(v / 255.0, 2.2);
    }

    private static int toSrgb(double lin) {
        return (int) Math.round(Math.pow(Math.max(0, Math.min(1, lin)), 1 / 2.2) * 255);
    }

    /** Expose a captured frame (a new array; the input is untouched). */
    public static int[] apply(int[] argb, int w, int h, boolean flash) {
        double mean = meanLuma(argb);
        if (!flash && mean >= BRIGHT_ENOUGH) {
            return argb.clone();
        }
        double meanLin = 0;
        for (int c : argb) {
            meanLin += 0.2126 * toLin((c >> 16) & 255) + 0.7152 * toLin((c >> 8) & 255) + 0.0722 * toLin(c & 255);
        }
        meanLin = Math.max(1e-5, meanLin / Math.max(1, argb.length));
        double target = Math.pow(flash ? FLASH_BASE_TARGET : TARGET, 2.2);
        double gain = Math.max(1, Math.min(MAX_GAIN, target / meanLin));
        // the tint grows with how far it had to push: none at dusk, a soft blue by full night
        double night = Math.max(0, Math.min(1, (Math.log(gain) / Math.log(2) - 1) / 3.5)) * (flash ? 0.5 : 1);
        int[] out = new int[argb.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x, c = argb[i];
                double g = gain;
                if (flash) {
                    double dx = (x + 0.5) / w - 0.5, dy = (y + 0.5) / h - 0.55;
                    g *= 1 + 7 * Math.exp(-(dx * dx + dy * dy) / 0.06);
                }
                double r = shoulder(toLin((c >> 16) & 255) * g);
                double gg = shoulder(toLin((c >> 8) & 255) * g);
                double b = shoulder(toLin(c & 255) * g);
                double l = 0.2126 * r + 0.7152 * gg + 0.0722 * b;
                double desat = 0.25 * night; // colour fades in moonlight
                r = r + (l - r) * desat;
                gg = gg + (l - gg) * desat;
                b = b + (l - b) * desat;
                r *= 1 - 0.14 * night;
                gg *= 1 - 0.03 * night;
                b *= 1 + 0.16 * night;
                if (flash) {
                    r *= 1.03; // a flash is a touch warm
                }
                out[i] = (c & 0xFF000000) | toSrgb(r) << 16 | toSrgb(gg) << 8 | toSrgb(b);
            }
        }
        return out;
    }

    /** A soft shoulder: dark tones scale straight up, bright ones roll off before white. */
    private static double shoulder(double x) {
        double white = 1.6;
        return x * (1 + x / (white * white)) / (1 + x);
    }
}
