package com.pintland.minigameshub.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpotTest {

    @Test
    void survivesPackingAnywhereInTheWorld() {
        for (int[] p : new int[][]{{0, 0, 0}, {-1, -64, -1}, {5_300_000, 319, -7_100_000}, {-29_999_999, -2032, 29_999_999}}) {
            long s = Spot.pack(p[0], p[1], p[2]);
            assertEquals(p[0], Spot.x(s));
            assertEquals(p[1], Spot.y(s));
            assertEquals(p[2], Spot.z(s));
        }
    }
}
