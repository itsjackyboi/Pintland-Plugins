package com.pintland.econ.roster;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.logging.Logger;

/**
 * roster: section of config.yml.
 *
 * @param hideSections       town sections are hidden from the /shop main menu (opened by shopkeepers)
 * @param requireShopkeeper  trades in a town section only work if the player opened it from that
 *                           section's shopkeeper NPC and is still near where they opened it
 * @param shopkeeperRange    how far (blocks) a player may wander from the spot they opened the shop
 * @param reloadCommand      console command that makes ESGUI re-read its files
 * @param disableSections    ESGUI sections PintEcon switches off (enable: false) on every push
 */
public record RosterSettings(boolean enabled, boolean pushOnStartup, boolean hideSections,
                             boolean requireShopkeeper, double shopkeeperRange, String reloadCommand,
                             List<String> disableSections) {

    public static RosterSettings load(ConfigurationSection s, Logger log) {
        if (s == null) {
            s = new org.bukkit.configuration.MemoryConfiguration();
        }
        double range = s.getDouble("shopkeeper-range", 12);
        if (range < 2) {
            log.warning("[Config] roster.shopkeeper-range must be at least 2; using 12.");
            range = 12;
        }
        String reload = s.getString("esgui-reload-command", "sreload");
        if (reload.startsWith("/")) {
            reload = reload.substring(1);
        }
        RosterSettings r = new RosterSettings(
                s.getBoolean("enabled", true),
                s.getBoolean("push-on-startup", true),
                s.getBoolean("hide-town-sections", true),
                s.getBoolean("require-shopkeeper", true),
                range, reload,
                List.copyOf(s.getStringList("disable-sections")));
        log.info("[Config] Rosters " + (r.enabled ? "on" : "off") + ", shopkeeper required: " + r.requireShopkeeper
                + " (range " + (int) range + "), disabling " + r.disableSections.size() + " vanilla section(s)");
        return r;
    }
}
