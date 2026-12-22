package com.pintland.pubcrawl;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Who doesn't want the wobbly view. Kept in the player's own data, so it's remembered. */
final class Comfort {

    private final NamespacedKey key;

    Comfort(Plugin plugin) {
        key = new NamespacedKey(plugin, "comfort");
    }

    boolean on(Player p) {
        return p.getPersistentDataContainer().has(key);
    }

    /** @return whether it's on now */
    boolean toggle(Player p) {
        if (on(p)) p.getPersistentDataContainer().remove(key);
        else p.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        return on(p);
    }
}
