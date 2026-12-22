package com.pintland.krunker.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BowMathTest {

    private static double vanilla(double seconds) {
        return Math.min(1, (seconds * seconds + 2 * seconds) / 3);
    }

    @Test
    void halfTheDrawTimeGivesFullPower() {
        assertEquals(1, BowMath.quicken(vanilla(0.5), 0.5), 1e-9);
        assertEquals(vanilla(0.6), BowMath.quicken(vanilla(0.3), 0.5), 1e-9);
        assertEquals(vanilla(0.7), BowMath.quicken(vanilla(0.7), 1), 1e-9);
        assertEquals(1, BowMath.quicken(1, 0.5));
        assertEquals(0, BowMath.quicken(0, 0.5));
    }
}
