package com.pintland.log.common;

/**
 * The colours the journal draws with. The sixteen dye colours are Minecraft's own dye tints, so a
 * pigment looks like the dye it came from; the inks are the period ones the book always had.
 */
public final class Palettes {
    private Palettes() {}

    /** Dye ids in Minecraft's order, matching {@link #DYES}. */
    public static final String[] DYE_IDS = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
    public static final int[] DYES = {0xFFF9FFFE, 0xFFF9801D, 0xFFC74EBD, 0xFF3AB3DA, 0xFFFED83D, 0xFF80C71F, 0xFFF38BAA,
            0xFF474F52, 0xFF9D9D97, 0xFF169C9C, 0xFF8932B8, 0xFF3C44AA, 0xFF835432, 0xFF5E7C16, 0xFFB02E26, 0xFF1D1D21};

    /** Always available: iron-gall black, sepia, red, blue-black, green. */
    public static final int[] INKS = {0xFF2A1A10, 0xFF5A3A1E, 0xFF8C1E14, 0xFF1F3F6B, 0xFF2F5A2A};

    /**
     * Special pigments and the item that unlocks each: lapis ultramarine, cocoa umber, glow ink
     * (stays bright on a dark page), gold leaf.
     */
    public static final String[] SPECIAL_IDS = {"ultramarine", "umber", "glow", "gold_leaf"};
    public static final String[] SPECIAL_ITEMS = {"minecraft:lapis_lazuli", "minecraft:cocoa_beans", "minecraft:glow_ink_sac", "minecraft:gold_ingot"};
    public static final int[] SPECIALS = {0xFF26489E, 0xFF5C3A1A, 0xFF4EE8C9, 0xFFD4A82C};

    /** A few of the map item's base colours, for the blocky "map" look. */
    public static final int[] MAP = {0xFF7FB238, 0xFFF7E9A3, 0xFFC7C7C7, 0xFFFF0000, 0xFFA0A0FF, 0xFFA7A7A7, 0xFF007C00,
            0xFFFFFFFF, 0xFFA4A8B8, 0xFF976D4D, 0xFF707070, 0xFF4040FF, 0xFF8F7748, 0xFFFFFCF5, 0xFFD87F33, 0xFF6699D8,
            0xFFE5E533, 0xFF4C4C4C, 0xFF664C33, 0xFF667F33, 0xFF993333, 0xFF191919, 0xFF5CDBD5, 0xFF81562F, 0xFF703919};

    /** Nearest colour in a palette (simple RGB distance; fine at pixel scale). */
    public static int nearest(int argb, int[] palette) {
        int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        int best = palette[0];
        long bestD = Long.MAX_VALUE;
        for (int c : palette) {
            int dr = r - ((c >> 16) & 255), dg = g - ((c >> 8) & 255), db = b - (c & 255);
            long d = 3L * dr * dr + 4L * dg * dg + 2L * db * db;
            if (d < bestD) {
                bestD = d;
                best = c;
            }
        }
        return (argb & 0xFF000000) | (best & 0xFFFFFF);
    }

    /** The map palette with its three shades, as the map item draws them. */
    public static int[] mapShades() {
        int[] out = new int[MAP.length * 3];
        int[] mul = {180, 220, 255};
        for (int i = 0; i < MAP.length; i++) {
            for (int s = 0; s < 3; s++) {
                int c = MAP[i];
                int r = ((c >> 16) & 255) * mul[s] / 255, g = ((c >> 8) & 255) * mul[s] / 255, b = (c & 255) * mul[s] / 255;
                out[i * 3 + s] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        return out;
    }

    public static int lum(int c) {
        return (((c >> 16) & 255) * 299 + ((c >> 8) & 255) * 587 + (c & 255) * 114) / 1000;
    }
}
