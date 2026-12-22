package com.pintland.regiontool.common.geom;

import java.util.List;

/**
 * Which grab handle the pointer is on. Everything is in world space.
 *
 * <p>Corners, border lines and height handles are picked by how close they look to the pointer, not by
 * an exact hit, so they are as easy to grab a hundred blocks away as right beside you.
 *
 * <ul>
 *   <li>A box covers its blocks: from the min corner to the max corner plus one. Its upright edges,
 *       border lines and six faces are handles.</li>
 *   <li>A polygon's outline runs through the middle of its corner blocks. Its corners, border lines
 *       (with a diamond halfway along each), walls, top and bottom are handles.</li>
 * </ul>
 */
public final class Picking {
    private Picking() {}

    /** SIDE is a polygon's wall. HIGH and LOW are the height handles of one corner. */
    public enum Kind { FACE, VERTEX, EDGE, SIDE, TOP, BOTTOM, HIGH, LOW, BODY }

    /**
     * @param index corner, edge or wall number (edge i runs from corner i to i + 1)
     * @param face  the box face for FACE; for BODY the face of the bounding box that was hit
     * @param point for a border line, the spot on the line
     */
    public record Handle(Kind kind, int index, Face face, double t, V3 point) {}

    /** How far off a corner, line or height handle may look and still be picked, as a share of its distance. */
    public static final double CORNER_REACH = 0.022, LINE_REACH = 0.011, HEIGHT_REACH = 0.03;
    public static final double EDGE_HALF = 0.3;

    /** Midpoint of edge i, between the centres of its two corner blocks. */
    public static V3 edgeMid(List<Col> pts, int i) {
        Col a = pts.get(i), b = pts.get((i + 1) % pts.size());
        return new V3((a.x() + b.x()) / 2.0 + 0.5, 0, (a.z() + b.z()) / 2.0 + 0.5);
    }

    /** Where corner i of a shape stands, seen from above: the corner of a box, the middle of a polygon's corner block. */
    public static double[] cornerXZ(Shape s, int i) {
        if (s.isCuboid()) {
            return new double[] {i == 1 || i == 2 ? s.maxX() + 1 : s.minX(), i >= 2 ? s.maxZ() + 1 : s.minZ()};
        }
        Col c = s.points().get(i);
        return new double[] {c.x() + 0.5, c.z() + 0.5};
    }

    public static int corners(Shape s) {
        return s.isCuboid() ? 4 : s.points().size();
    }

    /** The height of the bright ring drawn round a shape near your own height. */
    public static double ringY(double eyeY, double lo, double hi) {
        return Math.max(lo, Math.min(hi, Math.floor(eyeY) - 1)) + 0.02;
    }

    public static Handle pick(Shape s, Ray ray, double maxDist) {
        return pick(s, ray, maxDist, null);
    }

    /** @param ground the ground's height at each corner (NaN where unknown), since a border line is drawn there too; or null */
    public static Handle pick(Shape s, Ray ray, double maxDist, double[] ground) {
        Handle h = pickCorner(s, ray, maxDist, CORNER_REACH);
        if (h != null) return h;
        if (s.isPolygon()) h = pickDiamond(s, ray, maxDist);
        if (h == null) h = pickBorder(s, ray, maxDist, ground);
        if (h != null) return h;
        if (s.isCuboid()) {
            Aabb.Hit f = bounds(s).intersect(ray, maxDist);
            return f == null ? null : new Handle(Kind.FACE, -1, f.face(), f.t(), f.point());
        }
        h = pickWall(s, ray, maxDist);
        if (s.isUneven()) return h; // a sloping top or bottom is moved with the height handles
        return closer(closer(h, capHit(s, ray, maxDist, true)), capHit(s, ray, maxDist, false));
    }

    /** The corner nearest the pointer, if it looks near enough. */
    public static Handle pickCorner(Shape s, Ray ray, double maxDist, double reach) {
        Handle best = null;
        double bestOff = Double.MAX_VALUE;
        for (int i = 0; i < corners(s); i++) {
            double[] c = cornerXZ(s, i);
            double lo = s.isCuboid() ? s.minY() : s.bottomAt(i), hi = (s.isCuboid() ? s.maxY() : s.topAt(i)) + 1;
            double body = s.isCuboid() ? 0.1 : 0.65; // a polygon's corner is a whole block wide
            double cap = s.isCuboid() ? 0.25 * Math.min(s.width(), s.depth()) : Double.MAX_VALUE;
            double[] n = near(ray, new V3(c[0], lo, c[1]), new V3(c[0], hi, c[1]));
            if (n[1] > maxDist || n[0] > cap || n[0] - body > reach * n[1]) continue;
            double off = n[0] + n[1] * 0.002; // measured in blocks, so of two in line the nearer one wins
            if (off < bestOff) {
                bestOff = off;
                best = new Handle(Kind.VERTEX, i, null, n[1], ray.at(n[1]));
            }
        }
        return best;
    }

