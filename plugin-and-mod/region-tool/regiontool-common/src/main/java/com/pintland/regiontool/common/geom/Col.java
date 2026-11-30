package com.pintland.regiontool.common.geom;

/** One block column, seen from above: a block's x and z. Polygon corners are columns. */
public record Col(int x, int z) {

    public Col plus(int dx, int dz) {
        return new Col(x + dx, z + dz);
    }

    /** Squared distance in blocks, for picking the nearest of several candidates. */
    public long dist2(Col o) {
        long dx = (long) x - o.x;
        long dz = (long) z - o.z;
        return dx * dx + dz * dz;
    }

    @Override
    public String toString() {
        return x + "," + z;
    }
}
