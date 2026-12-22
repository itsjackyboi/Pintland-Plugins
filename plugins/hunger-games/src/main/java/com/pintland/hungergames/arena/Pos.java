package com.pintland.hungergames.arena;

/** Packs a block position into one long (same layout as vanilla's BlockPos: 26 bits x, 26 bits z, 12 bits y). */
public final class Pos {

    private Pos() {}

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    public static int y(long p) {
        return (int) (p << 52 >> 52);
    }

    public static String format(long p) {
        return x(p) + ", " + y(p) + ", " + z(p);
    }
}
