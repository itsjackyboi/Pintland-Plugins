package com.pintland.minigameshub.kit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PointerTest {

    /** What lies clockwise around someone, starting straight ahead when looking south: south, south-west, west... */
    private static final double[][] CLOCKWISE = {{0, 9}, {-9, 9}, {-9, 0}, {-9, -9}, {0, -9}, {9, -9}, {9, 0}, {9, 9}};
    private static final String ARROWS = "↑↗→↘↓↙←↖";

    @Test
    void eightDirectionsWhicheverWayTheyLook() {
        for (int look = 0; look < 8; look++) {
            for (int full = -720; full <= 720; full += 360) {
                for (int turn = 0; turn < 8; turn++) {
                    double[] to = CLOCKWISE[(look + turn) % 8];
                    assertEquals(ARROWS.charAt(turn), Toolkit.arrow(to[0], to[1], look * 45 + full), "looking " + look + ", turn " + turn);
                }
            }
        }
    }

    @Test
    void eachArrowCoversAnEighth() {
        assertEquals('↑', Toolkit.arrow(0, 9, 22));
        assertEquals('↑', Toolkit.arrow(0, 9, -22));
        assertEquals('↖', Toolkit.arrow(0, 9, 23));
        assertEquals('↗', Toolkit.arrow(0, 9, -23));
    }

    @Test
    void standingOnIt() {
        assertEquals('↑', Toolkit.arrow(0.1, -0.2, 137));
    }
}
