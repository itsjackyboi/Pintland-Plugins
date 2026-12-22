package com.pintland.hungergames.loot;

import java.util.Random;

/**
 * Decides which loot tier a scattered chest gets from where it stands. The starter chests at the
 * start point and supply drops are always {@link LootTier#CENTER}; this is only asked about the random
 * chests spread across the arena when the round starts.
 */
public final class LootZones {

    /** How far either side of the edge the two tiers mix, as a share of the way to the border. */
    private static final double BLEND = 0.08;

    private LootZones() {}

    /**
     * @param dx         blocks east (+) or west (-) of the start point
     * @param dz         blocks south (+) or north (-) of the start point
     * @param halfSize   half the starting border's side length (the border is a square)
     * @param middleRing chests.middleRing from config.yml
     * @param rnd        the round's random source
     * @return MIDDLE or OUTER (CENTER is kept for the starter chests and supply drops)
     */
    public static LootTier tierFor(double dx, double dz, double halfSize, double middleRing, Random rnd) {
        // Measured like the border itself, as a square, so a chest beside the border is never MIDDLE.
        double out = Math.max(Math.abs(dx), Math.abs(dz)) / halfSize;
        // The edge moves a little for each chest, so nobody can tell its tier from the coordinates.
        double edge = middleRing + (rnd.nextDouble() * 2 - 1) * BLEND;
        return out < edge ? LootTier.MIDDLE : LootTier.OUTER;
    }
}
