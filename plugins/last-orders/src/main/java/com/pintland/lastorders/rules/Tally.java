package com.pintland.lastorders.rules;

import java.util.Collection;
import java.util.Comparator;

/** What one player did in the match. */
public final class Tally {

    public record Points(int kill, int plant, int defuse) {}

    public final String name;
    public int kills, deaths, plants, defuses;

    public Tally(String name) {
        this.name = name;
    }

    int worth(Points p) {
        return kills * p.kill + plants * p.plant + defuses * p.defuse;
    }

    /** The most points, then the fewest deaths. Null if nobody did anything. */
    public static Tally best(Collection<Tally> all, Points points) {
        return all.stream().max(Comparator.<Tally>comparingInt(t -> t.worth(points)).thenComparingInt(t -> -t.deaths))
                .filter(t -> t.worth(points) > 0).orElse(null);
    }
}
