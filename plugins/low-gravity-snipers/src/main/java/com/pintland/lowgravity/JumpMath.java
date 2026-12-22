package com.pintland.lowgravity;

/**
 * How Minecraft moves someone through the air: each tick they rise by their speed, then gravity is taken off it and 2%
 * is lost to drag. There's no neat formula for the top of that, so it's played out tick by tick.
 */
final class JumpMath {

    private static final double DRAG = 0.98;

    private JumpMath() {}

    /** Blocks a jump rises. */
    static double height(double jumpStrength, double gravity) {
        double y = 0;
        for (double v = jumpStrength; v > 0; v = (v - gravity) * DRAG) y += v;
        return y;
    }

    /** The jump strength that rises exactly {@code height} blocks. */
    static double strengthFor(double height, double gravity) {
        double low = 0, high = 32; // the most the attribute allows
        for (int i = 0; i < 60; i++) {
            double mid = (low + high) / 2;
            if (height(mid, gravity) < height) low = mid;
            else high = mid;
        }
        return high;
    }
}
