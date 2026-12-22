package com.pintland.krunker.classes;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/** Reads classes.yml. A class with any problem is left out completely, and every problem is reported. */
public final class ClassFile {

    public record Result(Map<String, KrunkerClass> classes, List<String> problems) {}

    private static final List<String> ARMOR = List.of("helmet", "chestplate", "leggings", "boots");

    private final Predicate<String> itemExists;
    private final Predicate<String> enchantmentExists;
    private List<String> problems;
    private String where;

    public ClassFile(Predicate<String> itemExists, Predicate<String> enchantmentExists) {
        this.itemExists = itemExists;
        this.enchantmentExists = enchantmentExists;
    }

    public Result read(ConfigurationSection root) {
        Map<String, KrunkerClass> classes = new LinkedHashMap<>();
        List<String> all = new ArrayList<>();
        ConfigurationSection section = root.getConfigurationSection("classes");
        if (section == null) return new Result(classes, List.of("classes.yml has no 'classes' section"));
        for (String id : section.getKeys(false)) {
            problems = new ArrayList<>();
            where = "class '" + id + "'";
            ConfigurationSection c = section.getConfigurationSection(id);
            KrunkerClass loaded = null;
            if (c == null) problem("it has no settings");
            else loaded = readClass(id, c);
            if (problems.isEmpty()) classes.put(id, loaded);
            all.addAll(problems);
        }
        return new Result(classes, all);
    }

    private KrunkerClass readClass(String id, ConfigurationSection c) {
        Map<String, ItemSpec> armor = new LinkedHashMap<>();
        ConfigurationSection worn = c.getConfigurationSection("armor");
        if (worn != null) {
            for (String slot : worn.getKeys(false)) {
                if (!ARMOR.contains(slot)) {
                    problem("unknown armor slot '" + slot + "'");
                    continue;
                }
                ItemSpec spec = item(worn.get(slot));
                if (spec == null) continue;
                if (!spec.item().endsWith("_" + slot)) problem("'" + spec.item() + "' can't be worn as " + slot);
                armor.put(slot, spec);
            }
        }
        List<ItemSpec> items = new ArrayList<>();
        for (Object raw : c.getList("items", List.of())) {
            ItemSpec spec = item(raw);
            if (spec != null) items.add(spec);
        }
        if (c.getList("items", List.of()).isEmpty()) problem("it has no items");
        if (items.size() > 8) problem("it has more than 8 items");
        String icon = id(c.getString("icon", items.isEmpty() ? "iron_sword" : items.getFirst().item()));
        if (!itemExists.test(icon)) problem("unknown icon '" + icon + "'");
        ConfigurationSection f = c.getConfigurationSection("ranged-falloff");
        Falloff falloff = Falloff.NONE;
        if (f != null) {
            falloff = new Falloff(f.getDouble("start"), f.getDouble("end"), f.getDouble("minimum", 1));
            if (falloff.end() <= falloff.start()) problem("ranged-falloff: end must be more than start");
        }
        return new KrunkerClass(id, c.getString("name", id), c.getStringList("description"), icon,
                number(c, "health", 20, 2, 100), number(c, "speed", 1.2, 0.5, 2), Map.copyOf(armor),
                List.copyOf(items), scale(c, "normal"), scale(c, "enhanced"), falloff);
    }

    private DamageScale scale(ConfigurationSection c, String style) {
        String path = "damage." + style + ".";
        return new DamageScale(number(c, path + "melee", 1, 0, 10), number(c, path + "ranged", 1, 0, 10),
                number(c, path + "smash", 1, 0, 10));
    }

    private double number(ConfigurationSection c, String path, double fallback, double min, double max) {
        Object raw = c.get(path);
        if (raw == null) return fallback;
        if (!(raw instanceof Number n) || !(n.doubleValue() >= min && n.doubleValue() <= max)) {
            problem(path + " must be a number from " + min + " to " + max);
            return fallback;
        }
        return n.doubleValue();
    }

    /** Either "iron_sword" or {item: iron_sword, amount: 1, enchantments: {sharpness: 1}}. */
    private ItemSpec item(Object raw) {
        Map<?, ?> map = raw instanceof ConfigurationSection s ? s.getValues(false)
                : raw instanceof Map<?, ?> m ? m : Map.of("item", String.valueOf(raw));
        if (map.get("item") == null) {
            problem("an entry has no 'item'");
            return null;
        }
        String item = id(String.valueOf(map.get("item")));
        String refused = ItemPolicy.refuseItem(item);
        if (refused != null) {
            problem("'" + item + "' isn't allowed: " + refused);
            return null;
        }
        if (!itemExists.test(item)) {
            problem("there is no item called '" + item + "'");
            return null;
        }
        int amount = map.get("amount") instanceof Number n ? n.intValue() : 1;
        if (amount < 1 || amount > 64) problem("'" + item + "': amount must be 1 to 64");
        Map<String, Integer> enchantments = new LinkedHashMap<>();
        Object listed = map.get("enchantments");
        Map<?, ?> entries = listed instanceof ConfigurationSection s ? s.getValues(false)
                : listed instanceof Map<?, ?> m ? m : Map.of();
        if (listed != null && entries.isEmpty()) problem("'" + item + "': enchantments must look like {sharpness: 1}");
        entries.forEach((key, value) -> {
            String enchantment = id(String.valueOf(key));
            if (!(value instanceof Number level)) {
                problem("'" + enchantment + "' on '" + item + "' needs a level");
                return;
            }
            String why = ItemPolicy.refuseEnchantment(enchantment, level.intValue());
            if (why != null) problem("'" + enchantment + "' on '" + item + "' isn't allowed: " + why);
            else if (!enchantmentExists.test(enchantment)) problem("there is no enchantment called '" + enchantment + "'");
            else enchantments.put(enchantment, level.intValue());
        });
        return new ItemSpec(item, amount, enchantments);
    }

    private static String id(String raw) {
        String id = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }

    private void problem(String text) {
        problems.add(where + ": " + text);
    }
}
