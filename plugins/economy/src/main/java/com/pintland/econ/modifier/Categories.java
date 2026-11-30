package com.pintland.econ.modifier;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Item categories from config.yml ("armor", "weapons", "ore"...), so modifiers and later
 * features can talk about groups of goods. Entries are material names or simple globs with
 * '*' at either end: "*_SWORD", "RAW_*".
 */
public final class Categories {

    private final Map<String, List<String>> patterns;

    public Categories(Map<String, List<String>> patterns) {
        this.patterns = patterns;
    }

    public static final Categories NONE = new Categories(Map.of());

    public static Categories load(ConfigurationSection s, Logger log) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (s != null) {
            for (String name : s.getKeys(false)) {
                List<String> p = new ArrayList<>();
                s.getStringList(name).forEach(x -> p.add(x.toUpperCase(Locale.ROOT).trim()));
                out.put(name.toLowerCase(Locale.ROOT), List.copyOf(p));
            }
        }
        log.info("[Config] Item categories: " + (out.isEmpty() ? "none" : out.keySet()));
        return new Categories(Collections.unmodifiableMap(out));
    }

    public Set<String> names() {
        return patterns.keySet();
    }

    public boolean exists(String category) {
        return patterns.containsKey(category.toLowerCase(Locale.ROOT));
    }

    public boolean contains(String category, String material) {
        List<String> p = patterns.get(category.toLowerCase(Locale.ROOT));
        if (p == null) {
            return false;
        }
        String m = material.toUpperCase(Locale.ROOT);
        for (String pat : p) {
            if (matches(pat, m)) {
                return true;
            }
        }
        return false;
    }

    /** Every category a material belongs to. */
    public Set<String> of(String material) {
        Set<String> out = new LinkedHashSet<>();
        for (String c : patterns.keySet()) {
            if (contains(c, material)) {
                out.add(c);
            }
        }
        return out;
    }

    static boolean matches(String pattern, String material) {
        boolean start = pattern.startsWith("*");
        boolean end = pattern.endsWith("*") && pattern.length() > 1;
        String core = pattern.substring(start ? 1 : 0, pattern.length() - (end ? 1 : 0));
        if (start && end) {
            return material.contains(core);
        }
        if (start) {
            return material.endsWith(core);
        }
        if (end) {
            return material.startsWith(core);
        }
        return material.equals(pattern);
    }
}
