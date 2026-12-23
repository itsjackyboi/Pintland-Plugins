package com.pintland.lastorders.kit;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reads classes.yml. A class with a mistake is left out, and the console says why. */
public final class ClassFile {

    /** Everybody has at least this much health, so a weapon that does less can't kill in one hit. */
    static final double FULL = 20;
    private static final Set<Material> WEAPONS = Set.of(Material.BOW, Material.CROSSBOW, Material.TRIDENT, Material.SHIELD);
    private static final int MOST = 9;

    private ClassFile() {}

    public static List<FightClass> load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "classes.yml");
        if (!file.exists()) plugin.saveResource("classes.yml", false);
        List<String> mistakes = new ArrayList<>();
        List<FightClass> classes = read(YamlConfiguration.loadConfiguration(file), mistakes);
        mistakes.forEach(m -> plugin.getLogger().warning("classes.yml: " + m));
        return classes;
    }

    static List<FightClass> read(ConfigurationSection file, List<String> mistakes) {
        List<FightClass> out = new ArrayList<>();
        ConfigurationSection all = file.getConfigurationSection("classes");
        if (all == null) return out;
        for (String id : all.getKeys(false)) {
            if (out.size() == MOST) {
                mistakes.add("only the first " + MOST + " classes are used");
                break;
            }
            try {
                out.add(one(id, all.getConfigurationSection(id)));
            } catch (IllegalArgumentException e) {
                mistakes.add("left out '" + id + "': " + e.getMessage());
            }
        }
        return List.copyOf(out);
    }

    private static FightClass one(String id, ConfigurationSection c) {
        if (c == null) throw new IllegalArgumentException("it's empty");
        List<Weapon> weapons = new ArrayList<>();
        for (Map<?, ?> m : c.getMapList("weapons")) weapons.add(weapon(m));
        if (weapons.stream().allMatch(w -> w.item() == Material.SHIELD)) throw new IllegalArgumentException("it has no weapon");
        List<Material> armour = c.getStringList("armour").stream().map(ClassFile::material).toList();
        double health = c.getDouble("health", FULL), speed = c.getDouble("speed", 1);
        if (health < FULL || health > 60) throw new IllegalArgumentException("health must be 20 to 60");
        if (speed < 0.7 || speed > 1.2) throw new IllegalArgumentException("speed must be 0.7 to 1.2");
        Material icon = c.isString("icon") ? material(c.getString("icon")) : weapons.getFirst().item();
        return new FightClass(id, c.getString("name", id), List.copyOf(c.getStringList("description")), icon, health, speed,
                List.copyOf(weapons), armour);
    }

    private static Weapon weapon(Map<?, ?> m) {
        Material item = material(String.valueOf(m.get("item")));
        String name = item.name();
        boolean melee = name.endsWith("_SWORD") || name.endsWith("_AXE") || name.endsWith("_SPEAR") || item == Material.TRIDENT;
        if (!melee && !WEAPONS.contains(item)) throw new IllegalArgumentException(name.toLowerCase(Locale.ROOT) + " can't be a weapon here");
        double damage = number(m, "damage", 0), shot = number(m, "shot", 0), far = number(m, "far-shot", shot);
        if (damage >= FULL || shot >= FULL || far >= FULL) throw new IllegalArgumentException(name.toLowerCase(Locale.ROOT) + " would kill in one hit");
        if (damage < 0 || shot < 0 || far < 0) throw new IllegalArgumentException("damage can't be less than 0");
        Map<String, Integer> enchantments = new HashMap<>();
        if (m.get("enchantments") instanceof Map<?, ?> e) {
            e.forEach((k, v) -> enchantments.put(String.valueOf(k), ((Number) v).intValue()));
        }
        return new Weapon(item, damage, shot, far, number(m, "falloff-from", 0), number(m, "falloff-to", 0),
                Math.clamp(number(m, "cooldown", 0.6), 0.25, 5), (int) Math.clamp(number(m, "ammo", 0), 0, 64),
                (int) Math.round(Math.clamp(number(m, "back-after", 4), 0.5, 60) * 20), Map.copyOf(enchantments));
    }

    private static double number(Map<?, ?> m, String key, double other) {
        Object o = m.get(key);
        if (o == null) return other;
        if (o instanceof Number n) return n.doubleValue();
        throw new IllegalArgumentException(key + " must be a number");
    }

    private static Material material(String name) {
        Material m = Material.matchMaterial(name);
        if (m == null) throw new IllegalArgumentException("there's no item '" + name + "'");
        return m;
    }
}
