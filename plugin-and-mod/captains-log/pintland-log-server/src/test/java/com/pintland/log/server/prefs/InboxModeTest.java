package com.pintland.log.server.prefs;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Each event goes to the review inbox, files itself, or is never written: the player's choice. */
class InboxModeTest {

    private static PrefsRules.Decision decide(String events, String type, String... locks) {
        return PrefsRules.decide(PrefsDecisionTest.prefs(events, "{}", "{}"), PrefsDecisionTest.rules(locks), PrefsDecisionTest.TABS,
                type, Map.of(), "log", null);
    }

    @Test
    void reviewIsTheDefault() {
        var d = decide("{}", "first-visit");
        assertTrue(d.write());
        assertTrue(d.review());
        assertEquals("review", d.mode());
    }

    @Test
    void gmNotesAndLettersFileThemselves() {
        for (String type : new String[] {"gm", "received-note", "letter"}) {
            var d = decide("{}", type);
            assertTrue(d.write(), type);
            assertFalse(d.review(), type);
            assertEquals("auto", d.mode(), type);
        }
    }

    @Test
    void playerChoosesPerEvent() {
        assertEquals("auto", decide("{\"types\":{\"death\":{\"mode\":\"auto\"}}}", "death").mode());
        assertTrue(decide("{\"types\":{\"gm\":{\"mode\":\"review\"}}}", "gm").review());
        assertFalse(decide("{\"types\":{\"death\":{\"mode\":\"off\"}}}", "death").write());
    }

    @Test
    void oldOnFalseStillMeansOff() {
        assertFalse(decide("{\"types\":{\"death\":{\"on\":false}}}", "death").write());
    }

    @Test
    void lockedEventsAlwaysFileThemselves() {
        var d = decide("{\"types\":{\"gm\":{\"mode\":\"off\"}}}", "gm", "events.gm");
        assertTrue(d.write());
        assertEquals("auto", d.mode());
    }
}
