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

    /** The same for whole towns: columns where both own at least one block at the same height. */
    public static Result find(Volume a, Volume b, int sampleCap) {
        int x0 = Math.max(a.minX, b.minX), x1 = Math.min(a.maxX, b.maxX), z0 = Math.max(a.minZ, b.minZ), z1 = Math.min(a.maxZ, b.maxZ);
        if (a.minY > b.maxY || b.minY > a.maxY) return Result.NONE;
        int count = 0, lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        List<Col> samples = new ArrayList<>();
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                int[] p = a.spans(x, z);
                if (p.length == 0) continue;
                int[] q = b.spans(x, z);
                boolean hit = false;
                for (int i = 0; i < p.length; i += 2) {
                    for (int j = 0; j < q.length; j += 2) {
                        int from = Math.max(p[i], q[j]), to = Math.min(p[i + 1], q[j + 1]);
                        if (from > to) continue;
                        hit = true;
                        lo = Math.min(lo, from);
                        hi = Math.max(hi, to);
                    }
                }
                if (hit) {
                    count++;
                    if (samples.size() < sampleCap) samples.add(new Col(x, z));
                }
            }
        }
        return count == 0 ? Result.NONE : new Result(count, lo, hi, samples);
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
