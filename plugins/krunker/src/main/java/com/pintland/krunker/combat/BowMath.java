package com.pintland.krunker.combat;

/** Vanilla bow power: after t seconds the force is (t² + 2t) / 3, at most 1. */
public final class BowMath {

    private BowMath() {}

    /** The force this shot would have if drawing took {@code drawTime} times as long (0.5 = twice as fast). */
    public static double quicken(double force, double drawTime) {
        double seconds = Math.sqrt(1 + 3 * Math.clamp(force, 0, 1)) - 1;
        double t = seconds / drawTime;
        return Math.min(1, (t * t + 2 * t) / 3);
    }
}
