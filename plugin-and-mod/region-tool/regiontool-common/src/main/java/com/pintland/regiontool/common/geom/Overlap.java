package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the block columns two shapes both own, using WorldGuard's own rules. Both the mod (to paint
 * the overlap red while you edit) and the plugin (to refuse a define) run this same code.
 */
public final class Overlap {
    private Overlap() {}

    /**
     * @param columns how many columns both shapes own (each spans the shared Y range)
     * @param samples up to the sample cap of those columns, for drawing
     */
    public record Result(int columns, int sharedMinY, int sharedMaxY, List<Col> samples) {
        public static final Result NONE = new Result(0, 0, -1, List.of());

        public boolean any() {
            return columns > 0;
        }
    }

    public static Result find(Shape a, Shape b, int sampleCap) {
        return find(new Footprint(a), new Footprint(b), sampleCap);
    }

    public static Result find(Footprint a, Footprint b, int sampleCap) {
        if (!a.shape.overlapsY(b.shape) || !a.near(b, 0)) {
            return Result.NONE;
        }
        int x0 = Math.max(a.minX, b.minX), x1 = Math.min(a.maxX, b.maxX);
        int z0 = Math.max(a.minZ, b.minZ), z1 = Math.min(a.maxZ, b.maxZ);
        int count = 0;
        List<Col> samples = new ArrayList<>();
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                if (a.containsColumn(x, z) && b.containsColumn(x, z)) {
                    count++;
                    if (samples.size() < sampleCap) samples.add(new Col(x, z));
                }
            }
        }
        if (count == 0) return Result.NONE;
        return new Result(count, Math.max(a.shape.minY(), b.shape.minY()), Math.min(a.shape.maxY(), b.shape.maxY()), samples);
    }
}
