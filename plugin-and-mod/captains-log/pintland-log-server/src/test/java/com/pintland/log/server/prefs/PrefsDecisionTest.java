package com.pintland.log.server.prefs;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.server.config.Customization;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The server, not the client, decides what a player's book records. */
class PrefsDecisionTest {

    static final List<String> TABS = List.of("log", "journal", "places", "quotes", "ledger", "trash");

    static com.pintland.log.server.config.Customization rules(String... locks) {
        return new com.pintland.log.server.config.Customization(Set.of(locks), 12, 300, true, true, 20, false, true, 256, 50, true);
    }

    static PrefsRules.Prefs prefs(String events, String tabs, String wording) {
        return new PrefsRules.Prefs(json(events), json(tabs), json(wording));
    }

    static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void switchedOffEventsAreNotWritten() {
        var p = prefs("{\"types\":{\"death\":{\"on\":false}}}", "{}", "{}");
        assertFalse(PrefsRules.decide(p, rules(), TABS, "death", Map.of(), "log", null).write());
        assertTrue(PrefsRules.decide(p, rules(), TABS, "first-visit", Map.of(), "log", null).write());
    }

    @Test
    void adminLocksWin() {
        var p = prefs("{\"types\":{\"gm\":{\"on\":false,\"tab\":\"journal\"}}}", "{}", "{\"types\":{\"gm\":[\"mine\"]}}");
        var d = PrefsRules.decide(p, rules("events.gm"), TABS, "gm", Map.of(), "log", null);
        assertTrue(d.write());
        assertEquals("log", d.tab());
        assertTrue(d.ownLines().isEmpty());
    }

    @Test
    void thresholdsSkipSmallAmounts() {
        var p = prefs("{\"types\":{\"duckets-in\":{\"min\":50}}}", "{}", "{}");
        assertFalse(PrefsRules.decide(p, rules(), TABS, "duckets-in", Map.of("amount", "12"), "log", null).write());
        assertTrue(PrefsRules.decide(p, rules(), TABS, "duckets-in", Map.of("amount", "1,250"), "log", null).write());
    }

    @Test
    void routesIntoTheirOwnTabButOnlyIfItExists() {
        var withTab = prefs("{\"types\":{\"notable-item\":{\"tab\":\"u-treasure\"}}}", "{\"tabs\":[{\"id\":\"u-treasure\",\"title\":\"Treasure\"}]}", "{}");
        assertEquals("u-treasure", PrefsRules.decide(withTab, rules(), TABS, "notable-item", Map.of(), "log", null).tab());
        var noTab = prefs("{\"types\":{\"notable-item\":{\"tab\":\"u-treasure\"}}}", "{}", "{}");
        assertEquals("log", PrefsRules.decide(noTab, rules(), TABS, "notable-item", Map.of(), "log", null).tab());
        var trash = prefs("{\"types\":{\"death\":{\"tab\":\"trash\"}}}", "{}", "{}");
        assertEquals("log", PrefsRules.decide(trash, rules(), TABS, "death", Map.of(), "log", null).tab(), "never straight into the Trash");
    }

    @Test
    void deletedTabsSendEntriesWhereTheirPagesWent() {
        var p = prefs("{}", "{\"tabs\":[{\"id\":\"quotes\",\"removed\":true,\"into\":\"u-sayings\"},{\"id\":\"u-sayings\"}]}", "{}");
        assertEquals("u-sayings", PrefsRules.decide(p, rules(), TABS, "quote", Map.of(), "quotes", null).tab());
        var binned = prefs("{}", "{\"tabs\":[{\"id\":\"log\",\"removed\":true}]}", "{}");
        assertEquals("journal", PrefsRules.decide(binned, rules(), TABS, "death", Map.of(), "log", null).tab());
    }

    @Test
    void ownWordingIsCleanedAndCanBeLocked() {
        var p = prefs("{}", "{}", "{\"types\":{\"death\":[\"Done for by {killer}, owing {amount}\", \"\"]}}");
        var d = PrefsRules.decide(p, rules(), TABS, "death", Map.of(), "log", null);
        assertEquals(List.of("Done for by {killer}, owing amount"), d.ownLines());
        assertTrue(PrefsRules.decide(p, rules("wording"), TABS, "death", Map.of(), "log", null).ownLines().isEmpty());
    }
}
