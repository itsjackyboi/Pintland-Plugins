package com.pintland.pubcrawl;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RulesTest {

    private static final List<String> PUBS = List.of("a", "b", "c", "d", "e", "f", "g");

    @Test
    void aRouteEndsWhereItStartsAndVisitsEveryOtherPubOnce() {
        Set<Integer> lengths = new HashSet<>();
        for (int seed = 0; seed < 300; seed++) {
            Route<String> r = Route.pick(PUBS, 3, 5, false, new Random(seed));
            assertEquals(r.first(), r.stops().getLast());
            assertEquals(r.drinks(), new HashSet<>(r.stops()).size());
            assertEquals(r.stops().getFirst(), r.next(0));
            assertFalse(r.first().equals(r.next(0)));
            assertNull(r.next(r.drinks()));
            lengths.add(r.drinks());
        }
        assertEquals(Set.of(3, 4, 5), lengths);
    }

    @Test
    void anOpeningDrinkComesFirstAndIsOneMore() {
        for (int seed = 0; seed < 100; seed++) {
            Route<String> r = Route.pick(PUBS, 3, 5, true, new Random(seed));
            assertEquals(r.first(), r.next(0));
            assertEquals(r.first(), r.stops().getLast());
            assertTrue(r.drinks() >= 4 && r.drinks() <= 6);
        }
    }

    @Test
    void aSmallTownUsesWhatItHas() {
        assertEquals(3, Route.pick(List.of("a", "b", "c"), 3, 5, false, new Random(1)).drinks());
    }

    private record At(double x, double z) {}

    @Test
    void aLongTownUsesTheMostPubsThatFitInASquare() {
        double town = 100;
        At far = new At(290.5, 30.5);
        List<At> all = List.of(far, new At(10.5, 5.5), new At(30.5, 50.5), new At(60.5, 20.5), new At(69.5, 59.5));
        assertEquals(all.subList(1, 5), Cluster.largest(all, town, At::x, At::z));
        List<At> wide = List.of(new At(10.5, 5.5), new At(110.5, 5.5)); // 101 blocks from end to end
        assertEquals(1, Cluster.largest(wide, town, At::x, At::z).size());
        assertTrue(Cluster.largest(List.<At>of(), town, At::x, At::z).isEmpty());
    }

    private static Runner runner(String name, int drinks, int last, int place) {
        Runner r = new Runner(new UUID(0, name.hashCode()), name);
        for (int i = 0; i < drinks; i++) r.drink(last);
        r.place = place;
        return r;
    }

    @Test
    void finishersComeFirstThenMostDrinksThenTheEarlierDrink() {
        Runner second = runner("second", 4, 900, 2), first = runner("first", 4, 800, 1), many = runner("many", 3, 700, 0),
                late = runner("late", 2, 600, 0), early = runner("early", 2, 500, 0), none = runner("none", 0, 0, 0);
        List<Runner> all = List.of(none, late, second, early, many, first);
        assertEquals(List.of(first, second, many, early, late, none), all.stream().sorted(Runner.BEST_FIRST).toList());
        assertEquals(first, Runner.winner(all));
        assertEquals(early, Runner.winner(List.of(none, late, early)));
        assertNull(Runner.winner(List.of(none)));
    }
}
