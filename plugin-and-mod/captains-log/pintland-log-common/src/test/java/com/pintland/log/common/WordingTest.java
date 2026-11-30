package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A player's own wording is made safe before the server ever uses it. */
class WordingTest {

    @Test
    void keepsOnlyPlaceholdersTheEventFills() {
        Set<String> death = Wording.allowed("death", null);
        assertTrue(death.containsAll(Set.of("player", "location", "date", "cause", "killer")));
        assertEquals("Died of {cause} near {location}, owing amount",
                Wording.clean("Died of {cause} near {location}, owing {amount}", death, 300));
    }

    @Test
    void customTriggersAddTheirOwnPlaceholder() {
        assertTrue(Wording.allowed("u-warden", "kill").contains("mob"));
        assertTrue(Wording.allowed("u-cake", "craft").contains("item"));
        assertFalse(Wording.allowed("u-cake", "craft").contains("mob"));
    }

    @Test
    void stripsFormattingCodesControlCharsAndDashes() {
        Set<String> a = Wording.allowed("first-visit", null);
        String messy = (char) 0xA7 + "cRed text" + (char) 10 + "and a tab" + (char) 9 + "here " + (char) 0x2014 + " then on";
        assertEquals("cRed text and a tab here, then on", Wording.clean(messy, a, 300));
    }

    @Test
    void capsLengthAndLineCount() {
        Set<String> a = Wording.BASE;
        assertEquals(10, Wording.clean("x".repeat(50), a, 10).length());
        List<String> many = java.util.Collections.nCopies(30, "Arrived at {location}.");
        assertEquals(Wording.MAX_LINES, Wording.cleanAll(many, a, 300).size());
        assertEquals(List.of("ok"), Wording.cleanAll(List.of("  ", "ok", ""), a, 300));
    }

    @Test
    void fillLeavesUnknownPlaceholdersVisible() {
        assertEquals("Landfall at Aleforge on {day}", Wording.fill("Landfall at {location} on {day}", Map.of("location", "Aleforge")));
    }
}
