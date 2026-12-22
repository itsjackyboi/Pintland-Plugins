package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One {@link Shape} ready for asking "which blocks?" many times: its outline by WorldGuard's own rule,
 * and for an uneven shape the floor and ceiling of every column.
 *
 * <p>Between corners an uneven floor is made of flat triangles, the way a tent roof hangs between its
 * poles. Heights come out in exact whole-number maths, so the mod and the server always agree on every
 * block. Safe to use from several threads.
 */
public final class Solid {
    public final Shape shape;
    public final Footprint foot;
    private final boolean uneven;
    private final List<int[]> triangles;
    /** Floor and ceiling for 16 x 16 tiles of columns, worked out when first needed: {floor, ceiling} pairs. */
    private final ConcurrentHashMap<Long, int[]> tiles;

    public Solid(Shape shape) {
        this.shape = shape;
        this.foot = new Footprint(shape);
        this.uneven = shape.isUneven();
        this.triangles = uneven ? triangulate(shape.points()) : List.of();
        this.tiles = uneven ? new ConcurrentHashMap<>() : null;
    }

    /** Corner numbers of the flat triangles the floor and ceiling are made of (empty for a level shape). */
    public List<int[]> triangles() {
        return triangles;
    }

    /** Lowest block of a column that is inside the outline. */
    public int floor(int x, int z) {
        return uneven ? tile(x, z)[index(x, z)] : shape.minY();
    }

    /** Highest block of a column that is inside the outline. */
    public int ceiling(int x, int z) {
        return uneven ? tile(x, z)[index(x, z) + 1] : shape.maxY();
    }

    public boolean contains(int x, int y, int z) {
        if (y < shape.minY() || y > shape.maxY() || !foot.containsColumn(x, z)) return false;
        return !uneven || y >= floor(x, z) && y <= ceiling(x, z);
    }

    private static int index(int x, int z) {
        return ((z & 15) * 16 + (x & 15)) * 2;
    }

