package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
import java.util.List;

/**
 * Every change the tool can make to a shape. Each method returns a new shape and never edits
 * blocks. Results are kept inside the world's build height.
 */
public final class Edits {
    private Edits() {}

    /**
     * Drags one face of a box along its own axis, or the top or bottom of a polygon. Only that face
     * moves. It stops at the opposite face, so the box is always at least one block thick.
     *
     * @param grab where the face was grabbed (the ray hit point when the drag started)
     */
    public static Shape dragFace(Shape s, Face face, V3 grab, Ray ray, int worldMinY, int worldMaxY) {
        double along = ray.closestOnLine(grab, face.normal());
        if (Double.isNaN(along)) return s;
        double pos = grab.get(face.axis) + (face.max ? along : -along);
        return setFace(s, face, (int) Math.round(pos), worldMinY, worldMaxY);
    }

    /**
     * Puts one face on the block boundary at {@code edge} (world coordinate, between blocks).
     * For a high face the last block inside is {@code edge - 1}; for a low face it is {@code edge}.
     */
    public static Shape setFace(Shape s, Face face, int edge, int worldMinY, int worldMaxY) {
        if (face.axis == 1) {
            int minY = s.minY(), maxY = s.maxY();
            if (face.max) maxY = clamp(edge - 1, minY, worldMaxY);
            else minY = clamp(edge, worldMinY, maxY);
            return s.withY(minY, maxY);
        }
        if (!s.isCuboid()) return s; // a polygon's sides move by their corners
        Col lo = s.points().get(0), hi = s.points().get(1);
        int x0 = lo.x(), z0 = lo.z(), x1 = hi.x(), z1 = hi.z();
        if (face.axis == 0) {
            if (face.max) x1 = Math.max(edge - 1, x0);
            else x0 = Math.min(edge, x1);
        } else {
            if (face.max) z1 = Math.max(edge - 1, z0);
            else z0 = Math.min(edge, z1);
        }
        return Shape.cuboid(x0, s.minY(), z0, x1, s.maxY(), z1);
    }

    /** Moves one face a whole block in or out (scroll or arrow keys on a hovered face). */
    public static Shape nudgeFace(Shape s, Face face, int blocks, int worldMinY, int worldMaxY) {
        int edge = switch (face.axis) {
            case 0 -> face.max ? s.maxX() + 1 : s.minX();
            case 1 -> face.max ? s.maxY() + 1 : s.minY();
            default -> face.max ? s.maxZ() + 1 : s.minZ();
        };
        return setFace(s, face, edge + (face.max ? blocks : -blocks), worldMinY, worldMaxY);
    }

    /**
     * Moves the whole shape by the blocks the pointer has travelled since the grab, over the
     * horizontal plane through the grab point. Grabbing the top or bottom moves it up and down.
     */
    public static Shape dragMove(Shape start, Face grabbedFace, V3 grab, Ray ray, double maxDist, int worldMinY, int worldMaxY) {
        if (grabbedFace != null && grabbedFace.axis == 1) {
            double along = ray.closestOnLine(grab, new V3(0, 1, 0));
            if (Double.isNaN(along)) return start;
            int dy = (int) Math.round(along);
            return moveClamped(start, 0, dy, 0, worldMinY, worldMaxY);
        }
        V3 p = ray.hitPlaneY(grab.y(), maxDist);
        if (p == null) return start;
        int dx = (int) Math.floor(p.x()) - (int) Math.floor(grab.x());
        int dz = (int) Math.floor(p.z()) - (int) Math.floor(grab.z());
        return start.translate(dx, 0, dz);
    }

    /** Moves the shape, but not through the floor or ceiling of the world: it stops there whole. */
    public static Shape moveClamped(Shape s, int dx, int dy, int dz, int worldMinY, int worldMaxY) {
        if (s.minY() + dy < worldMinY) dy = worldMinY - s.minY();
        if (s.maxY() + dy > worldMaxY) dy = worldMaxY - s.maxY();
        return s.translate(dx, dy, dz);
    }

    /** The column under a point, for dragging corners over the plane they were grabbed at. */
    public static Col columnAt(Ray ray, double planeY, double maxDist) {
        V3 p = ray.hitPlaneY(planeY, maxDist);
        return p == null ? null : new Col((int) Math.floor(p.x()), (int) Math.floor(p.z()));
    }

    public static List<Col> setPoint(List<Col> pts, int i, Col c) {
        List<Col> out = new ArrayList<>(pts);
        out.set(i, c);
        return out;
    }

    /** Adds a corner in edge i, between corner i and corner i + 1. */
    public static List<Col> insertAfter(List<Col> pts, int i, Col c) {
        List<Col> out = new ArrayList<>(pts);
        out.add(i + 1, c);
        return out;
    }

    /** Removes corner i, unless that would leave fewer than 3. */
    public static List<Col> removePoint(List<Col> pts, int i) {
        if (pts.size() <= 3) return pts;
        List<Col> out = new ArrayList<>(pts);
        out.remove(i);
        return out;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
