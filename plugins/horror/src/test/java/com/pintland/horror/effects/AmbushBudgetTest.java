package com.pintland.horror.effects;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pintland.horror.effects.AmbushBudget.Type;
import com.pintland.horror.session.Tier;
import org.junit.jupiter.api.Test;

class AmbushBudgetTest {

    private static final long MIN = 60_000;
    private final AmbushBudget budget = new AmbushBudget(4 * MIN, 3, 3 * MIN);

    @Test
    void noneInTheFirstThreeMinutes() {
        assertFalse(budget.allowed(3 * MIN - 1, Long.MAX_VALUE, 0, Tier.NONE));
        assertTrue(budget.allowed(3 * MIN, Long.MAX_VALUE, 0, Tier.NONE));
    }

    @Test
    void atMostOneEveryFourMinutes() {
        assertFalse(budget.allowed(30 * MIN, 4 * MIN - 1, 1, Tier.NONE));
        assertTrue(budget.allowed(30 * MIN, 4 * MIN, 1, Tier.NONE));
    }

    @Test
    void atMostThreeInTotal() {
        assertTrue(budget.allowed(30 * MIN, Long.MAX_VALUE, 2, Tier.NONE));
        assertFalse(budget.allowed(30 * MIN, Long.MAX_VALUE, 3, Tier.NONE));
    }

    @Test
    void neverWhileAKillerIsImminent() {
        assertFalse(budget.allowed(30 * MIN, Long.MAX_VALUE, 0, Tier.IMMINENT));
        assertTrue(budget.allowed(30 * MIN, Long.MAX_VALUE, 0, Tier.CLOSE));
    }

    @Test
    void neverTheSameTypeTwiceInARow() {
        for (Type last : Type.values()) {
            for (double r = 0; r < 1; r += 0.05) {
                assertNotEquals(last, budget.pick(last, r));
            }
        }
        // with no previous ambush every type is possible
        assertTrue(budget.pick(null, 0) == Type.STING && budget.pick(null, 0.99) == Type.FIGURE);
    }
}
