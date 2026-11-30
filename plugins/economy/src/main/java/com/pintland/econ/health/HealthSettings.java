package com.pintland.econ.health;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.List;
import java.util.logging.Logger;

/**
 * health:, alerts: and canon: sections of config.yml.
 *
 * @param watch           below this share of a town's healthy balance -> WATCH (0.50 = 50%)
 * @param warning         -> WARNING
 * @param critical        -> CRITICAL
 * @param recoveryMargin  a town must climb this far ABOVE a threshold to be upgraded again,
 *                        so a balance hovering on a line doesn't spam alerts
 * @param discordWebhook  Discord webhook URL for alerts ("" = off)
 * @param inGame          tell online pintecon.admin players
 * @param onTownBankrupt  console commands run when a town goes bankrupt ({town}, {town_name}, {reason})
 * @param onShopBankrupt  console commands run when a shop goes bankrupt ({shop}, {town}, {town_name})
 */
public record HealthSettings(double watch, double warning, double critical, double recoveryMargin,
                             String discordWebhook, boolean inGame,
                             List<String> onTownBankrupt, List<String> onShopBankrupt) {

    public static final HealthSettings DEFAULTS = new HealthSettings(0.50, 0.25, 0.10, 0.05, "", true, List.of(), List.of());

    public static HealthSettings load(ConfigurationSection health, ConfigurationSection alerts,
                                      ConfigurationSection canon, Logger log) {
        health = health != null ? health : new MemoryConfiguration();
        alerts = alerts != null ? alerts : new MemoryConfiguration();
        canon = canon != null ? canon : new MemoryConfiguration();
        double watch = health.getDouble("watch", 0.50);
        double warning = health.getDouble("warning", 0.25);
        double critical = health.getDouble("critical", 0.10);
        if (!(0 <= critical && critical < warning && warning < watch && watch <= 1)) {
            log.warning("[Config] health thresholds must satisfy 0 <= critical < warning < watch <= 1; using 0.50/0.25/0.10.");
            watch = 0.50;
            warning = 0.25;
            critical = 0.10;
        }
        String hook = alerts.getString("discord-webhook", "").trim();
        if (!hook.isEmpty() && !hook.startsWith("https://")) {
            log.warning("[Config] alerts.discord-webhook must be an https:// URL; Discord alerts are off.");
            hook = "";
        }
        HealthSettings s = new HealthSettings(watch, warning, critical,
                Math.max(0, health.getDouble("recovery-margin", 0.05)), hook, alerts.getBoolean("in-game", true),
                List.copyOf(canon.getStringList("on-town-bankrupt")), List.copyOf(canon.getStringList("on-shop-bankrupt")));
        log.info("[Config] Health alerts at " + pct(watch) + "/" + pct(warning) + "/" + pct(critical) + " of healthy, Discord "
                + (hook.isEmpty() ? "off" : "on") + ", canon hooks: " + s.onTownBankrupt.size() + " town / "
                + s.onShopBankrupt.size() + " shop command(s)");
        return s;
    }

    private static String pct(double d) {
        return Math.round(d * 100) + "%";
    }
}