    /** For a polygon still being drawn. */
    public static Handle pickVertices(List<Col> pts, int minY, int maxY, Ray ray, double maxDist) {
        return pickCorner(new Shape(Shape.POLYGON, minY, maxY, pts), ray, maxDist, CORNER_REACH);
    }

    /** The diamond halfway along an edge: pickable over the edge's whole height. */
    private static Handle pickDiamond(Shape s, Ray ray, double maxDist) {
        Handle best = null;
        for (int i = 0; i < s.points().size(); i++) {
            int j = (i + 1) % s.points().size();
            if (s.points().get(i).dist2(s.points().get(j)) < 9) continue; // no room between the corners
            V3 m = edgeMid(s.points(), i);
            double lo = (s.bottomAt(i) + s.bottomAt(j)) / 2.0, hi = (s.topAt(i) + s.topAt(j)) / 2.0 + 1;
            Aabb.Hit h = new Aabb(new V3(m.x() - EDGE_HALF, lo, m.z() - EDGE_HALF), new V3(m.x() + EDGE_HALF, hi, m.z() + EDGE_HALF)).intersect(ray, maxDist);
            if (h != null && (best == null || h.t() < best.t())) best = new Handle(Kind.EDGE, i, h.face(), h.t(), h.point());
        }
        return best;
    }

