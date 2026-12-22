package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A selection or a region, in whole blocks, exactly as WorldEdit and WorldGuard store it.
 *
 * <ul>
 *   <li><b>cuboid</b>: {@code points} holds two opposite corners (min first), Y from {@code minY} to
 *       {@code maxY}, every side inclusive.</li>
 *   <li><b>polygon</b>: {@code points} is the outline seen from above, in order, at least 3 corners,
 *       pushed straight up from {@code minY} to {@code maxY}.</li>
 * </ul>
 *
 * <p>A polygon may also be <b>uneven</b>: {@code bottoms} and {@code tops} then give each corner its own
 * lowest and highest block, and the floor and ceiling slope evenly between corners (see {@link Solid}).
 * Both are null for a level polygon, and {@code minY}/{@code maxY} are always the lowest and highest of all.
 *
 * Sent as JSON, so it is a plain record. Build one with {@link #cuboid} or {@link #polygon}, which tidy
 * the corners; a Shape read off the wire is checked with {@link #problem()} before use.
 */
public record Shape(String kind, int minY, int maxY, List<Col> points, List<Integer> bottoms, List<Integer> tops) {

    public static final String CUBOID = "cuboid";
    public static final String POLYGON = "polygon";
    /** WorldGuard's own limit is far higher; this keeps a single message small and the overlap scan quick. */
    public static final int MAX_POINTS = 512;

    public Shape {
        points = points == null ? List.of() : List.copyOf(points);
        // tidy the heights: the overall range always matches them, and an even floor or ceiling is stored as none
        bottoms = bottoms == null || bottoms.isEmpty() ? null : List.copyOf(bottoms);
        tops = tops == null || tops.isEmpty() ? null : List.copyOf(tops);
        if (bottoms != null && bottoms.size() == points.size()) {
            minY = Collections.min(bottoms);
            if (Collections.max(bottoms) == minY) bottoms = null;
        }
        if (tops != null && tops.size() == points.size()) {
            maxY = Collections.max(tops);
            if (Collections.min(tops) == maxY) tops = null;
        }
    }

    public Shape(String kind, int minY, int maxY, List<Col> points) {
        this(kind, minY, maxY, points, null, null);
    }

    public static Shape cuboid(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Shape(CUBOID, Math.min(y1, y2), Math.max(y1, y2),
                List.of(new Col(Math.min(x1, x2), Math.min(z1, z2)), new Col(Math.max(x1, x2), Math.max(z1, z2))));
    }

    public static Shape polygon(List<Col> points, int y1, int y2) {
        return new Shape(POLYGON, Math.min(y1, y2), Math.max(y1, y2), points);
    }

    /** A polygon with its own lowest and highest block at each corner. */
    public static Shape uneven(List<Col> points, List<Integer> bottoms, List<Integer> tops) {
        return new Shape(POLYGON, Collections.min(bottoms), Collections.max(tops), points, bottoms, tops);
    }

    /** True when any corner's floor or ceiling differs from the others. */
    public boolean isUneven() {
        return bottoms != null || tops != null;
    }

    public int bottomAt(int corner) {
        return bottoms == null ? minY : bottoms.get(corner);
    }

    public int topAt(int corner) {
        return tops == null ? maxY : tops.get(corner);
    }

    private List<Integer> allBottoms() {
        return bottoms != null ? bottoms : Collections.nCopies(points.size(), minY);
    }

    private List<Integer> allTops() {
        return tops != null ? tops : Collections.nCopies(points.size(), maxY);
    }

    /** Sets one corner's floor and ceiling. The floor never goes above the ceiling. */
    public Shape withCornerY(int corner, int bottom, int top) {
        if (!isPolygon()) return toPolygon().withCornerY(corner, bottom, top);
        List<Integer> b = new ArrayList<>(allBottoms()), t = new ArrayList<>(allTops());
        b.set(corner, Math.min(bottom, top));
        t.set(corner, Math.max(bottom, top));
        return uneven(points, b, t);
    }

    /** Moves the whole floor and the whole ceiling by so many blocks, keeping any slope, within lo to hi. */
    public Shape shiftY(int dBottom, int dTop, int lo, int hi) {
        if (!isUneven()) {
            int b = clamp(minY + dBottom, lo, hi), t = clamp(maxY + dTop, lo, hi);
            if (b > t) {
                if (dBottom != 0) b = t;
                else t = b;
            }
            return withY(b, t);
        }
        List<Integer> b = new ArrayList<>(), t = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            int bi = clamp(bottomAt(i) + dBottom, lo, hi), ti = clamp(topAt(i) + dTop, lo, hi);
            if (bi > ti) {
                if (dBottom != 0) bi = ti;
                else ti = bi;
            }
            b.add(bi);
            t.add(ti);
        }
        return uneven(points, b, t);
    }

    /** Adds a corner after corner {@code i}. Its heights carry on the slope of the edge it sits on. */
    public Shape insertCorner(int i, Col c) {
        if (!isPolygon()) return toPolygon().insertCorner(i, c);
        List<Col> pts = new ArrayList<>(points);
        pts.add(i + 1, c);
        if (!isUneven()) return new Shape(kind, minY, maxY, pts);
        int j = (i + 1) % points.size();
        Col a = points.get(i), b = points.get(j);
        double len = a.dist2(b), f = len == 0 ? 0 : ((double) (c.x() - a.x()) * (b.x() - a.x()) + (double) (c.z() - a.z()) * (b.z() - a.z())) / len;
        f = Math.max(0, Math.min(1, f));
        List<Integer> lows = new ArrayList<>(allBottoms()), highs = new ArrayList<>(allTops());
        lows.add(i + 1, (int) Math.round(bottomAt(i) + (bottomAt(j) - bottomAt(i)) * f));
        highs.add(i + 1, (int) Math.round(topAt(i) + (topAt(j) - topAt(i)) * f));
        return uneven(pts, lows, highs);
    }

    /** Takes a corner out, unless that would leave fewer than 3. */
    public Shape removeCorner(int i) {
        if (!isPolygon() || points.size() <= 3) return this;
        List<Col> pts = new ArrayList<>(points);
        pts.remove(i);
        if (!isUneven()) return new Shape(kind, minY, maxY, pts);
        List<Integer> b = new ArrayList<>(allBottoms()), t = new ArrayList<>(allTops());
        b.remove(i);
        t.remove(i);
        return uneven(pts, b, t);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public boolean isCuboid() {
        return CUBOID.equals(kind);
    }

    public boolean isPolygon() {
        return POLYGON.equals(kind);
    }

    /** Why this shape can't be used, in plain words, or null if it's fine. */
    public String problem() {
        if (!isCuboid() && !isPolygon()) return "unknown shape type '" + kind + "'";
        if (minY > maxY) return "the bottom is above the top";
        if (isCuboid() && points.size() != 2) return "a box needs exactly 2 corners";
        if (isPolygon() && points.size() < 3) return "a polygon needs at least 3 corners";
        if (points.size() > MAX_POINTS) return "too many corners (the most is " + MAX_POINTS + ")";
        if (isUneven()) {
            if (!isPolygon()) return "only polygons can have uneven heights";
            if (bottoms != null && bottoms.size() != points.size() || tops != null && tops.size() != points.size()) {
                return "every corner needs its own height";
            }
            for (int i = 0; i < points.size(); i++) {
                if (bottomAt(i) > topAt(i)) return "the bottom is above the top at corner " + (i + 1);
            }
        }
        return null;
    }

    public int minX() {
        int m = Integer.MAX_VALUE;
        for (Col c : points) m = Math.min(m, c.x());
        return m;
    }

    public int maxX() {
        int m = Integer.MIN_VALUE;
        for (Col c : points) m = Math.max(m, c.x());
        return m;
    }

    public int minZ() {
        int m = Integer.MAX_VALUE;
        for (Col c : points) m = Math.min(m, c.z());
        return m;
    }

    public int maxZ() {
        int m = Integer.MIN_VALUE;
        for (Col c : points) m = Math.max(m, c.z());
        return m;
    }

    /** Size of the bounding box in blocks: width (x), height (y), depth (z). */
    public int width() {
        return maxX() - minX() + 1;
    }

    public int height() {
        return maxY - minY + 1;
    }

    public int depth() {
        return maxZ() - minZ() + 1;
    }

    /** Whether WorldGuard would count this column as inside (Y not checked). */
    public boolean containsColumn(int x, int z) {
        if (isCuboid()) {
            return WgRules.cuboidContains(points.get(0).x(), points.get(0).z(), points.get(1).x(), points.get(1).z(), x, z);
        }
        return WgRules.polygonContains(points, minX(), minZ(), maxX(), maxZ(), x, z);
    }

    /** Whether a block is inside. For many blocks of an uneven shape, keep a {@link Solid} instead. */
    public boolean contains(int x, int y, int z) {
        return y >= minY && y <= maxY && containsColumn(x, z) && (!isUneven() || new Solid(this).contains(x, y, z));
    }

    /** Whether the two Y ranges share at least one layer. */
    public boolean overlapsY(Shape o) {
        return minY <= o.maxY && o.minY <= maxY;
    }

    /** A box as a 4-corner polygon, walking round it. A polygon is returned as it is. */
    public Shape toPolygon() {
        if (isPolygon()) return this;
        Col a = points.get(0), b = points.get(1);
        return polygon(List.of(a, new Col(b.x(), a.z()), b, new Col(a.x(), b.z())), minY, maxY);
    }

    /** The bounding box of this shape. */
    public Shape toCuboid() {
        if (isCuboid()) return this;
        return cuboid(minX(), minY, minZ(), maxX(), maxY, maxZ());
    }

    public Shape translate(int dx, int dy, int dz) {
        List<Col> moved = new ArrayList<>(points.size());
        for (Col c : points) moved.add(c.plus(dx, dz));
        return new Shape(kind, minY + dy, maxY + dy, moved, lift(bottoms, dy), lift(tops, dy));
    }

    private static List<Integer> lift(List<Integer> ys, int dy) {
        return ys == null ? null : ys.stream().map(y -> y + dy).toList();
    }

    /** The same outline, level, from one height to the other. */
    public Shape withY(int y1, int y2) {
        return new Shape(kind, Math.min(y1, y2), Math.max(y1, y2), points);
    }

    public Shape withPoints(List<Col> pts) {
        return isCuboid()
                ? cuboid(pts.get(0).x(), minY, pts.get(0).z(), pts.get(1).x(), maxY, pts.get(1).z())
                : pts.size() == points.size() ? new Shape(kind, minY, maxY, pts, bottoms, tops) : new Shape(kind, minY, maxY, pts);
    }

    /** Keeps the shape inside the world's build height. */
    public Shape clampY(int worldMinY, int worldMaxY) {
        if (minY >= worldMinY && maxY <= worldMaxY) return this;
        return shiftY(0, 0, worldMinY, worldMaxY);
    }

    @Override
    public String toString() {
        return kind + " y" + minY + ".." + maxY + " " + points
                + (bottoms == null ? "" : " bottoms " + bottoms) + (tops == null ? "" : " tops " + tops);
    }
}
