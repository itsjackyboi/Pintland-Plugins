package com.pintland.hungergames.loot;

/** Which loot table a spawned chest rolls from. */
public enum LootTier {
    /** The starter chests in the very middle, and supply drops: the best gear, never enchanted. */
    CENTER("center"),
    /** The ring around the middle: pretty good gear, and the only tier with enchantments. */
    MIDDLE("middle"),
    /** Out towards the border: weak gear, food and crafting scraps. */
    OUTER("outer");

    private final String configKey;

    LootTier(String configKey) {
        this.configKey = configKey;
    }

    public String configKey() {
        return configKey;
    }
}
