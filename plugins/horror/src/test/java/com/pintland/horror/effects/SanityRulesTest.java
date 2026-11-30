package com.pintland.horror.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pintland.horror.effects.SanityRules.Band;
import com.pintland.horror.session.Tier;
import org.junit.jupiter.api.Test;

class SanityRulesTest {

    private final SanityRules rules = new SanityRules(
            new SanityRules.Tuning(100, 60, 30, 15, SanityRules.DEFAULT_GROUP_DRAIN, 1.5, 30, 15));

    @Test
    void bandsMatchTheBuildPlanTable() {
        assertEquals(Band.NORMAL, rules.band(100));
        assertEquals(Band.NORMAL, rules.band(60));
        assertEquals(Band.UNEASY, rules.band(59.9));
        assertEquals(Band.UNEASY, rules.band(30));
        assertEquals(Band.BROKEN, rules.band(29.9));
        assertEquals(Band.BROKEN, rules.band(0));
    }

    @Test
    void biggerGroupsDrainSlowerAloneDrainsFastest() {
        double prev = Double.POSITIVE_INFINITY;
        for (int group = 1; group <= 5; group++) {
            double drain = 100 - rules.step(100, group, Tier.NONE, 1);
            assertTrue(drain > 0, "always drains, group of " + group);
            assertTrue(drain < prev, "group of " + group + " drains slower than " + (group - 1));
            prev = drain;
        }
        // groups bigger than the list use the last entry
        assertEquals(rules.groupDrain(5), rules.groupDrain(9), 1e-9);
    }

    @Test
    void aKillerAtCloseOrImminentDrainsExtra() {
        double calm = rules.step(100, 5, Tier.NONE, 1);
        assertEquals(calm - 1.5, rules.step(100, 5, Tier.CLOSE, 1), 1e-9);
        assertEquals(calm - 1.5, rules.step(100, 5, Tier.IMMINENT, 1), 1e-9);
        assertEquals(calm, rules.step(100, 5, Tier.MID, 1), 1e-9, "Far and Mid add nothing");
    }

    @Test
    void sanityNeverGoesBackUp() {
        double s = 50;
        for (int group = 1; group <= 8; group++) {
            for (Tier tier : Tier.values()) {
                assertTrue(rules.step(s, group, tier, 1) <= s, "rose with group " + group + " at " + tier);
            }
        }
        assertEquals(0, rules.step(0.05, 1, Tier.IMMINENT, 1), 1e-9);
    }

    @Test
    void allFiveTogetherAreBelowHalfWithinTenMinutes() {
        double s = 100;
        for (int second = 0; second < 600; second++) {
            s = rules.step(s, 5, Tier.NONE, 1);
        }
        assertTrue(s < 50, "sanity after 10 minutes in a group of five: " + s);
        assertTrue(s > 30, "but not already broken: " + s);
    }

    @Test
    void watchingACatchCostsSanityOnlyNearby() {
        assertEquals(85, rules.afterCatch(100, 10), 1e-9);
        assertEquals(100, rules.afterCatch(100, 31), 1e-9);
    }

    @Test
    void staticNeverLiesWhileAKillerIsImminent() {
        for (Band band : Band.values()) {
            assertFalse(rules.mayDropOut(band, Tier.IMMINENT), band.name());
            assertFalse(rules.mayBurst(band, Tier.IMMINENT), band.name());
        }
    }

    @Test
    void liesFollowTheBands() {
        assertFalse(rules.mayBurst(Band.NORMAL, Tier.NONE));
        assertTrue(rules.mayBurst(Band.UNEASY, Tier.NONE));
        assertFalse(rules.mayBurst(Band.UNEASY, Tier.FAR), "bursts only fake a killer that is not there");
        assertFalse(rules.mayDropOut(Band.UNEASY, Tier.CLOSE));
        assertTrue(rules.mayDropOut(Band.BROKEN, Tier.CLOSE));
        assertFalse(rules.mayDropOut(Band.BROKEN, Tier.NONE));
    }
}
