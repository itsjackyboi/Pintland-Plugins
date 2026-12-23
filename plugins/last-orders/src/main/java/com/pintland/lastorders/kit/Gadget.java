package com.pintland.lastorders.kit;

import org.bukkit.Material;

/** One per player, picked at the start and kept for the whole match. The names and lines are in config.yml. */
public enum Gadget {
    SMOKE(Material.GUNPOWDER, true),
    FLASH(Material.GLOWSTONE_DUST, true),
    SCOUT_ARROW(Material.FEATHER, true),
    TRIPWIRE(Material.TRIPWIRE_HOOK, false),
    SHIELD_BUBBLE(Material.HEART_OF_THE_SEA, false),
    LAUNCH_ORB(Material.SLIME_BALL, true),
    DECOY(Material.RABBIT_FOOT, true),
    BREWERS_KIT(Material.BLAZE_POWDER, false);

    /** Nothing that does something of its own when used, and no arrows: bows would shoot them. */
    public final Material icon;
    public final boolean thrown;

    Gadget(Material icon, boolean thrown) {
        this.icon = icon;
        this.thrown = thrown;
    }

    public boolean passive() {
        return this == BREWERS_KIT;
    }

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }
}
