package com.pintland.log.server.events;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotableItemsTest {

    final NotableItems rules = NotableItems.fromConfig(List.of(
            Map.of("has-lore", true),
            Map.of("material", "nether_star"),
            Map.of("name-contains", "Tidecaller"),
            Map.of("material", "DIAMOND_CHESTPLATE", "custom-model-data", 1001),
            Map.of()));

    static NotableItems.ItemFacts item(String mat, String name, Integer cmd, boolean lore, boolean custom) {
        return new NotableItems.ItemFacts(mat, name, cmd, lore, custom);
    }

    @Test
    void loreTaggedRelicsAreNotable() {
        assertTrue(rules.isNotable(item("PAPER", "Sad Sermon", null, true, true)));
    }

    @Test
    void materialAndNameRules() {
        assertTrue(rules.isNotable(item("NETHER_STAR", "Nether Star", null, false, false)));
        assertTrue(rules.isNotable(item("IRON_SWORD", "The Tidecaller's Gauntlet", null, false, true)));
        assertTrue(rules.isNotable(item("STICK", "tidecaller stick", null, false, true)), "name match ignores case");
    }

    @Test
    void allKeysOfARuleMustMatch() {
        assertTrue(rules.isNotable(item("DIAMOND_CHESTPLATE", "Shrine Plate", 1001, false, true)));
        assertFalse(rules.isNotable(item("DIAMOND_CHESTPLATE", "Diamond Chestplate", null, false, false)));
        assertFalse(rules.isNotable(item("GOLDEN_CHESTPLATE", "x", 1001, false, true)));
    }

    @Test
    void ordinaryItemsAndEmptyRulesNeverMatch() {
        assertFalse(rules.isNotable(item("COBBLESTONE", "Cobblestone", null, false, false)));
    }

    @Test
    void onceKeySeparatesNamedItemsFromPlainOnes() {
        assertEquals("NETHER_STAR:", NotableItems.onceKey(item("NETHER_STAR", "Nether Star", null, false, false)));
        assertEquals("IRON_SWORD:the tidecaller's gauntlet",
                NotableItems.onceKey(item("IRON_SWORD", "The Tidecaller's Gauntlet", null, false, true)));
    }
}
