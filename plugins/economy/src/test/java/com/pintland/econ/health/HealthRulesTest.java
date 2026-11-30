package com.pintland.econ.health;

import org.junit.jupiter.api.Test;

import static com.pintland.econ.health.HealthLevel.CRITICAL;
import static com.pintland.econ.health.HealthLevel.HEALTHY;
import static com.pintland.econ.health.HealthLevel.WARNING;
import static com.pintland.econ.health.HealthLevel.WATCH;
import static org.junit.jupiter.api.Assertions.assertEquals;

class HealthRulesTest {

    private static final HealthSettings S = HealthSettings.DEFAULTS; // 50/25/10 %, margin 5 %
    private static final long HEALTHY_BAL = 10_000_00;

    private static HealthLevel at(double pct, HealthLevel prev) {
        return HealthRules.level(Math.round(HEALTHY_BAL * pct), HEALTHY_BAL, prev, S);
    }

    @Test
    void goingDownIsImmediate() {
        assertEquals(HEALTHY, at(0.60, null));
        assertEquals(WATCH, at(0.49, HEALTHY));
        assertEquals(WARNING, at(0.24, WATCH));
        assertEquals(CRITICAL, at(0.05, WARNING));
        assertEquals(CRITICAL, at(0.0, null));
    }

    @Test
    void comingBackUpNeedsTheMargin() {
        assertEquals(WARNING, at(0.27, WARNING), "just over 25% isn't enough");
        assertEquals(WATCH, at(0.31, WARNING), "25% + 5% margin cleared");
        assertEquals(WATCH, at(0.53, WATCH), "just over 50%");
        assertEquals(HEALTHY, at(0.56, WATCH));
        assertEquals(WATCH, at(0.40, CRITICAL), "big recoveries jump several levels");
    }

    @Test
    void hoveringOnALineDoesntFlap() {
        HealthLevel l = HEALTHY;
        int changes = 0;
        for (int i = 0; i < 100; i++) {
            HealthLevel n = at(i % 2 == 0 ? 0.249 : 0.252, l);
            if (n != l) {
                changes++;
            }
            l = n;
        }
        assertEquals(1, changes, "one drop to WARNING, then it stays");
    }

    @Test
    void zeroHealthyBalanceIsNeverInTrouble() {
        assertEquals(HEALTHY, HealthRules.level(0, 0, null, S));
    }
}
