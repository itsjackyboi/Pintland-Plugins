package com.pintland.regiontool.common.geom;

/** A small immutable 3D vector, so the maths runs (and is tested) without Minecraft. */
public record V3(double x, double y, double z) {

    public static final V3 ZERO = new V3(0, 0, 0);

    public V3 add(V3 o) {
        return new V3(x + o.x, y + o.y, z + o.z);
    }

    public V3 sub(V3 o) {
        return new V3(x - o.x, y - o.y, z - o.z);
    }

    public V3 mul(double s) {
        return new V3(x * s, y * s, z * s);
    }

    public double dot(V3 o) {
        return x * o.x + y * o.y + z * o.z;
    }

    public double length() {
        return Math.sqrt(dot(this));
    }

    public V3 normalize() {
        double l = length();
        return l < 1e-12 ? this : mul(1 / l);
    }

    public double get(int axis) {
        return axis == 0 ? x : axis == 1 ? y : z;
    }
}
