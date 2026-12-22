package com.pintland.zonewars;

/** A square seen from above, by its middle and width. */
record Zone(double x, double z, double size) {

    boolean contains(double px, double pz) {
        return depth(px, pz) >= 0;
    }

    /** How far inside the edge a point is. Below zero: outside. */
    double depth(double px, double pz) {
        return size / 2 - Math.max(Math.abs(px - x), Math.abs(pz - z));
    }

    boolean contains(Zone o) {
        double room = (size - o.size) / 2 + 1e-6;
        return Math.abs(o.x - x) <= room && Math.abs(o.z - z) <= room;
    }

    /** Between this zone (0) and another (1). */
    Zone towards(Zone o, double part) {
        return new Zone(x + (o.x - x) * part, z + (o.z - z) * part, size + (o.size - size) * part);
    }
}
