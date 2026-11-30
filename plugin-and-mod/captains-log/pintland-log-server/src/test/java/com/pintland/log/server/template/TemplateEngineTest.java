package com.pintland.log.server.template;

import static org.junit.jupiter.api.Assertions.*;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

class TemplateEngineTest {

    @Test
    void neverPicksTheSameVariantTwiceInARow() {
        TemplateEngine t = new TemplateEngine(Map.of("first-visit", List.of("A {location}", "B {location}", "C {location}")),
                Map.of(), new Random(1));
        String last = null;
        for (int i = 0; i < 200; i++) {
            String s = t.render("first-visit", "alice", Map.of("location", "Aleforge"));
            assertNotEquals(last, s);
            last = s;
        }
    }

    @Test
    void fillsKnownVariablesAndLeavesTyposVisible() {
        assertEquals("Made landfall at Aleforge. {locaton}",
                TemplateEngine.fill("Made landfall at {location}. {locaton}", Map.of("location", "Aleforge")));
        assertEquals("Paid $5 \\o/", TemplateEngine.fill("Paid {amount} \\o/", Map.of("amount", "$5")));
    }

    @Test
    void phraseFallsBackToDefault() {
        TemplateEngine t = new TemplateEngine(Map.of(),
                Map.of("death-causes", Map.of("fall", List.of("fell"), "default", List.of("died oddly"))), new Random(2));
        assertEquals("fell", t.phrase("death-causes", "fall", "a", Map.of()));
        assertEquals("died oddly", t.phrase("death-causes", "cactus", "a", Map.of()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shippedTemplatesLoadAndRender() throws Exception {
        try (Reader r = Files.newBufferedReader(Path.of("src/main/resources/templates.yml"), StandardCharsets.UTF_8)) {
            TemplateEngine t = TemplateEngine.fromYaml((Map<String, Object>) new Yaml().load(r), new Random(3));
            for (String type : List.of("first-visit", "death", "notable-item", "duckets-in", "duckets-out", "npc-met")) {
                assertTrue(t.has(type), type + " has no templates");
            }
            String s = t.render("first-visit", "bob", Map.of("location", "Rum Ridge", "player", "Bob"));
            assertTrue(s.contains("Rum Ridge"), s);
            assertFalse(s.contains("{"), "unfilled variable in: " + s);
            assertNotEquals("death-causes", t.phrase("death-causes", "fall", "bob", Map.of()));
        }
    }
}