    /** Any border line: along the bottom, the top, the ring at your height, or the ground. Clicking one adds a corner there. */
    public static Handle pickBorder(Shape s, Ray ray, double maxDist, double[] ground) {
        Handle best = null;
        int n = corners(s);
        double cap = s.isCuboid() ? 0.2 * Math.min(s.height(), Math.min(s.width(), s.depth())) : 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double[] a = cornerXZ(s, i), b = cornerXZ(s, j);
            double lowA = s.isCuboid() ? s.minY() : s.bottomAt(i), lowB = s.isCuboid() ? s.minY() : s.bottomAt(j);
            double highA = (s.isCuboid() ? s.maxY() : s.topAt(i)) + 1, highB = (s.isCuboid() ? s.maxY() : s.topAt(j)) + 1;
            double eye = ray.origin().y();
            double[][] lines = {{lowA, lowB}, {highA, highB}, {ringY(eye, lowA, highA), ringY(eye, lowB, highB)},
                    ground == null ? null : new double[] {clamp(ground[i], lowA, highA), clamp(ground[j], lowB, highB)}};
            for (double[] y : lines) {
                if (y == null || Double.isNaN(y[0]) || Double.isNaN(y[1])) continue;
                V3 p = new V3(a[0], y[0], a[1]), q = new V3(b[0], y[1], b[1]);
                double[] near = near(ray, p, q);
                if (near[1] > maxDist || near[0] > Math.min(cap, Math.max(0.12, LINE_REACH * near[1]))) continue;
                if (best == null || near[1] < best.t()) best = new Handle(Kind.EDGE, i, null, near[1], p.add(q.sub(p).mul(near[2])));
            }
        }
        return best;
    }

    /** The block column where a corner goes when a border line is clicked at a spot. */
    public static Col borderCol(Shape s, V3 spot) {
        int x = (int) Math.floor(spot.x()), z = (int) Math.floor(spot.z());
        return new Col(Math.max(s.minX(), Math.min(s.maxX(), x)), Math.max(s.minZ(), Math.min(s.maxZ(), z)));
    }

    /** A polygon's wall, so it can be pushed and pulled like a box face. */
    public static Handle pickWall(Shape s, Ray ray, double maxDist) {
        Handle best = null;
        int n = s.points().size();
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double[] a = cornerXZ(s, i), b = cornerXZ(s, j);
            double ex = b[0] - a[0], ez = b[1] - a[1], ox = a[0] - ray.origin().x(), oz = a[1] - ray.origin().z();
            double det = ray.dir().x() * ez - ray.dir().z() * ex;
            if (Math.abs(det) < 1e-9) continue;
            double t = (ox * ez - oz * ex) / det, f = (ox * ray.dir().z() - oz * ray.dir().x()) / det;
            if (t <= 0 || t > maxDist || f < 0 || f > 1 || best != null && t >= best.t()) continue;
            V3 p = ray.at(t);
            if (p.y() < s.bottomAt(i) + (s.bottomAt(j) - s.bottomAt(i)) * f || p.y() > s.topAt(i) + (s.topAt(j) - s.topAt(i)) * f + 1) continue;
            best = new Handle(Kind.SIDE, i, null, t, p);
        }
        return best;
    }

    /**
     * Where a corner's height handle is shown. Tops and bottoms are often far out of sight (a full-height
     * region in a tall world), so the handle waits at the edge of your view, ready to be dragged to
     * where you want it. The bottom handle always stays below the top one.
     */
    public static double handleY(Shape s, int corner, boolean high, V3 eye) {
        double[] c = cornerXZ(s, corner);
        double dx = c[0] - eye.x(), dz = c[1] - eye.z();
        double r = Math.max(2.5, Math.min(40, Math.sqrt(dx * dx + dz * dz) * 0.3));
        return high ? clamp(s.topAt(corner) + 1, eye.y() - 0.6 * r, eye.y() + r) : clamp(s.bottomAt(corner), eye.y() - r, eye.y() + 0.6 * r);
    }

    public static Handle pickHeights(Shape s, Ray ray, double maxDist) {
        Handle best = null;
        double bestOff = HEIGHT_REACH;
        for (int i = 0; i < s.points().size(); i++) {
            double[] c = cornerXZ(s, i);
            for (int high = 0; high < 2; high++) {
                V3 p = new V3(c[0], handleY(s, i, high == 1, ray.origin()), c[1]);
                double[] n = near(ray, p, p);
                double off = Math.max(0, n[0] - 0.5) / Math.max(1, n[1]);
                if (n[1] <= maxDist && off < bestOff) {
                    bestOff = off;
                    best = new Handle(high == 1 ? Kind.HIGH : Kind.LOW, i, null, n[1], p);
                }
            }
        }
        return best;
    }

    /** The bounding box of the shape, for grabbing the whole thing to move it. */
    public static Handle pickBody(Shape s, Ray ray, double maxDist) {
        Aabb.Hit h = bounds(s).intersect(ray, maxDist);
        return h == null ? null : new Handle(Kind.BODY, -1, h.face(), h.t(), h.point());
    }

    public static Aabb bounds(Shape s) {
        return Aabb.ofBlocks(s.minX(), s.minY(), s.minZ(), s.maxX(), s.maxY(), s.maxZ());
    }

    /** The top (y = maxY + 1) or bottom (y = minY) of a level polygon, where the column below is inside. */
    static Handle capHit(Shape s, Ray ray, double maxDist, boolean top) {
        double y = top ? s.maxY() + 1 : s.minY();
        V3 p = ray.hitPlaneY(y, maxDist);
        if (p == null || !s.containsColumn((int) Math.floor(p.x()), (int) Math.floor(p.z()))) return null;
        return new Handle(top ? Kind.TOP : Kind.BOTTOM, -1, top ? Face.UP : Face.DOWN, ray.origin().sub(p).length(), p);
    }

    private static Handle closer(Handle a, Handle b) {
        if (a == null) return b;
        if (b == null) return a;
        return b.t() < a.t() ? b : a;
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isNaN(v) ? v : Math.max(lo, Math.min(hi, v));
    }

    /** Closest approach of a ray to a line from p to q: {gap in blocks, distance along the ray, how far from p to q (0 to 1)}. */
    static double[] near(Ray ray, V3 p, V3 q) {
        V3 e = q.sub(p), w = p.sub(ray.origin());
        double a = e.dot(e), b = e.dot(ray.dir()), d = e.dot(w), g = ray.dir().dot(w);
        double den = a - b * b, f = a < 1e-12 ? 0 : den < 1e-9 * a ? 0.5 : clamp((b * g - d) / den, 0, 1);
        double t = Math.max(0.01, ray.dir().dot(w.add(e.mul(f))));
        if (a >= 1e-12) { // the nearest spot may have moved now the ends are taken into account
            f = clamp(e.dot(ray.at(t).sub(p)) / a, 0, 1);
            t = Math.max(0.01, ray.dir().dot(w.add(e.mul(f))));
        }
        return new double[] {p.add(e.mul(f)).sub(ray.at(t)).length(), t, f};
    }
}
