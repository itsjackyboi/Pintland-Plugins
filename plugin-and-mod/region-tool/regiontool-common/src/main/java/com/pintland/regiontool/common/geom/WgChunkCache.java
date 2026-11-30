package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Predicts a WorldGuard 7 quirk with polygon regions, so the tool can warn before you define.
 *
 * <p>To answer "which regions cover this block?" quickly, WorldGuard keeps a list of regions for each
 * loaded chunk. A polygon is put on a chunk's list only if its outline, taken at its raw corner
 * coordinates, overlaps the chunk's box (x and z from 16c to 16c + 17) by more than zero area. A
 * polygon whose edge lies exactly on a chunk's first row (x or z a multiple of 16, with the town on the
 * lower side) only touches the next chunk along a line, so it is left off that chunk's list, and the
 * blocks on that edge are not protected while the chunk is loaded. Boxes (cuboids) are not affected.
 *
 * <p>This class finds those blocks. {@code WgChunkCacheMatchesWorldGuardTest} checks it against
 * WorldGuard's own intersection code.
 */
public final class WgChunkCache {
    private WgChunkCache() {}

    /** Blocks the polygon claims that WorldGuard's chunk lists will miss. Empty for boxes and healthy polygons. */
    public static List<Col> missed(Shape s) {
        List<Col> out = new ArrayList<>();
        if (!s.isPolygon() || s.problem() != null) return out;
        Footprint f = new Footprint(s);
        for (int cz = f.minZ >> 4; cz <= f.maxZ >> 4; cz++) {
            for (int cx = f.minX >> 4; cx <= f.maxX >> 4; cx++) {
                if (clippedArea(s.points(), cx * 16, cz * 16, cx * 16 + 17, cz * 16 + 17) > 1e-9) continue;
                // WorldGuard leaves this polygon off this chunk's list: every block of it in here is missed
                int x0 = Math.max(f.minX, cx * 16), x1 = Math.min(f.maxX, cx * 16 + 15);
                int z0 = Math.max(f.minZ, cz * 16), z1 = Math.min(f.maxZ, cz * 16 + 15);
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) {
                        if (f.containsColumn(x, z)) out.add(new Col(x, z));
                    }
                }
            }
        }
        return out;
    }

    /**
     * Tries to clear the problem by pulling each affected edge back one block (the blocks on it were
     * never protected anyway). Returns the fixed polygon, or null if that didn't clear everything.
     */
    public static Shape fix(Shape s) {
        List<Col> missed = missed(s);
        if (missed.isEmpty()) return s;
        // the chunk lines the missed blocks sit on: x = 16k or z = 16k
        Set<Integer> xLines = new LinkedHashSet<>(), zLines = new LinkedHashSet<>();
        for (Col c : missed) {
            if ((c.x() & 15) == 0) xLines.add(c.x());
            if ((c.z() & 15) == 0) zLines.add(c.z());
        }
        List<Col> pts = new ArrayList<>();
        for (Col c : s.points()) {
            pts.add(new Col(xLines.contains(c.x()) ? c.x() - 1 : c.x(), zLines.contains(c.z()) ? c.z() - 1 : c.z()));
        }
        Shape fixed = Shape.polygon(pts, s.minY(), s.maxY());
        if (fixed.problem() != null || PolygonMath.edgesCross(fixed.points()) || !missed(fixed).isEmpty()) return null;
        return fixed;
    }

    /**
     * Area of a polygon (raw corner coordinates) inside an axis-aligned box, by clipping the outline
     * to the box one side at a time. For a keyhole outline (a ring with a slit) the hole's area counts
     * negative, matching WorldGuard's even-odd fill.
     */
    static double clippedArea(List<Col> pts, double x0, double z0, double x1, double z1) {
        List<double[]> poly = new ArrayList<>(pts.size());
        for (Col c : pts) poly.add(new double[] {c.x(), c.z()});
        poly = clip(poly, 0, x0, true);
        poly = clip(poly, 0, x1, false);
        poly = clip(poly, 1, z0, true);
        poly = clip(poly, 1, z1, false);
        double a = 0;
        for (int i = 0, n = poly.size(); i < n; i++) {
            double[] p = poly.get(i), q = poly.get((i + 1) % n);
            a += p[0] * q[1] - q[0] * p[1];
        }
        return Math.abs(a) / 2;
    }

    /** One step of Sutherland-Hodgman: keep the part of the outline on one side of a line. */
    private static List<double[]> clip(List<double[]> in, int axis, double at, boolean keepAbove) {
        List<double[]> out = new ArrayList<>();
        int n = in.size();
        for (int i = 0; i < n; i++) {
            double[] cur = in.get(i), prev = in.get((i + n - 1) % n);
            boolean curIn = keepAbove ? cur[axis] >= at : cur[axis] <= at;
            boolean prevIn = keepAbove ? prev[axis] >= at : prev[axis] <= at;
            if (curIn) {
                if (!prevIn) out.add(cross(prev, cur, axis, at));
                out.add(cur);
            } else if (prevIn) {
                out.add(cross(prev, cur, axis, at));
            }
        }
        return out;
    }

    private static double[] cross(double[] a, double[] b, int axis, double at) {
        double t = (at - a[axis]) / (b[axis] - a[axis]);
        return new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
    }
}
