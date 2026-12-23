package com.pintland.lastorders.kit;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClassFileTest {

    private static List<FightClass> read(String text, List<String> mistakes) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return ClassFile.read(y, mistakes);
    }

    @Test
    void theOnesInTheJarAreFine() throws Exception {
        List<String> mistakes = new ArrayList<>();
        try (var in = new InputStreamReader(getClass().getResourceAsStream("/classes.yml"), StandardCharsets.UTF_8)) {
            List<FightClass> all = ClassFile.read(YamlConfiguration.loadConfiguration(in), mistakes);
            assertEquals(List.of(), mistakes);
            assertEquals(6, all.size());
            for (FightClass c : all) for (Weapon w : c.weapons()) assertTrue(w.damage() < 20 && w.shot() < 20, c.id());
        }
    }

    @Test
    void nobodyDiesInOneHit() throws Exception {
        List<String> mistakes = new ArrayList<>();
        assertTrue(read("classes: {a: {weapons: [{item: iron_sword, damage: 20}]}, b: {weapons: [{item: bow, shot: 25}]}, c: {health: 10, weapons: [{item: bow, shot: 5}]},"
                + " d: {weapons: [{item: shield}]}, e: {weapons: [{item: flint_and_steel, damage: 1}]}, f: {weapons: [{item: nonsense}]}}", mistakes).isEmpty());
        assertEquals(6, mistakes.size());
    }

    @Test
    void shotsGetWeaker() throws Exception {
        Weapon w = read("classes: {a: {weapons: [{item: crossbow, shot: 11, far-shot: 3, falloff-from: 6, falloff-to: 18}]}}", new ArrayList<>()).getFirst().weapons().getFirst();
        assertEquals(11, w.shotFrom(6));
        assertEquals(7, w.shotFrom(12));
        assertEquals(3, w.shotFrom(40));
    }
}
