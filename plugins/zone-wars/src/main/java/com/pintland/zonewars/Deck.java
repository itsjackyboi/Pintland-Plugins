package com.pintland.zonewars;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/** Draws at random without repeats until everything has been drawn, and never the same twice in a row. */
final class Deck<T> {

    private final List<T> all;
    private final Random random;
    private final Deque<T> left = new ArrayDeque<>();
    private T last;

    Deck(List<T> all, Random random) {
        this.all = List.copyOf(all);
        this.random = random;
    }

    T draw() {
        if (left.isEmpty()) {
            List<T> order = new ArrayList<>(all);
            Collections.shuffle(order, random);
            if (order.size() > 1 && order.getFirst().equals(last)) Collections.swap(order, 0, order.size() - 1);
            left.addAll(order);
        }
        return last = left.poll();
    }
}
