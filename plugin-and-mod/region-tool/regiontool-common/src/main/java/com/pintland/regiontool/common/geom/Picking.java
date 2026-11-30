package com.pintland.regiontool.common.geom;

import java.util.List;

/**
 * Which grab handle the crosshair is on. Everything is in world space.
 *
 * <p>How a shape looks in the world, and so where its handles are:
 * <ul>
 *   <li>A box covers its blocks: from the min corner to the max corner plus one. Each of its six faces
 *       is a handle.</li>
 *   <li>A polygon has a pillar on each corner block (a corner handle), its outline runs through the
 *       middle of the corner blocks, there is a thin "+" pillar halfway along each edge (click to add a
 *       corner there), and its top and bottom are handles for the height.</li>
 * </ul>
 */
public final class Picking {
    private Picking() {}

    public enum Kind { FACE, VERTEX, EDGE, TOP, BOTTOM, BODY }

    /**
     * @param index corner or edge number for VERTEX and EDGE (edge i runs from corner i to i + 1)
     * @param face  the box face for FACE; for BODY the face of the bounding box that was hit
     */
    public record Handle(Kind kind, int index, Face face, double t, V3 point) {}

    /** Corner pillars are drawn this much wider than a block so they are easy to grab from afar. */
    public static final double VERTEX_PAD = 0.15;
    public static final double EDGE_HALF = 0.3;

    public static Aabb vertexBox(Col c, int minY, int maxY) {
        return Aabb.ofBlocks(c.x(), minY, c.z(), c.x(), maxY, c.z()).inflate(VERTEX_PAD);
    }

    /** Midpoint of edge i, between the centres of its two corner blocks. */
    public static V3 edgeMid(List<Col> pts, int i) {
        Col a = pts.get(i), b = pts.get((i + 1) % pts.size());
        return new V3((a.x() + b.x()) / 2.0 + 0.5, 0, (a.z() + b.z()) / 2.0 + 0.5);
    }

    public static Aabb edgeBox(List<Col> pts, int i, int minY, int maxY) {
        V3 m = edgeMid(pts, i);
        return new Aabb(new V3(m.x() - EDGE_HALF, minY, m.z() - EDGE_HALF), new V3(m.x() + EDGE_HALF, maxY + 1, m.z() + EDGE_HALF));
    }

    public static Handle pick(Shape s, Ray ray, double maxDist) {
        return s.isCuboid() ? pickCuboid(s, ray, maxDist) : pickPolygon(s, ray, maxDist, true);
    }

    public static Handle pickCuboid(Shape s, Ray ray, double maxDist) {
        Aabb.Hit h = bounds(s).intersect(ray, maxDist);
        return h == null ? null : new Handle(Kind.FACE, -1, h.face(), h.t(), h.point());
    }

    /**
     * @param closed false while a polygon is still being drawn: then only the corners are handles
     *               (clicking the first one closes it)
     */
    public static Handle pickPolygon(Shape s, Ray ray, double maxDist, boolean closed) {
        Handle best = pickVertices(s.points(), s.minY(), s.maxY(), ray, maxDist);
        if (!closed) return best;
        List<Col> pts = s.points();
        for (int i = 0; i < pts.size(); i++) {
            Aabb.Hit h = edgeBox(pts, i, s.minY(), s.maxY()).intersect(ray, maxDist);
            // a corner wins over a "+" that is nearly as close, so tight corners stay grabbable
            if (h != null && (best == null || h.t() < best.t() - 0.25)) {
                best = new Handle(Kind.EDGE, i, h.face(), h.t(), h.point());
            }
        }
        best = closer(best, capHit(s, ray, maxDist, true));
        best = closer(best, capHit(s, ray, maxDist, false));
        return best;
    }

    public static Handle pickVertices(List<Col> pts, int minY, int maxY, Ray ray, double maxDist) {
        Handle best = null;
        for (int i = 0; i < pts.size(); i++) {
            Aabb.Hit h = vertexBox(pts.get(i), minY, maxY).intersect(ray, maxDist);
            if (h != null && (best == null || h.t() < best.t())) {
                best = new Handle(Kind.VERTEX, i, h.face(), h.t(), h.point());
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

    /** The top (y = maxY + 1) or bottom (y = minY) of a polygon, where the column below is inside. */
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
}
