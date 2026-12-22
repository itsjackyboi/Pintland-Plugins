package com.pintland.zonewars;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZonePathTest {

    private final ZonePath path = new ZonePath(List.of(new Zone(0, 0, 60), new Zone(10, -10, 40), new Zone(18, -2, 8)),
            new ZonePath.Timing(360, 120, 400, 300));

    @Test
    void waitsMovesAndCloses() {
        assertEquals(path.stops().get(0), path.at(0));
        assertEquals(path.stops().get(0), path.at(119));
        assertEquals(ZonePath.Phase.MOVING, path.phase(120));
        assertEquals(new Zone(5, -5, 50), path.at(240));
        assertEquals(path.stops().get(1), path.at(360));
        assertEquals(path.stops().get(2), path.at(720));
        assertEquals(ZonePath.Phase.LAST_STAND, path.phase(720));
        assertEquals(400, path.ticksLeft(720));
        assertEquals(0, path.at(720 + 700).size());
        assertEquals(ZonePath.Phase.CLOSED, path.phase(99999));
    }

    @Test
    void neverJumpsAndNeverGivesGroundBack() {
        for (int t = 1; t < 1500; t++) {
            Zone a = path.at(t - 1), b = path.at(t);
            assertTrue(a.contains(b), "tick " + t);
            assertTrue(a.size() - b.size() < 0.2 && Math.hypot(a.x() - b.x(), a.z() - b.z()) < 0.1, "tick " + t);
        }
    }

    @Test
    void theDeckGoesRoundWithoutRepeats() {
        Deck<Integer> deck = new Deck<>(List.of(1, 2, 3, 4, 5, 6, 7, 8), new Random(5));
        int last = 0;
        for (int round = 0; round < 40; round++) {
            Set<Integer> seen = new HashSet<>();
            for (int i = 0; i < 8; i++) {
                int now = deck.draw();
                assertNotEquals(last, now);
                seen.add(last = now);
            }
            assertEquals(8, seen.size());
        }
    }
}
