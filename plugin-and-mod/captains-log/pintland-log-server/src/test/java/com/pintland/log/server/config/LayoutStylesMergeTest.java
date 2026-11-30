package com.pintland.log.server.config;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** A server's older layout.yml gains the new style choices without losing anything the admin changed. */
class LayoutStylesMergeTest {

    private static JsonObject obj(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonObject entry(JsonObject root, String list, String id) {
        for (var e : root.getAsJsonObject("styles").getAsJsonArray(list)) {
            if (id.equals(e.getAsJsonObject().get("id").getAsString())) {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    @Test
    void newChoicesArriveAndUntouchedArtUpgrades() {
        JsonObject mine = obj("""
                {"styles":{
                  "covers":[{"id":"oak","name":"Oak boards","texture":"pintland_log:gui/style/cover_oak"},
                            {"id":"spruce","name":"Spruce","texture":"pintland_log:gui/style/my_own_spruce"}],
                  "frames":[{"id":"tape","name":"Tape"}]},
                 "effects":{"water-stain":{"enabled":false,"overlay":"pintland_log:effect/water"}},
                 "book":{"ribbon-texture":"pintland_log:gui/ribbon"}}""");
        JsonObject defaults = obj("""
                {"styles":{
                  "covers":[{"id":"oak","name":"Oak boards","texture":"minecraft:block/oak_planks"},
                            {"id":"oak_photo","name":"Oak, real wood","texture":"pintland_log:gui/style/cover_oak_b"},
                            {"id":"spruce","name":"Spruce","texture":"minecraft:block/spruce_planks"}],
                  "frames":[{"id":"tape","name":"Tape","kind":"tape","texture":"pintland_log:gui/style/tape"},
                            {"id":"tape_washi","name":"Washi","kind":"tape","texture":"pintland_log:gui/style/tape_c"}],
                  "tab-markers":[{"id":"ribbon","texture":"pintland_log:gui/style/bookmark_a"}]},
                 "effects":{"water-stain":{"enabled":true,"variants":["a","b"]}},
                 "book":{"ribbon-texture":"pintland_log:gui/ribbon_a"}}""");
        LayoutConfig.mergeStyles(mine, defaults);

        assertEquals("minecraft:block/oak_planks", entry(mine, "covers", "oak").get("texture").getAsString(), "untouched art upgrades");
        assertEquals("pintland_log:gui/style/my_own_spruce", entry(mine, "covers", "spruce").get("texture").getAsString(), "the admin's art stays");
        assertNotNull(entry(mine, "covers", "oak_photo"), "new covers are added");
        assertEquals("tape", entry(mine, "frames", "tape").get("kind").getAsString(), "missing fields are filled in");
        assertNotNull(entry(mine, "frames", "tape_washi"));
        assertTrue(mine.getAsJsonObject("styles").get("tab-markers") instanceof JsonArray, "a new list arrives whole");
        JsonObject water = mine.getAsJsonObject("effects").getAsJsonObject("water-stain");
        assertFalse(water.get("enabled").getAsBoolean(), "the admin's switch stays off");
        assertEquals(2, water.getAsJsonArray("variants").size(), "stain variants arrive");
        assertEquals("pintland_log:gui/ribbon_a", mine.getAsJsonObject("book").get("ribbon-texture").getAsString());
    }

    @Test
    void shippedLayoutParsesWithEveryPickedChoice() throws Exception {
        try (var in = LayoutStylesMergeTest.class.getResourceAsStream("/layout.yml")) {
            Object y = new org.yaml.snakeyaml.Yaml().load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            JsonObject j = com.pintland.log.common.Json.GSON.toJsonTree(y).getAsJsonObject();
            assertTrue(j.getAsJsonObject("styles").getAsJsonArray("covers").size() >= 27);
            assertTrue(j.getAsJsonObject("styles").getAsJsonArray("corners").size() >= 17);
            assertEquals(4, j.getAsJsonObject("effects").getAsJsonObject("blood-spots").getAsJsonArray("variants").size());
            assertEquals("minecraft:feather", j.getAsJsonObject("icon-items").get("pintland_log:gui/icon_journal").getAsString());
        }
    }
}
