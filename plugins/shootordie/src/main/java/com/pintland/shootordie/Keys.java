package com.pintland.shootordie;

import org.bukkit.NamespacedKey;
import org.bukkit.plugin.Plugin;

/** PersistentDataContainer keys used to tag our items and entities. */
public final class Keys {
    /** On the trident ItemStack. Value: arena name. */
    public static NamespacedKey WEAPON;
    /** On support ItemStacks. Value: support item id. */
    public static NamespacedKey SUPPORT;
    /** On entities we spawn (dropped items, thrown trident, fireworks). Value: arena name. */
    public static NamespacedKey ENTITY;

    private Keys() {}

    static void init(Plugin plugin) {
        WEAPON = new NamespacedKey(plugin, "weapon");
        SUPPORT = new NamespacedKey(plugin, "support");
        ENTITY = new NamespacedKey(plugin, "entity");
    }
}
