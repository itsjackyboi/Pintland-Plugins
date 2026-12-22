package com.pintland.minigameshub.api;

import org.bukkit.Location;
import org.bukkit.World;

/** A block position packed into one long, as used by {@link PlayArea#spots()}. */
public final class Spot {

    private Spot() {}

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int y(long p) {
        return (int) (p << 52 >> 52);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    /** The middle of the block, at foot height. */
    public static Location location(World world, long p) {
        return new Location(world, x(p) + 0.5, y(p), z(p) + 0.5);
    }
}
