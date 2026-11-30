package com.pintland.shootordie.game;

import org.bukkit.Material;

import java.util.Locale;

/** The support item pool spectators can vote for. Ids match config keys under items:. */
public enum SupportItem {
    ENDER_PEARL("ender-pearl", Material.ENDER_PEARL),
    WIND_CHARGE("wind-charge", Material.WIND_CHARGE),
    CHORUS_FRUIT("chorus-fruit", Material.CHORUS_FRUIT),
    SPEED_POTION("speed-potion", Material.POTION),
    INVISIBILITY_POTION("invisibility-potion", Material.POTION),
    SHIELD("shield", Material.SHIELD),
    SNOWBALL("snowball", Material.SNOWBALL),
    SLOWNESS_SPLASH("slowness-splash", Material.SPLASH_POTION),
    COBWEB("cobweb", Material.COBWEB),
    WOOL("wool", Material.PINK_WOOL),
    FISHING_ROD("fishing-rod", Material.FISHING_ROD);

    public final String id;
    public final Material defaultMaterial;

    SupportItem(String id, Material defaultMaterial) {
        this.id = id;
        this.defaultMaterial = defaultMaterial;
    }

    public boolean placeable() {
        return this == COBWEB || this == WOOL;
    }

    public static SupportItem fromId(String id) {
        if (id == null) return null;
        String s = id.toLowerCase(Locale.ROOT).replace('_', '-');
        for (SupportItem item : values()) {
            if (item.id.equals(s)) return item;
        }
        return null;
    }
}
