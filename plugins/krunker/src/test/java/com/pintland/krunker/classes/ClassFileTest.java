package com.pintland.krunker.classes;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClassFileTest {

    private static ClassFile.Result read(String yaml) throws Exception {
        YamlConfiguration file = new YamlConfiguration();
        file.loadFromString(yaml);
        return new ClassFile(id -> !id.equals("wooden_spoon"), id -> !id.equals("sharpnes")).read(file);
    }

    private static ClassFile.Result withItem(String item) throws Exception {
        return read("classes:\n  bad:\n    items: [iron_sword, " + item + "]\n  good:\n    items: [iron_sword]\n");
    }

    @Test
    void shippedClassesMatchTheTable() {
        var result = new ClassFile(id -> true, id -> true)
                .read(YamlConfiguration.loadConfiguration(new File("src/main/resources/classes.yml")));
        assertEquals(java.util.List.of(), result.problems());
        Map<String, KrunkerClass> c = result.classes();
        assertEquals(Set.of("assault", "marksman", "scattershot", "runner", "tank", "harpooner", "lancer", "hammer"), c.keySet());
        assertEquals(new ItemSpec("iron_sword", 1, Map.of("sharpness", 1)), c.get("assault").items().get(0));
        assertEquals(new ItemSpec("bow", 1, Map.of("power", 1)), c.get("assault").items().get(1));
        assertEquals(new ItemSpec("bow", 1, Map.of("power", 3)), c.get("marksman").items().get(0));
        assertEquals(new ItemSpec("crossbow", 1, Map.of("multishot", 1, "quick_charge", 2)), c.get("scattershot").items().get(0));
        assertEquals(new ItemSpec("ender_pearl", 2, Map.of()), c.get("runner").items().get(1));
        assertEquals("diamond_chestplate", c.get("tank").armor().get("chestplate").item());
        assertEquals(new ItemSpec("trident", 1, Map.of("loyalty", 3)), c.get("harpooner").items().get(0));
        assertEquals(new ItemSpec("iron_spear", 1, Map.of("lunge", 1)), c.get("lancer").items().get(0));
        assertEquals(new ItemSpec("mace", 1, Map.of("density", 1)), c.get("hammer").items().get(0));
        assertNull(c.get("hammer").armor().get("helmet"));
        c.values().forEach(k -> assertTrue(k.speed() > 1, k.id() + " is faster than vanilla"));
        assertEquals("runner", c.values().stream().max(java.util.Comparator.comparingDouble(KrunkerClass::speed)).orElseThrow().id());
        assertEquals("tank", c.values().stream().min(java.util.Comparator.comparingDouble(KrunkerClass::speed)).orElseThrow().id());
    }

    @ParameterizedTest
    @ValueSource(strings = {"tnt", "minecraft:TNT", "end_crystal", "creeper_spawn_egg", "firework_rocket", "wind_charge",
            "fire_charge", "flint_and_steel", "lava_bucket", "tnt_minecart", "respawn_anchor", "white_bed", "elytra",
            "stone", "splash_potion", "blaze_spawn_egg", "water_bucket", "Fire Charge",
            "{item: bow, enchantments: {flame: 1}}", "{item: iron_sword, enchantments: {'minecraft:fire_aspect': 1}}",
            "{item: trident, enchantments: {CHANNELING: 1}}", "{item: mace, enchantments: {wind_burst: 1}}",
            "{item: trident, enchantments: {riptide: 3}}", "{item: iron_sword, enchantments: {sharpness: 255}}",
            "{item: iron_sword, enchantments: {sharpnes: 1}}", "{item: iron_sword, enchantments: [flame]}",
            "{item: ender_pearl, amount: 900}", "{amount: 2}"})
    void badItemsRemoveOnlyTheirClass(String item) throws Exception {
        ClassFile.Result result = withItem(item);
        assertEquals(Set.of("good"), result.classes().keySet());
        assertEquals(1, result.problems().size(), result.problems().toString());
        assertTrue(result.problems().getFirst().startsWith("class 'bad': "));
    }

    @Test
    void armorAndNumbersAreChecked() throws Exception {
        assertEquals(1, read("classes:\n  a:\n    items: [bow]\n    armor: {helmet: iron_boots}\n").problems().size());
        assertEquals(1, read("classes:\n  a:\n    items: [bow]\n    armor: {hat: iron_helmet}\n").problems().size());
        assertEquals(1, read("classes:\n  a:\n    items: [bow]\n    armor: {helmet: tnt}\n").problems().size());
        assertEquals(1, read("classes:\n  a:\n    items: [bow]\n    speed: 9\n").problems().size());
        assertEquals(1, read("classes:\n  a:\n    items: [bow]\n    damage: {normal: {melee: lots}}\n").problems().size());
        assertEquals(1, read("classes:\n  a:\n    speed: 1\n").problems().size());
        assertNotNull(read("nothing: true").problems().getFirst());
    }

    @Test
    void falloff() {
        Falloff f = new Falloff(8, 24, 0.4);
        assertEquals(1, f.at(8));
        assertEquals(0.7, f.at(16), 1e-9);
        assertEquals(0.4, f.at(90));
        assertEquals(1, Falloff.NONE.at(100));
    }
}
