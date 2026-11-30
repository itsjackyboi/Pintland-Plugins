package com.pintland.regiontool.common.geom;

import java.util.List;

/** Polygon facts for the HUD and for warnings: block counts and crossing edges. */
public final class PolygonMath {
    private PolygonMath() {}

    /** Twice the signed area, by the shoelace formula (exact, no rounding). */
    public static long twiceArea(List<Col> pts) {
        long s = 0;
        for (int i = 0, n = pts.size(); i < n; i++) {
            Col a = pts.get(i), b = pts.get((i + 1) % n);
            s += (long) a.x() * b.z() - (long) b.x() * a.z();
        }
        return s;
    }

    /** Whole-block points on the outline: the sum of gcd(|dx|, |dz|) over every edge. */
    public static long boundaryPoints(List<Col> pts) {
        long b = 0;
        for (int i = 0, n = pts.size(); i < n; i++) {
            Col a = pts.get(i), c = pts.get((i + 1) % n);
            b += gcd(Math.abs((long) c.x() - a.x()), Math.abs((long) c.z() - a.z()));
        }
        return b;
    }

    /** The last shape counted by scanning, and its count (the HUD asks every frame). */
    private static volatile Object[] lastScan = {null, 0L};

    /**
     * Columns one layer of the shape covers, the way WorldGuard counts them (edges included).
     *
     * <p>For an outline that never touches itself, Pick's theorem gives it without visiting a single
     * column: inside + on-edge = area + boundary / 2 + 1. An outline that touches itself (a keyhole
     * slit round a hole, say) would have the shared edge counted twice, so those are counted block by
     * block with WorldGuard's own rule instead, and the answer is remembered.
     */
    public static long columns(Shape s) {
        if (s.isCuboid()) return (long) s.width() * s.depth();
        if (selfIntersects(s.points())) return scan(s);
        long b = boundaryPoints(s.points());
        if (b == 0) return 1; // every corner on one block
        long twiceA = Math.abs(twiceArea(s.points()));
        return (twiceA + b) / 2 + 1;
    }

    private static long scan(Shape s) {
        Object[] last = lastScan;
        if (s.equals(last[0])) return (Long) last[1];
        Footprint f = new Footprint(s);
        long n = 0;
        for (int z = f.minZ; z <= f.maxZ; z++) {
            for (int x = f.minX; x <= f.maxX; x++) {
                if (f.containsColumn(x, z)) n++;
            }
        }
        lastScan = new Object[] {s, n};
        return n;
    }

    /**
     * True if two edges properly cross, like an X. WorldGuard's inside test treats the parts of such
     * an outline unpredictably. Edges that only touch or run along each other (a keyhole slit) are fine
     * and don't count.
     */
    public static boolean edgesCross(List<Col> pts) {
        int n = pts.size();
        if (n < 4) return false;
        for (int i = 0; i < n; i++) {
            Col a = pts.get(i), b = pts.get((i + 1) % n);
            for (int j = i + 2; j < n; j++) {
                if ((j + 1) % n == i) continue;
                Col c = pts.get(j), d = pts.get((j + 1) % n);
                long d1 = orient(c, d, a), d2 = orient(c, d, b), d3 = orient(a, b, c), d4 = orient(a, b, d);
                if (d1 * d2 < 0 && d3 * d4 < 0) return true;
            }
        }
        return false;
    }

    /** Edges that cross or touch each other (anything but a plain outline). Returns true if any two do. */
    public static boolean selfIntersects(List<Col> pts) {
        int n = pts.size();
        if (n < 4) return false;
        for (int i = 0; i < n; i++) {
            Col a = pts.get(i), b = pts.get((i + 1) % n);
            for (int j = i + 1; j < n; j++) {
                if (j == i || (j + 1) % n == i || (i + 1) % n == j) continue; // neighbouring edges share a corner
                Col c = pts.get(j), d = pts.get((j + 1) % n);
                if (segmentsTouch(a, b, c, d)) return true;
            }
        }
        return false;
    }

    static boolean segmentsTouch(Col p1, Col p2, Col p3, Col p4) {
        long d1 = orient(p3, p4, p1), d2 = orient(p3, p4, p2);
        long d3 = orient(p1, p2, p3), d4 = orient(p1, p2, p4);
        if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true;
        return (d1 == 0 && onSegment(p3, p4, p1)) || (d2 == 0 && onSegment(p3, p4, p2))
                || (d3 == 0 && onSegment(p1, p2, p3)) || (d4 == 0 && onSegment(p1, p2, p4));
    }

    static long orient(Col a, Col b, Col c) {
        return Long.signum(((long) b.x() - a.x()) * ((long) c.z() - a.z()) - ((long) b.z() - a.z()) * ((long) c.x() - a.x()));
    }

    static boolean onSegment(Col a, Col b, Col p) {
        return Math.min(a.x(), b.x()) <= p.x() && p.x() <= Math.max(a.x(), b.x())
                && Math.min(a.z(), b.z()) <= p.z() && p.z() <= Math.max(a.z(), b.z());
    }

    static long gcd(long a, long b) {
        while (b != 0) {
            long t = a % b;
            a = b;
            b = t;
        }
        return a;
    }
}
