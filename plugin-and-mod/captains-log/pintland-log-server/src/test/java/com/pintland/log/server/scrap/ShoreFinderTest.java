package com.pintland.log.server.scrap;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** A bottle always washes up 50 to 100 blocks from where it was thrown, on a shore if there is one. */
class ShoreFinderTest {

    /** An island world: land inside a circle of radius r around (cx, cz), sea everywhere else. */
    private static ShoreFinder.World island(int cx, int cz, double r) {
        return new ShoreFinder.World() {
            @Override
            public int topY(int x, int z) {
                return 63;
            }

            @Override
            public boolean isLand(int x, int z) {
                return Math.hypot(x - cx, z - cz) <= r;
            }

            @Override
            public boolean isWater(int x, int z) {
                return !isLand(x, z);
            }
        };
    }

    @Test
    void alwaysInsideTheRing() {
        ShoreFinder.World all = island(0, 0, 10_000); // all land: dry spots only
        Random rnd = new Random(42);
        for (int i = 0; i < 500; i++) {
            var s = ShoreFinder.find(1000, -2000, rnd, all, 40);
            assertNotNull(s);
            double d = Math.hypot(s.x() - 1000, s.z() + 2000);
            assertTrue(d >= ShoreFinder.MIN && d <= ShoreFinder.MAX, "distance " + d);
        }
    }

    @Test
    void prefersTheShore() {
        ShoreFinder.World w = island(75, 0, 12); // an island 75 blocks out: its beach is in the ring
        Random rnd = new Random(7);
        int shores = 0;
        for (int i = 0; i < 200; i++) {
            var s = ShoreFinder.find(0, 0, rnd, w, 400);
            if (s != null) {
                assertTrue(w.isLand(s.x(), s.z()));
                if (s.shore()) {
                    shores++;
                    assertTrue(w.isWater(s.x() + 1, s.z()) || w.isWater(s.x() - 1, s.z())
                            || w.isWater(s.x(), s.z() + 1) || w.isWater(s.x(), s.z() - 1));
                }
            }
        }
        assertTrue(shores > 0, "found the beach");
    }

    @Test
    void openSeaGivesNothing() {
        assertNull(ShoreFinder.find(0, 0, new Random(1), island(5000, 5000, 3), 100));
    }

    @Test
    void restsOnTopOfTheBlock() {
        var s = ShoreFinder.find(0, 0, new Random(3), island(0, 0, 10_000), 10);
        assertEquals(64, s.y());
    }
}
