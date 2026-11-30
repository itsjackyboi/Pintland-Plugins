package com.pintland.regiontool.common.geom;

/** A ray from the eye, {@code dir} normalised. */
public record Ray(V3 origin, V3 dir) {

    public Ray {
        dir = dir.normalize();
    }

    public V3 at(double t) {
        return origin.add(dir.mul(t));
    }

    /**
     * Where this ray crosses the horizontal plane at height {@code y}, or null when it runs parallel,
     * points away, or would cross further than {@code maxDist}.
     */
    public V3 hitPlaneY(double y, double maxDist) {
        if (Math.abs(dir.y()) < 1e-6) return null;
        double t = (y - origin.y()) / dir.y();
        if (t < 0 || t > maxDist) return null;
        return at(t);
    }

    /**
     * The point on the line {@code p + s * d} closest to this ray, as {@code s}. Used to drag a face
     * along its axis: grab a face, and wherever you point, the face follows along its own direction.
     * Returns NaN when the ray runs (nearly) along the line, so the caller can leave the face alone.
     */
    public double closestOnLine(V3 p, V3 d) {
        V3 w0 = p.sub(origin);
        double a = d.dot(d), b = d.dot(dir), c = dir.dot(dir);
        double dd = d.dot(w0), e = dir.dot(w0);
        double denom = a * c - b * b;
        if (Math.abs(denom) < 1e-4 * a * c) return Double.NaN;
        double s = (b * e - c * dd) / denom;
        double t = (a * e - b * dd) / denom;
        if (t < 0) return Double.NaN; // the closest point is behind the eye
        return s;
    }
}
