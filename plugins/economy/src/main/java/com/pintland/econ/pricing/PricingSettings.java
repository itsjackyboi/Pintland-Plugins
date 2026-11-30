package com.pintland.econ.pricing;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.logging.Logger;

/**
 * pricing.global-drift: Isles-wide price movement.
 *
 * @param spill       how strongly OTHER towns' net demand moves a town's prices (0.25 = a quarter
 *                    of the Isles-wide pressure reaches each other town)
 * @param maxDrift    the most a town's prices can drift either way from its roster base (0.15 = 15%)
 * @param smoothing   share of the gap to the new target closed per update (0.25 = a quarter per hour)
 * @param minVolume   items traded elsewhere before the pressure counts in full (stops one sale swinging prices)
 */
public record PricingSettings(boolean enabled, int updateMinutes, int windowHours, double spill, double maxDrift,
                              double smoothing, int minVolume) {

    public static PricingSettings load(ConfigurationSection s, Logger log) {
        s = s != null ? s : new MemoryConfiguration();
        PricingSettings p = new PricingSettings(
                s.getBoolean("enabled", true),
                Math.max(5, s.getInt("update-minutes", 60)),
                Math.max(1, s.getInt("window-hours", 24)),
                clamp(s.getDouble("spill", 0.25), 0, 1),
                clamp(s.getDouble("max-drift", 0.15), 0, 0.9),
                clamp(s.getDouble("smoothing", 0.25), 0.01, 1),
                Math.max(1, s.getInt("min-volume", 64)));
        log.info("[Config] Global price drift " + (p.enabled ? "on: spill " + p.spill + ", max +-" + Math.round(p.maxDrift * 100)
                + "%, every " + p.updateMinutes + "m over " + p.windowHours + "h" : "off"));
        return p;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
