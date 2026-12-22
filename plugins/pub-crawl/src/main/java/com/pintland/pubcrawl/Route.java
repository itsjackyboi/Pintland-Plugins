package com.pintland.pubcrawl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Where the drinks are, in order. The race starts at {@code first}, and that's also where the last drink is. */
record Route<T>(T first, List<T> stops) {

    /** @param opening whether there's also a drink at the first pub before setting off */
    static <T> Route<T> pick(List<T> pubs, int fewest, int most, boolean opening, Random random) {
        List<T> order = new ArrayList<>(pubs);
        Collections.shuffle(order, random);
        int top = Math.min(most, order.size());
        order = order.subList(0, Math.min(top, fewest + random.nextInt(Math.max(1, top - fewest + 1))));
        T first = order.getFirst();
        List<T> stops = new ArrayList<>(opening ? order : order.subList(1, order.size()));
        stops.add(first);
        return new Route<>(first, List.copyOf(stops));
    }

    int drinks() {
        return stops.size();
    }

    /** Where the next drink is for somebody who had this many. Null after the last. */
    T next(int drinks) {
        return drinks < stops.size() ? stops.get(drinks) : null;
    }
}
