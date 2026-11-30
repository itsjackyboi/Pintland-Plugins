package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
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
 * Sent as JSON, so it is a plain record. Build one with {@link #cuboid} or {@link #polygon}, which tidy
 * the corners; a Shape read off the wire is checked with {@link #problem()} before use.
 */
public record Shape(String kind, int minY, int maxY, List<Col> points) {

    public static final String CUBOID = "cuboid";
    public static final String POLYGON = "polygon";
    /** WorldGuard's own limit is far higher; this keeps a single message small and the overlap scan quick. */
    public static final int MAX_POINTS = 512;

    public Shape {
        points = points == null ? List.of() : List.copyOf(points);
    }

    public static Shape cuboid(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Shape(CUBOID, Math.min(y1, y2), Math.max(y1, y2),
                List.of(new Col(Math.min(x1, x2), Math.min(z1, z2)), new Col(Math.max(x1, x2), Math.max(z1, z2))));
    }

    public static Shape polygon(List<Col> points, int y1, int y2) {
        return new Shape(POLYGON, Math.min(y1, y2), Math.max(y1, y2), points);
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
        for (Col c : points) {
            if (c == null) return "a corner is missing";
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

    public boolean contains(int x, int y, int z) {
        return y >= minY && y <= maxY && containsColumn(x, z);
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
        return new Shape(kind, minY + dy, maxY + dy, moved);
    }

    public Shape withY(int y1, int y2) {
        return new Shape(kind, Math.min(y1, y2), Math.max(y1, y2), points);
    }

    public Shape withPoints(List<Col> pts) {
        return isCuboid()
                ? cuboid(pts.get(0).x(), minY, pts.get(0).z(), pts.get(1).x(), maxY, pts.get(1).z())
                : new Shape(kind, minY, maxY, pts);
    }

    /** Keeps the shape inside the world's build height. */
    public Shape clampY(int worldMinY, int worldMaxY) {
        int lo = Math.max(worldMinY, Math.min(minY, worldMaxY));
        int hi = Math.max(worldMinY, Math.min(maxY, worldMaxY));
        return lo == minY && hi == maxY ? this : withY(lo, hi);
    }

    @Override
    public String toString() {
        return kind + " y" + minY + ".." + maxY + " " + points;
    }
}
