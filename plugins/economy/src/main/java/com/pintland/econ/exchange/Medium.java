package com.pintland.econ.exchange;

import java.util.List;

/**
 * A currency other than the Ducket that exchange booths trade (Tier 3b Part 4).
 *
 * TOKEN media are PintEcon-issued items: a material carrying a PersistentDataContainer tag, so
 * players can't craft, rename or otherwise forge one, and they can't be placed, eaten, smelted
 * or crafted with. Only booths issue them (from their item reserve), so staff control the supply.
 *
 * ITEM media are plain vanilla items (rare, non-farmable ones such as HEART_OF_THE_SEA). A booth
 * only accepts the plain item: no custom name, lore or enchantments.
 *
 * @param id       config key, lowercase ("shanty_shell")
 * @param name     display name, '&' colour codes allowed
 * @param material Bukkit material name
 * @param lore     token lore lines (TOKEN only)
 */
public record Medium(String id, Kind kind, String name, String material, List<String> lore) {

    public enum Kind { TOKEN, ITEM }

    /** Players see this, without colour codes. */
    public String plainName() {
        return name.replaceAll("&[0-9a-fk-orA-FK-OR]", "");
    }
}
