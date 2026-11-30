package com.pintland.log.server.scrap;

import java.util.Random;

/**
 * Where a message in a bottle washes up: a shore block (land touching surface water, open sky
 * above) between 50 and 100 blocks from where it was thrown. Pure, so the ring and the shore
 * rule are unit-tested with a fake world.
 */
public final class ShoreFinder {
    private ShoreFinder() {}

    public static final int MIN = 50, MAX = 100;

    /** What the finder needs to know about the world at a column. */
    public interface World {
        /** The top block's height, or Integer.MIN_VALUE if the column can't be read. */
        int topY(int x, int z);

        /** True if the top block here is land a bottle could rest on (sand, gravel, grass...). */
        boolean isLand(int x, int z);

        /** True if the top block here is water. */
        boolean isWater(int x, int z);
    }

    public record Spot(int x, int y, int z, boolean shore) {}

    /**
     * Up to {@code attempts} random columns in the ring; the first true shore wins. If none is
     * found, the first dry land in the ring is used, so a bottle always washes up somewhere.
     * Returns null only when the ring is all water or unreadable.
     */
    public static Spot find(int ox, int oz, Random rnd, World w, int attempts) {
        Spot dry = null;
        for (int i = 0; i < attempts; i++) {
            double angle = rnd.nextDouble() * Math.PI * 2;
            double dist = MIN + rnd.nextDouble() * (MAX - MIN);
            int x = ox + (int) Math.round(Math.cos(angle) * dist), z = oz + (int) Math.round(Math.sin(angle) * dist);
            double d = Math.hypot(x - ox, z - oz);
            if (d < MIN || d > MAX) {
                continue; // rounding pushed it out of the ring
            }
            int y = w.topY(x, z);
            if (y == Integer.MIN_VALUE || !w.isLand(x, z)) {
                continue;
            }
            boolean shore = w.isWater(x + 1, z) || w.isWater(x - 1, z) || w.isWater(x, z + 1) || w.isWater(x, z - 1);
            if (shore) {
                return new Spot(x, y + 1, z, true);
            }
            if (dry == null) {
                dry = new Spot(x, y + 1, z, false);
            }
        }
        return dry;
    }
}
