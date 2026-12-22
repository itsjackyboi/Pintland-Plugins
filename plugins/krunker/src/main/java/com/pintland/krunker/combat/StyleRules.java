package com.pintland.krunker.combat;

import org.bukkit.configuration.ConfigurationSection;

/**
 * The numbers of a style (config.yml, styles.normal / styles.enhanced). Times are in ticks, health in half
 * hearts.
 *
 * @param crossbowQuickCharge lowest Quick Charge level on crossbows, 0 = as the class says
 * @param bowDraw             1 = vanilla, 0.5 = full power in half the time
 * @param tridentReturn       ticks until a trident that hit something is back in hand, 0 = Loyalty does it
 */
public record StyleRules(boolean attackCooldown, double bowDraw, int crossbowQuickCharge, boolean unlimitedAmmo,
                         int arrows, int tridentReturn, double healOnKill, int regenDelay, double regenPerSecond,
                         int killSpeedTicks, int doubleJumpCooldown, int respawn) {

    public static StyleRules read(ConfigurationSection c) {
        return new StyleRules(
                c.getBoolean("attack-cooldown"),
                Math.clamp(c.getDouble("bow-draw-time"), 0.1, 1),
                Math.clamp(c.getInt("crossbow-quick-charge"), 0, 5),
                c.getBoolean("unlimited-ammo"),
                Math.clamp(c.getInt("arrows"), 1, 64),
                ticks(c, "trident-return-seconds"),
                c.getDouble("heal-hearts-per-kill") * 2,
                ticks(c, "regen-delay-seconds"),
                c.getDouble("regen-hearts-per-second") * 2,
                ticks(c, "kill-speed-boost-seconds"),
                ticks(c, "double-jump-cooldown-seconds"),
                ticks(c, "respawn-seconds"));
    }

    private static int ticks(ConfigurationSection c, String path) {
        return (int) Math.round(Math.max(0, c.getDouble(path)) * 20);
    }
}
