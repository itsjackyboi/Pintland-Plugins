package com.pintland.pubcrawl;

import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * The play area is a square inside the town, so in a long, narrow town not every pub can be part of the same race.
 * This finds the most that can.
 */
final class Cluster {

    private Cluster() {}

    /** @param room the longest side of a square that fits in the town */
    static <T> List<T> largest(List<T> all, double room, ToDoubleFunction<T> x, ToDoubleFunction<T> z) {
        List<T> best = List.of();
        for (T left : all) {
            for (T top : all) {
                double x0 = Math.floor(x.applyAsDouble(left)), z0 = Math.floor(z.applyAsDouble(top));
                List<T> in = all.stream().filter(p -> x.applyAsDouble(p) >= x0 && Math.floor(x.applyAsDouble(p)) <= x0 + room - 1
                        && z.applyAsDouble(p) >= z0 && Math.floor(z.applyAsDouble(p)) <= z0 + room - 1).toList();
                if (in.size() > best.size()) best = in;
            }
        }
        return best;
    }
}
