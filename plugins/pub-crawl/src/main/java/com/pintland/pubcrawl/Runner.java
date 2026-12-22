package com.pintland.pubcrawl;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** How somebody is doing. */
final class Runner {

    /** Finished first, then the most drinks, then whoever had their last drink earlier. */
    static final Comparator<Runner> BEST_FIRST = Comparator.<Runner>comparingInt(r -> r.place == 0 ? Integer.MAX_VALUE : r.place)
            .thenComparing(r -> -r.drinks).thenComparing(r -> r.lastDrink);

    final UUID id;
    final String name;
    int drinks, lastDrink;
    /** 1 for the first to finish. 0 while they're still at it. */
    int place;
    boolean atPub, hadWater;
    int clearUntil, shoveAt;

    Runner(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    void drink(int tick) {
        drinks++;
        lastDrink = tick;
    }

    boolean finished() {
        return place > 0;
    }

    /** The winner, or null if nobody has had a single drink. */
    static Runner winner(List<Runner> all) {
        return all.stream().min(BEST_FIRST).filter(r -> r.drinks > 0).orElse(null);
    }
}
