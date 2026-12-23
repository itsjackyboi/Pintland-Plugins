package com.pintland.lastorders.map;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MapTest {

    private static final Fairness.Limits LIMITS = new Fairness.Limits(5, 9, 9, 15, 3);

    @Test
    void walksAroundWallsAndUpSteps() {
        // A 20 x 20 floor with a wall at x = 10 that's open at z = 0, and one step up behind it.
        WalkMap m = WalkMap.from(2, 64, 10, (x, y, z) -> x >= 0 && x < 20 && z >= 0 && z < 20 && (x != 10 || z == 0) && y == (x > 12 ? 65 : 64));
        assertEquals(20 * 20 - 19, m.size());
        int from = m.near(2, 64, 10), to = m.near(18, 64, 10);
        assertTrue(to >= 0, "one step higher counts");
        double d = m.distance(from, to);
        assertTrue(d > 26 && d < 30, "round the wall, with diagonals: " + d);
        assertEquals(0, m.distance(from, from));
    }

    @Test
    void whatCantBeReachedIsNotOnTheMap() {
        WalkMap m = WalkMap.from(0, 64, 0, (x, y, z) -> y == 64 && Math.abs(z) < 5 && Math.abs(x) < 20 && x != 5);
        assertEquals(-1, m.near(8, 64, 0));
        assertEquals(Double.POSITIVE_INFINITY, m.distance(m.near(0, 64, 0), -1));
        assertEquals(m.near(4, 64, 0), m.closest(9, 64, 0.5), "the keg goes to the nearest spot people can get to");
        assertEquals(0, WalkMap.from(5, 64, 0, (x, y, z) -> false).size());
    }

    @Test
    void fairness() {
        assertEquals(List.of(), new Fairness(12, 13, 4, 5, 7, 12).warnings(LIMITS));
        assertTrue(new Fairness(12, 13, 4, 5, 14, 12).warnings(LIMITS).getFirst().contains("too far apart"));
        assertTrue(new Fairness(12, 13, 4, 5, 2, 12).warnings(LIMITS).getFirst().contains("very close"));
        assertEquals(1, new Fairness(12, 13, 11, 5, 7, 12).warnings(LIMITS).size());
        assertEquals(2, new Fairness(5, 10, 1, 5, 7, 12).warnings(LIMITS).size());
    }
}
