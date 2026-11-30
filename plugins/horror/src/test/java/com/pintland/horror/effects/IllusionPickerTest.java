package com.pintland.horror.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pintland.horror.effects.IllusionPicker.Kind;
import com.pintland.horror.effects.SanityRules.Band;
import com.pintland.horror.session.Tier;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IllusionPickerTest {

    private static Map<Kind, Double> w(double figure, double behind, double whisper, double scream) {
        Map<Kind, Double> m = new EnumMap<>(Kind.class);
        m.put(Kind.FIGURE, figure);
        m.put(Kind.BEHIND, behind);
        m.put(Kind.WHISPER, whisper);
        m.put(Kind.SCREAM, scream);
        return m;
    }

    private final IllusionPicker picker = new IllusionPicker(45_000, 0.02, 0.05,
            w(1, 2, 0, 0), w(2, 1, 2, 0.15));

    @Test
    void respectsTheGapTheBandAndImminentDanger() {
        assertTrue(picker.eligible(Band.UNEASY, Tier.NONE, 100_000, 55_000));
        assertFalse(picker.eligible(Band.UNEASY, Tier.NONE, 100_000, 55_001), "45 second gap");
        assertFalse(picker.eligible(Band.NORMAL, Tier.NONE, 100_000, 0), "sane players see nothing");
        assertFalse(picker.eligible(Band.BROKEN, Tier.IMMINENT, 100_000, 0), "never while a killer is Imminent");
        assertTrue(picker.eligible(Band.BROKEN, Tier.CLOSE, 100_000, 0));
    }

    @Test
    void uneasyOnlyGetsFiguresAndFootsteps() {
        for (double r = 0; r < 1; r += 0.01) {
            Kind k = picker.pick(Band.UNEASY, r);
            assertTrue(k == Kind.FIGURE || k == Kind.BEHIND, k + " at " + r);
        }
        assertNull(picker.pick(Band.NORMAL, 0.5));
    }

    @Test
    void falseScreamsAreRareAndBrokenOnly() {
        int screams = 0;
        for (int i = 0; i < 10_000; i++) {
            if (picker.pick(Band.BROKEN, i / 10_000.0) == Kind.SCREAM) screams++;
        }
        assertEquals(0.15 / 5.15, screams / 10_000.0, 0.002);
    }

    @Test
    void brokenIsMoreLikelyThanUneasy() {
        assertTrue(picker.chancePerSecond(Band.BROKEN) > picker.chancePerSecond(Band.UNEASY));
        assertEquals(0, picker.chancePerSecond(Band.NORMAL));
    }
}
