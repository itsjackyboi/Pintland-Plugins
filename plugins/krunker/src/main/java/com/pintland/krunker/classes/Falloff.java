package com.pintland.krunker.classes;

/** Projectiles lose damage with distance: full until {@code start} blocks, {@code minimum} from {@code end} on. */
public record Falloff(double start, double end, double minimum) {

    public static final Falloff NONE = new Falloff(0, 0, 1);

    public double at(double distance) {
        if (minimum >= 1 || distance <= start) return 1;
        if (distance >= end) return minimum;
        return 1 - (1 - minimum) * (distance - start) / (end - start);
    }
}
