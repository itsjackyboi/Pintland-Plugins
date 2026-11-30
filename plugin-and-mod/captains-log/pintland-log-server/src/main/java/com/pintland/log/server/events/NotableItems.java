package com.pintland.log.server.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which picked-up items deserve a log entry. Rules come from config.yml
 * ({@code events.notable-item.match}); an item is notable if any rule matches all of its keys:
 * <ul>
 *   <li>{@code material: NETHER_STAR}</li>
 *   <li>{@code name-contains: "Tidecaller"} (case-insensitive, on the item's shown name)</li>
 *   <li>{@code custom-model-data: 1001}</li>
 *   <li>{@code has-lore: true} (any item carrying a /lore tag)</li>
 * </ul>
 * Pure logic, no Bukkit types, so it is unit tested.
 */
public final class NotableItems {

    /** What the listener knows about a picked-up stack. */
    public record ItemFacts(String material, String name, Integer customModelData, boolean hasLore, boolean hasCustomName) {}

    private record Rule(String material, String nameContains, Integer customModelData, Boolean hasLore) {}

    private final List<Rule> rules;

    private NotableItems(List<Rule> rules) {
        this.rules = rules;
    }

    public static NotableItems fromConfig(List<Map<?, ?>> raw) {
        List<Rule> rules = new ArrayList<>();
        for (Map<?, ?> m : raw) {
            Object cmd = m.get("custom-model-data");
            Object lore = m.get("has-lore");
            rules.add(new Rule(
                    m.get("material") == null ? null : String.valueOf(m.get("material")).toUpperCase(Locale.ROOT),
                    m.get("name-contains") == null ? null : String.valueOf(m.get("name-contains")).toLowerCase(Locale.ROOT),
                    cmd instanceof Number n ? n.intValue() : null,
                    lore instanceof Boolean b ? b : null));
        }
        return new NotableItems(rules);
    }

    public boolean isNotable(ItemFacts f) {
        for (Rule r : rules) {
            if (r.material() == null && r.nameContains() == null && r.customModelData() == null && r.hasLore() == null) {
                continue; // an empty rule must not match everything
            }
            if (r.material() != null && !r.material().equals(f.material())) {
                continue;
            }
            if (r.nameContains() != null && (f.name() == null || !f.name().toLowerCase(Locale.ROOT).contains(r.nameContains()))) {
                continue;
            }
            if (r.customModelData() != null && !r.customModelData().equals(f.customModelData())) {
                continue;
            }
            if (r.hasLore() != null && r.hasLore() != f.hasLore()) {
                continue;
            }
            return true;
        }
        return false;
    }

    /** Key used to log each notable item only once per player. */
    public static String onceKey(ItemFacts f) {
        return f.material() + ":" + (f.hasCustomName() && f.name() != null ? f.name().toLowerCase(Locale.ROOT) : "");
    }
}
