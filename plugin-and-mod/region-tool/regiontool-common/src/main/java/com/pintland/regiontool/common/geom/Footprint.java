package com.pintland.regiontool.common.geom;

import java.util.List;

/**
 * A {@link Shape} with its bounding box worked out once, for scans that test many columns.
 */
public final class Footprint {
    public final Shape shape;
    public final int minX, minZ, maxX, maxZ;
    private final List<Col> pts;
    private final boolean cuboid;

    public Footprint(Shape shape) {
        this.shape = shape;
        this.minX = shape.minX();
        this.minZ = shape.minZ();
        this.maxX = shape.maxX();
        this.maxZ = shape.maxZ();
        this.pts = shape.points();
        this.cuboid = shape.isCuboid();
    }

    public boolean containsColumn(int x, int z) {
        if (cuboid) {
            return WgRules.cuboidContains(minX, minZ, maxX, maxZ, x, z);
        }
        return WgRules.polygonContains(pts, minX, minZ, maxX, maxZ, x, z);
    }

    /** True if the bounding boxes (from above) are within {@code margin} blocks of each other. */
    public boolean near(Footprint o, int margin) {
        return minX - margin <= o.maxX && o.minX - margin <= maxX
                && minZ - margin <= o.maxZ && o.minZ - margin <= maxZ;
    }
}