    private int[] tile(int x, int z) {
        int tx = x >> 4, tz = z >> 4;
        return tiles.computeIfAbsent((long) tx << 32 | tz & 0xFFFFFFFFL, k -> {
            int[] out = new int[512];
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    int cx = tx * 16 + dx, cz = tz * 16 + dz, i = (dz * 16 + dx) * 2;
                    if (!foot.containsColumn(cx, cz)) continue;
                    heights(cx, cz, out, i);
                }
            }
            return out;
        });
    }

    private void heights(int x, int z, int[] out, int at) {
        List<Col> pts = shape.points();
        for (int[] t : triangles) {
            Col a = pts.get(t[0]), b = pts.get(t[1]), c = pts.get(t[2]);
            long area = area(a.x(), a.z(), b.x(), b.z(), c.x(), c.z());
            long wa = area(x, z, b.x(), b.z(), c.x(), c.z()), wb = area(a.x(), a.z(), x, z, c.x(), c.z());
            long wc = area - wa - wb;
            if (area < 0) {
                area = -area;
                wa = -wa;
                wb = -wb;
                wc = -wc;
            }
            if (wa < 0 || wb < 0 || wc < 0) continue;
            out[at] = round(wa * shape.bottomAt(t[0]) + wb * shape.bottomAt(t[1]) + wc * shape.bottomAt(t[2]), area);
            out[at + 1] = round(wa * shape.topAt(t[0]) + wb * shape.topAt(t[1]) + wc * shape.topAt(t[2]), area);
            return;
        }
        nearestEdge(x, z, out, at);
    }

    /** For a column no triangle covers (the slit of a keyhole outline): the height of the nearest edge. */
    private void nearestEdge(int x, int z, int[] out, int at) {
        List<Col> pts = shape.points();
        double best = Double.MAX_VALUE;
        for (int i = 0, n = pts.size(); i < n; i++) {
            int j = (i + 1) % n;
            Col a = pts.get(i), b = pts.get(j);
            double len = a.dist2(b);
            double f = len == 0 ? 0 : ((double) (x - a.x()) * (b.x() - a.x()) + (double) (z - a.z()) * (b.z() - a.z())) / len;
            f = Math.max(0, Math.min(1, f));
            double ex = a.x() + (b.x() - a.x()) * f - x, ez = a.z() + (b.z() - a.z()) * f - z, d = ex * ex + ez * ez;
            if (d < best) {
                best = d;
                out[at] = (int) Math.floor(shape.bottomAt(i) + (shape.bottomAt(j) - shape.bottomAt(i)) * f + 0.5);
                out[at + 1] = (int) Math.floor(shape.topAt(i) + (shape.topAt(j) - shape.topAt(i)) * f + 0.5);
            }
        }
    }

    private static int round(long sum, long by) {
        return (int) Math.floorDiv(2 * sum + by, 2 * by);
    }

    private static long area(long ax, long az, long bx, long bz, long cx, long cz) {
        return (bx - ax) * (cz - az) - (bz - az) * (cx - ax);
    }

    /**
     * Cuts an outline into triangles by snipping off one corner at a time, shortest cut first (which keeps
     * slopes even). A corner is snipped only when nothing else of the outline is in its triangle.
     */
    static List<int[]> triangulate(List<Col> pts) {
        List<int[]> out = new ArrayList<>();
        List<Integer> ring = new ArrayList<>();
        for (int i = 0; i < pts.size(); i++) ring.add(i);
        long turn = Long.signum(PolygonMath.twiceArea(pts));
        if (turn == 0) return out;
        List<Long> cut = new ArrayList<>(); // per corner of the ring: length of its cut, or -1 when it can't go
        for (int i = 0; i < ring.size(); i++) cut.add(ear(pts, ring, i, turn));
        while (ring.size() > 3) {
            int best = -1;
            for (int i = 0; i < ring.size(); i++) {
                if (cut.get(i) >= 0 && (best < 0 || cut.get(i) < cut.get(best))) best = i;
            }
            if (best < 0) return out; // only a sliver with no area is left
            int n = ring.size();
            out.add(new int[] {ring.get((best + n - 1) % n), ring.get(best), ring.get((best + 1) % n)});
            ring.remove(best);
            cut.remove(best);
            n--;
            int prev = (best + n - 1) % n, next = best % n;
            cut.set(prev, ear(pts, ring, prev, turn));
            cut.set(next, ear(pts, ring, next, turn));
            // a corner blocked by the one just removed may be free now
            for (int i = 0; i < n; i++) if (cut.get(i) < 0) cut.set(i, ear(pts, ring, i, turn));
        }
        Col a = pts.get(ring.get(0)), b = pts.get(ring.get(1)), c = pts.get(ring.get(2));
        if (area(a.x(), a.z(), b.x(), b.z(), c.x(), c.z()) != 0) out.add(new int[] {ring.get(0), ring.get(1), ring.get(2)});
        return out;
    }

    private static long ear(List<Col> pts, List<Integer> ring, int i, long turn) {
        int n = ring.size();
        Col a = pts.get(ring.get((i + n - 1) % n)), b = pts.get(ring.get(i)), c = pts.get(ring.get((i + 1) % n));
        if (area(a.x(), a.z(), b.x(), b.z(), c.x(), c.z()) * turn <= 0) return -1;
        for (int k = 2; k < n - 1; k++) {
            Col p = pts.get(ring.get((i + k) % n));
            if (p.equals(a) || p.equals(b) || p.equals(c)) continue; // a keyhole slit visits a spot twice
            if (area(a.x(), a.z(), b.x(), b.z(), p.x(), p.z()) * turn >= 0 && area(b.x(), b.z(), c.x(), c.z(), p.x(), p.z()) * turn >= 0
                    && area(c.x(), c.z(), a.x(), a.z(), p.x(), p.z()) * turn >= 0) return -1;
        }
        return a.dist2(c);
    }
}
