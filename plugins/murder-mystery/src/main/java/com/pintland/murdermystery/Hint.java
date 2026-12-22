package com.pintland.murdermystery;

/** One of eight arrows: which way something is, seen from where you look. */
final class Hint {

    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    private Hint() {}

    static String arrow(double dx, double dz, float yaw) {
        double turn = Math.toDegrees(Math.atan2(-dx, dz)) - yaw;
        return ARROWS[(int) Math.floorMod(Math.round(turn / 45), 8L)];
    }
}
