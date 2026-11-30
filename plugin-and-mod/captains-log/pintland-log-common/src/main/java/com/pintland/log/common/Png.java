package com.pintland.log.common;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/** A small PNG writer (no external libraries): cosmetics, photos and sketches. */
public final class Png {
    private Png() {}

    public static byte[] encode(int w, int h, int[] argb) {
        boolean opaque = true;
        for (int c : argb) {
            if ((c >>> 24) != 255) {
                opaque = false;
                break;
            }
        }
        int bpp = opaque ? 3 : 4; // photos and sketches are opaque: RGB is a quarter smaller
        int stride = w * bpp;
        byte[] prev = new byte[stride], cur = new byte[stride], best = new byte[stride], trial = new byte[stride];
        ByteArrayOutputStream raw = new ByteArrayOutputStream(h * (stride + 1));
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x], o = x * bpp;
                cur[o] = (byte) (c >> 16);
                cur[o + 1] = (byte) (c >> 8);
                cur[o + 2] = (byte) c;
                if (bpp == 4) {
                    cur[o + 3] = (byte) (c >>> 24);
                }
            }
            // Each row gets the PNG filter that leaves the smallest numbers (the usual heuristic):
            // neighbouring pixels in a picture are alike, so differences compress far better.
            int bestType = 0;
            long bestScore = Long.MAX_VALUE;
            for (int type = 0; type <= 4; type++) {
                long score = 0;
                for (int i = 0; i < stride; i++) {
                    int a = i >= bpp ? cur[i - bpp] & 255 : 0, b = prev[i] & 255, c = i >= bpp ? prev[i - bpp] & 255 : 0;
                    int pred = switch (type) {
                        case 1 -> a;
                        case 2 -> b;
                        case 3 -> (a + b) >> 1;
                        case 4 -> paeth(a, b, c);
                        default -> 0;
                    };
                    byte v = (byte) ((cur[i] & 255) - pred);
                    trial[i] = v;
                    score += Math.abs((int) v);
                }
                if (score < bestScore) {
                    bestScore = score;
                    bestType = type;
                    System.arraycopy(trial, 0, best, 0, stride);
                }
            }
            raw.write(bestType);
            raw.write(best, 0, stride);
            byte[] t = prev;
            prev = cur;
            cur = t;
        }
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(raw.toByteArray());
        d.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) {
            z.write(buf, 0, d.deflate(buf));
        }
        d.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        ByteBuffer ihdr = ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) 8).put((byte) (opaque ? 2 : 6))
                .put((byte) 0).put((byte) 0).put((byte) 0);
        chunk(out, "IHDR", ihdr.array());
        chunk(out, "IDAT", z.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
        return pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
    }

    /** A picture encoded to fit a size limit, and the size it ended up. */
    public record Fitted(byte[] png, int w, int h) {}

    /**
     * Encode a picture no bigger than {@code maxBytes}, so the server never refuses it. First the
     * finest colour detail goes (invisible on a sketch's paper grain), then the picture shrinks a
     * little at a time. Returns the smallest attempt if even the floor size will not fit.
     */
    public static Fitted encodeFitting(int w, int h, int[] argb, int maxBytes) {
        byte[] png = encode(w, h, argb);
        if (png.length <= maxBytes) {
            return new Fitted(png, w, h);
        }
        for (int bits = 1; bits <= 3; bits++) {
            png = encode(w, h, posterize(argb, bits));
            if (png.length <= maxBytes) {
                return new Fitted(png, w, h);
            }
        }
        int[] px = posterize(argb, 3);
        int cw = w, ch = h;
        while (cw > 96 && ch > 72) {
            int nw = Math.max(96, cw * 85 / 100), nh = Math.max(1, Math.round(ch * (nw / (float) cw)));
            px = shrink(px, cw, ch, nw, nh);
            cw = nw;
            ch = nh;
            png = encode(cw, ch, px);
            if (png.length <= maxBytes) {
                break;
            }
        }
        return new Fitted(png, cw, ch);
    }

    /** Drop the lowest {@code bits} of each channel (alpha untouched). */
    static int[] posterize(int[] argb, int bits) {
        int mask = (0xFF << bits) & 0xFF, half = bits == 0 ? 0 : 1 << (bits - 1);
        int[] out = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            int r = Math.min(255, (((c >> 16) & 255) & mask) + half);
            int g = Math.min(255, (((c >> 8) & 255) & mask) + half);
            int b = Math.min(255, ((c & 255) & mask) + half);
            out[i] = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    /** Box-filter downscale. */
    static int[] shrink(int[] src, int sw, int sh, int dw, int dh) {
        int[] out = new int[dw * dh];
        for (int y = 0; y < dh; y++) {
            int y0 = y * sh / dh, y1 = Math.max(y0 + 1, (y + 1) * sh / dh);
            for (int x = 0; x < dw; x++) {
                int x0 = x * sw / dw, x1 = Math.max(x0 + 1, (x + 1) * sw / dw);
                long a = 0, r = 0, g = 0, b = 0;
                int n = 0;
                for (int yy = y0; yy < y1; yy++) {
                    for (int xx = x0; xx < x1; xx++) {
                        int c = src[yy * sw + xx];
                        a += c >>> 24;
                        r += (c >> 16) & 255;
                        g += (c >> 8) & 255;
                        b += c & 255;
                        n++;
                    }
                }
                out[y * dw + x] = (int) (a / n) << 24 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            }
        }
        return out;
    }

    /** Width and height from a PNG's header, or null if the bytes are not a PNG. */
    public static int[] dimensions(byte[] png) {
        if (png == null || png.length < 33 || (png[0] & 255) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G'
                || png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R') {
            return null;
        }
        ByteBuffer b = ByteBuffer.wrap(png, 16, 8);
        int w = b.getInt(), h = b.getInt();
        return w > 0 && h > 0 ? new int[] {w, h} : null;
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        out.writeBytes(t);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }
}
