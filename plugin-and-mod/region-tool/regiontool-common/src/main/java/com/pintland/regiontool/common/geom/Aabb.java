package com.pintland.regiontool.common.geom;

/** An axis-aligned box in world space (not blocks: a block at x spans x to x + 1). */
public record Aabb(V3 min, V3 max) {

    /** Where a ray meets a box: distance along the ray and the face it touches. */
    public record Hit(double t, Face face, V3 point) {}

    /** The space covered by the blocks of a cuboid shape, from min corner to max corner plus one. */
    public static Aabb ofBlocks(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new Aabb(new V3(minX, minY, minZ), new V3(maxX + 1, maxY + 1, maxZ + 1));
    }

    public Aabb inflate(double d) {
        return new Aabb(min.sub(new V3(d, d, d)), max.add(new V3(d, d, d)));
    }

    public boolean contains(V3 p) {
        return p.x() >= min.x() && p.x() <= max.x() && p.y() >= min.y() && p.y() <= max.y() && p.z() >= min.z() && p.z() <= max.z();
    }

    /**
     * Slab test. From outside, the face the ray enters by. From inside (standing within a big
     * selection), the face it leaves by, which is the wall you are looking at.
     *
     * @return null if the ray misses or the hit is further than {@code maxDist}
     */
    public Hit intersect(Ray ray, double maxDist) {
        double tNear = Double.NEGATIVE_INFINITY, tFar = Double.POSITIVE_INFINITY;
        int nearAxis = -1, farAxis = -1;
        boolean nearMax = false, farMax = false;
        for (int axis = 0; axis < 3; axis++) {
            double o = ray.origin().get(axis), d = ray.dir().get(axis);
            double lo = min.get(axis), hi = max.get(axis);
            if (Math.abs(d) < 1e-12) {
                if (o < lo || o > hi) return null;
                continue;
            }
            double t1 = (lo - o) / d, t2 = (hi - o) / d;
            boolean t1IsLo = true;
            if (t1 > t2) {
                double tmp = t1;
                t1 = t2;
                t2 = tmp;
                t1IsLo = false;
            }
            if (t1 > tNear) {
                tNear = t1;
                nearAxis = axis;
                nearMax = !t1IsLo;
            }
            if (t2 < tFar) {
                tFar = t2;
                farAxis = axis;
                farMax = t1IsLo;
            }
            if (tNear > tFar) return null;
        }
        if (tFar < 0) return null;
        if (tNear >= 0) {
            return tNear > maxDist || nearAxis < 0 ? null : new Hit(tNear, Face.of(nearAxis, nearMax), ray.at(tNear));
        }
        return tFar > maxDist || farAxis < 0 ? null : new Hit(tFar, Face.of(farAxis, farMax), ray.at(tFar));
    }
}
