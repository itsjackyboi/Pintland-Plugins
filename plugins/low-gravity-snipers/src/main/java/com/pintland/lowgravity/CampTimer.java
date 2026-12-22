package com.pintland.lowgravity;

/** How long one player has stayed around the same spot. */
final class CampTimer {

    private final double distance;
    private double x, y, z;
    private int since;

    CampTimer(double distance, double x, double y, double z, int now) {
        this.distance = distance;
        restart(x, y, z, now);
    }

    void restart(double x, double y, double z, int now) {
        this.x = x;
        this.y = y;
        this.z = z;
        since = now;
    }

    /**
     * Seconds they've been here. Height only counts when they stand on something: jumping up and down on one roof
     * is still camping, climbing to the next one isn't.
     */
    int update(double px, double py, double pz, boolean onGround, int now) {
        double dx = px - x, dy = onGround ? py - y : 0, dz = pz - z;
        if (dx * dx + dy * dy + dz * dz > distance * distance) restart(px, onGround ? py : y, pz, now);
        return now - since;
    }
}
