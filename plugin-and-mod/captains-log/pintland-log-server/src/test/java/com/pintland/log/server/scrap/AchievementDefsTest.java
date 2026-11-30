package com.pintland.log.server.scrap;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** The shipped achievements.yml parses, and every unlock points at a real group in the asset catalog. */
class AchievementDefsTest {

    private static AchievementDefs shipped(List<String> problems) throws Exception {
        try (InputStream in = AchievementDefsTest.class.getResourceAsStream("/achievements.yml")) {
            return AchievementDefs.parse(new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8)), problems);
        }
    }

    private static JsonObject catalog() throws Exception {
        try (InputStream in = AchievementDefsTest.class.getResourceAsStream("/bundle/assets/pintland_log/scrap/catalog.json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void shippedFileParsesCleanly() throws Exception {
        List<String> problems = new ArrayList<>();
        AchievementDefs d = shipped(problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertTrue(d.all().size() >= 60, "the user asked for many more achievements");
        for (AchievementDefs.Tier t : AchievementDefs.Tier.values()) {
            assertTrue(d.all().stream().anyMatch(x -> x.tier() == t), "no " + t + " achievements");
        }
    }

    @Test
    void everyUnlockIsARealCatalogGroup() throws Exception {
        AchievementDefs d = shipped(new ArrayList<>());
        Set<String> groups = catalog().getAsJsonObject("groups").keySet();
        for (AchievementDefs.Def def : d.all()) {
            for (String g : def.unlocks()) {
                if (g.startsWith("owner-")) {
                    continue; // the server owner supplies this art later
                }
                assertTrue(groups.contains(g), def.id() + " unlocks unknown group " + g);
            }
        }
    }

    @Test
    void everyCatalogAssetCanBeHad() throws Exception {
        AchievementDefs d = shipped(new ArrayList<>());
        Set<String> reachable = new HashSet<>(List.of("starter"));
        d.all().forEach(x -> reachable.addAll(x.unlocks()));
        JsonObject groups = catalog().getAsJsonObject("groups");
        for (String g : groups.keySet()) {
            if (groups.getAsJsonArray(g).size() > 0) {
                assertTrue(reachable.contains(g), "group " + g + " has art but no achievement unlocks it");
            }
        }
    }

    @Test
    void allAndHalfDependOnTheTotal() {
        List<String> p = new ArrayList<>();
        AchievementDefs d = AchievementDefs.parse(Map.of("achievements", List.of(
                Map.of("id", "a", "tier", "easy", "trigger", Map.of("type", "looks-used", "count", "all")),
                Map.of("id", "b", "tier", "hard", "trigger", Map.of("type", "pressed-distinct", "count", "half")),
                Map.of("id", "c", "tier", "nope", "trigger", Map.of("type", "photos", "count", 50)),
                Map.of("id", "a", "trigger", Map.of("type", "photos")))), p);
        assertEquals(3, d.all().size());
        assertEquals(1, p.size(), "the repeated id is reported");
        assertEquals(9, d.get("a").need(9));
        assertEquals(5, d.get("b").need(9));
        assertEquals(50, d.get("c").need(0));
        assertEquals(AchievementDefs.Tier.MEDIUM, d.get("c").tier());
    }

    @Test
    void unlockedGroupsAlwaysHaveTheStarterSet() {
        AchievementDefs d = AchievementDefs.parse(Map.of("achievements", List.of(
                Map.of("id", "x", "trigger", Map.of("type", "photos"), "unlocks", List.of("frames-polaroid", "twine")))), new ArrayList<>());
        assertEquals(Set.of("starter"), d.unlockedGroups(Set.of()).keySet());
        assertEquals(Set.of("starter", "frames-polaroid", "twine"), d.unlockedGroups(Set.of("x")).keySet());
    }

    @Test
    void streakCountsConsecutiveRealDays() {
        assertEquals(0, AchievementDefs.longestStreak(List.of()));
        assertEquals(3, AchievementDefs.longestStreak(List.of("2026-11-01", "2026-11-02", "2026-11-03", "2026-11-05", "junk")));
        assertEquals(2, AchievementDefs.longestStreak(List.of("2026-12-31", "2027-01-01")));
    }
}
