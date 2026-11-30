package com.pintland.log.common;

/**
 * A tiny 3x5 block letter font for words written on sketches, drawn straight into the pixels so
 * the client, the server's export and every other player see exactly the same lettering. Very
 * much in keeping with a blocky world. Lower case is drawn as upper case.
 */
public final class PixelFont {
    private PixelFont() {}

    private static final String CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,!?'-:()/&+ ";
    /** Five rows of three bits for each character, top row first. */
    private static final int[][] GLYPHS = {
            {7, 5, 7, 5, 5}, {6, 5, 6, 5, 6}, {7, 4, 4, 4, 7}, {6, 5, 5, 5, 6}, {7, 4, 6, 4, 7}, {7, 4, 6, 4, 4},
            {7, 4, 5, 5, 7}, {5, 5, 7, 5, 5}, {7, 2, 2, 2, 7}, {1, 1, 1, 5, 7}, {5, 5, 6, 5, 5}, {4, 4, 4, 4, 7},
            {5, 7, 7, 5, 5}, {6, 5, 5, 5, 5}, {7, 5, 5, 5, 7}, {7, 5, 7, 4, 4}, {7, 5, 5, 7, 1}, {7, 5, 6, 5, 5},
            {7, 4, 7, 1, 7}, {7, 2, 2, 2, 2}, {5, 5, 5, 5, 7}, {5, 5, 5, 5, 2}, {5, 5, 7, 7, 5}, {5, 5, 2, 5, 5},
            {5, 5, 7, 2, 2}, {7, 1, 2, 4, 7}, {7, 5, 5, 5, 7}, {2, 6, 2, 2, 7}, {7, 1, 7, 4, 7}, {7, 1, 3, 1, 7},
            {5, 5, 7, 1, 1}, {7, 4, 7, 1, 7}, {7, 4, 7, 5, 7}, {7, 1, 1, 1, 1}, {7, 5, 7, 5, 7}, {7, 5, 7, 1, 7},
            {0, 0, 0, 0, 2}, {0, 0, 0, 2, 4}, {2, 2, 2, 0, 2}, {7, 1, 3, 0, 2}, {2, 2, 0, 0, 0}, {0, 0, 7, 0, 0},
            {0, 2, 0, 2, 0}, {1, 2, 2, 2, 1}, {4, 2, 2, 2, 4}, {1, 1, 2, 4, 4}, {2, 5, 2, 5, 3}, {0, 2, 7, 2, 0},
            {0, 0, 0, 0, 0}};

    public static int width(String text, int size) {
        return text == null ? 0 : text.length() * 4 * size;
    }

    public static void draw(int[] px, int w, int h, int x, int y, String text, int color, int size) {
        if (text == null) {
            return;
        }
        String t = text.toUpperCase(java.util.Locale.ROOT);
        for (int c = 0; c < t.length(); c++) {
            int idx = CHARS.indexOf(t.charAt(c));
            int[] g = GLYPHS[idx < 0 ? CHARS.length() - 1 : idx];
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if ((g[row] >> (2 - col) & 1) == 0) {
                        continue;
                    }
                    for (int dy = 0; dy < size; dy++) {
                        for (int dx = 0; dx < size; dx++) {
                            int xx = x + (c * 4 + col) * size + dx, yy = y + row * size + dy;
                            if (xx >= 0 && yy >= 0 && xx < w && yy < h) {
                                px[yy * w + xx] = color;
                            }
                        }
                    }
                }
            }
        }
    }
}
