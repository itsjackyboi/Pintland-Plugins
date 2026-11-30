package com.pintland.regiontool.common.geom;

/** The six faces of a box, by axis (0 = x, 1 = y, 2 = z) and side. */
public enum Face {
    WEST(0, false), EAST(0, true),
    DOWN(1, false), UP(1, true),
    NORTH(2, false), SOUTH(2, true);

    public final int axis;
    /** True for the face on the high side of its axis (east, up, south). */
    public final boolean max;

    Face(int axis, boolean max) {
        this.axis = axis;
        this.max = max;
    }

    public static Face of(int axis, boolean max) {
        return values()[axis * 2 + (max ? 1 : 0)];
    }

    public V3 normal() {
        double s = max ? 1 : -1;
        return new V3(axis == 0 ? s : 0, axis == 1 ? s : 0, axis == 2 ? s : 0);
    }
}
