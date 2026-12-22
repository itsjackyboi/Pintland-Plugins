package com.pintland.lowgravity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CampTimerTest {

    private final CampTimer timer = new CampTimer(8, 0, 64, 0, 0);

    @Test
    void smallStepsDontHelp() {
        assertEquals(5, timer.update(5, 64, 5, true, 5));
        assertEquals(15, timer.update(-7, 64, 0, true, 15));
    }

    @Test
    void movingAwayStartsOver() {
        assertEquals(0, timer.update(9, 64, 0, true, 10));
        assertEquals(3, timer.update(9, 64, 0, true, 13));
    }

    @Test
    void jumpingOnTheSpotIsCampingButAHigherRoofIsNot() {
        assertEquals(10, timer.update(0, 75, 0, false, 10));
        assertEquals(0, timer.update(0, 75, 0, true, 11));
    }
}
