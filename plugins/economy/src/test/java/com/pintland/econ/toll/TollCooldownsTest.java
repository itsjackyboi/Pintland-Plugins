package com.pintland.econ.toll;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TollCooldownsTest {

    private static final long TEN_MIN = 10 * 60_000L;
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void chargedOncePerCooldown() {
        TollCooldowns c = new TollCooldowns();
        assertTrue(c.shouldCharge(alice, "barley_road", 0, TEN_MIN));
        assertFalse(c.shouldCharge(alice, "barley_road", 1, TEN_MIN));          // same tick (rider double event)
        assertFalse(c.shouldCharge(alice, "barley_road", TEN_MIN - 1, TEN_MIN));
        assertTrue(c.shouldCharge(alice, "barley_road", TEN_MIN, TEN_MIN));      // exactly 10 min later
    }

    @Test
    void cooldownsArePerPlayerAndPerToll() {
        TollCooldowns c = new TollCooldowns();
        assertTrue(c.shouldCharge(alice, "barley_road", 0, TEN_MIN));
        assertTrue(c.shouldCharge(bob, "barley_road", 0, TEN_MIN));
        assertTrue(c.shouldCharge(alice, "shanty_docks", 0, TEN_MIN));
    }

    @Test
    void zeroCooldownChargesEverySeparateCrossing() {
        TollCooldowns c = new TollCooldowns();
        assertTrue(c.shouldCharge(alice, "gate", 0, 0));
        assertFalse(c.shouldCharge(alice, "gate", 50, 0), "move + vehicle event on the same crossing: charged once");
        assertTrue(c.shouldCharge(alice, "gate", TollCooldowns.SAME_CROSSING_MS, 0));
    }

    @Test
    void forgetAndPrune() {
        TollCooldowns c = new TollCooldowns();
        c.shouldCharge(alice, "gate", 0, TEN_MIN);
        c.forgetToll("gate");
        assertTrue(c.shouldCharge(alice, "gate", 1, TEN_MIN), "removed + re-created toll starts fresh");
        c.prune(TEN_MIN + 1, TEN_MIN);
        assertTrue(c.shouldCharge(alice, "gate", TEN_MIN + 2, TEN_MIN));
    }
}
