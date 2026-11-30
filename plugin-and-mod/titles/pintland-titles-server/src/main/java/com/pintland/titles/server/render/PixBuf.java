package com.pintland.titles.server.render;

import java.awt.image.BufferedImage;

/** A pixel buffer: set() paints one pixel, blending when alpha is under 255 (as the editor's pixBuf). */
final class PixBuf {
    private static final int GW = CardRenderer.GW, GH = CardRenderer.GH;
    final int[] d = new int[GW * GH];

    void set(int px, int py, String hex) {
        set(px, py, hex, 255);
    }

    void set(int px, int py, String hex, int a) {
        if (px < 0 || py < 0 || px >= GW || py >= GH) return;
        int c = Pix.rgb(hex), r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255, i = py * GW + px, cur = d[i], ca = cur >>> 24;
        if (a >= 255 || ca == 0) {
            d[i] = (a << 24) | c;
            return;
        }
        double sa = a / 255.0, da = ca / 255.0, oa = sa + da * (1 - sa);
        int nr = (int) Math.round((r * sa + ((cur >> 16) & 255) * da * (1 - sa)) / oa);
        int ng = (int) Math.round((g * sa + ((cur >> 8) & 255) * da * (1 - sa)) / oa);
        int nb = (int) Math.round((b * sa + (cur & 255) * da * (1 - sa)) / oa);
        d[i] = ((int) Math.round(oa * 255) << 24) | (nr << 16) | (ng << 8) | nb;
    }

    BufferedImage done() {
        return Pix.fromPixels(GW, GH, d);
    }
}
