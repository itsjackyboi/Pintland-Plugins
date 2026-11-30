package com.pintland.horror.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pintland.horror.session.Tier;
import org.junit.jupiter.api.Test;

class StaticCurveTest {

    private static final StaticCurve.Tuning DEFAULTS = new StaticCurve.Tuning(
            40, 25, 12, 5, 0.03, 0.7, 2.0, 0.15, 40, 0.1, 1.0, 30, 7);
    private final StaticCurve curve = new StaticCurve(DEFAULTS);

    @Test
    void tiersMatchTheBuildPlanTable() {
        assertEquals(Tier.NONE, curve.tierFor(40.5));
        assertEquals(Tier.FAR, curve.tierFor(40));
        assertEquals(Tier.FAR, curve.tierFor(25));
        assertEquals(Tier.MID, curve.tierFor(24.9));
        assertEquals(Tier.MID, curve.tierFor(12));
        assertEquals(Tier.CLOSE, curve.tierFor(11.9));
        assertEquals(Tier.CLOSE, curve.tierFor(5));
        assertEquals(Tier.IMMINENT, curve.tierFor(4.9));
        assertEquals(Tier.IMMINENT, curve.tierFor(0));
    }

    @Test
    void layersPlayingInEachTier() {
        assertLayers(curve.layers(30, false), true, false, false);   // Far: faint hiss
        assertLayers(curve.layers(18, false), true, true, false);    // Mid: hiss + crackle
        assertLayers(curve.layers(8, false), false, true, true);     // Close: crackle + harsh
        assertLayers(curve.layers(2, false), false, false, true);    // Imminent: harsh (+ heartbeat)
        assertTrue(curve.layers(2, false).heartbeat() > 0);
        assertEquals(StaticCurve.Layers.SILENT, curve.layers(41, false));
    }

    @Test
    void everyLayerRisesSteadilyAsTheKillerApproaches() {
        double prevTotal = -1;
        StaticCurve.Layers prev = curve.layers(40, false);
        for (double d = 39.75; d >= 0; d -= 0.25) {
            StaticCurve.Layers now = curve.layers(d, false);
            // a layer that is playing in both samples never gets quieter
            assertTrue(now.hiss() == 0 || prev.hiss() == 0 || now.hiss() >= prev.hiss(), "hiss at " + d);
            assertTrue(now.crackle() == 0 || prev.crackle() == 0 || now.crackle() >= prev.crackle(), "crackle at " + d);
            assertTrue(now.harsh() == 0 || prev.harsh() == 0 || now.harsh() >= prev.harsh(), "harsh at " + d);
            assertTrue(now.heartbeat() >= prev.heartbeat(), "heartbeat at " + d);
            // and there is always something playing: no gaps
            double total = now.hiss() + now.crackle() + now.harsh();
            assertTrue(total > 0, "silence at " + d);
            prev = now;
            prevTotal = total;
        }
        assertTrue(prevTotal > 0);
    }

    @Test
    void staticStartsBarelyAudibleAndSwellsLate() {
        assertEquals(0.03, curve.layers(40, false).hiss(), 1e-9);       // first hint: barely there
        assertTrue(curve.layers(33, false).hiss() < 0.1);               // still faint well into Far
        assertEquals(0.7, curve.layers(0, false).harsh(), 1e-9);        // loudest at point-blank
        StaticCurve linear = new StaticCurve(new StaticCurve.Tuning(
                40, 25, 12, 5, 0.03, 0.7, 1.0, 0.15, 40, 0.1, 1.0, 30, 7));
        assertTrue(curve.layers(30, false).hiss() < linear.layers(30, false).hiss()); // curve sits below a straight line
    }

    @Test
    void wallsSoftenByTheConfiguredFraction() {
        StaticCurve.Layers open = curve.layers(18, false);
        StaticCurve.Layers walled = curve.layers(18, true);
        assertEquals(open.hiss() * 0.85, walled.hiss(), 1e-9);
        assertEquals(open.crackle() * 0.85, walled.crackle(), 1e-9);
    }

    @Test
    void heartbeatTempoIsContinuousAndSpeedsUp() {
        assertEquals(30, curve.heartbeatInterval(40));
        assertEquals(7, curve.heartbeatInterval(0));
        int prev = curve.heartbeatInterval(40);
        for (double d = 39; d >= 0; d--) {
            int now = curve.heartbeatInterval(d);
            assertTrue(now <= prev && prev - now <= 1, "tempo jump at " + d);
            prev = now;
        }
    }

    private static void assertLayers(StaticCurve.Layers l, boolean hiss, boolean crackle, boolean harsh) {
        assertEquals(hiss, l.hiss() > 0, "hiss");
        assertEquals(crackle, l.crackle() > 0, "crackle");
        assertEquals(harsh, l.harsh() > 0, "harsh");
    }
}
