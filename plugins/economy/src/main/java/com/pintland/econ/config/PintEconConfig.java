package com.pintland.econ.config;

import com.pintland.econ.guard.SupplySettings;
import com.pintland.econ.health.HealthSettings;
import com.pintland.econ.pricing.PricingSettings;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterSettings;
import com.pintland.econ.tax.TaxPolicy;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Typed, immutable snapshot of config.yml. Rebuilt on every reload; invalid values fall back with a warning. */
public record PintEconConfig(
        String currencySingular,
        String currencyPlural,
        Map<String, TownDef> towns,
        boolean wagesEnabled,
        int wageCheckSeconds,
        boolean notifyAdminsOnTownSkip,
        boolean tollsEnabled,
        int defaultTollCooldownMinutes,
        boolean notifyTollPlayer,
        boolean chargeTollOnTeleport,
        boolean tollFullHeight,
        String sqliteFile,
        boolean debug,
        TaxPolicy tax,
        RosterSettings roster,
        SupplySettings supply,
        HealthSettings health,
        PricingSettings pricing,
        java.time.ZoneId timeZone,
        com.pintland.econ.prosperity.ProsperitySettings prosperity,
        com.pintland.econ.modifier.Categories categories,
        com.pintland.econ.modifier.ModifierSettings modifiers,
        com.pintland.econ.exchange.ExchangeSettings exchange,
        com.pintland.econ.pshop.PlayerShopSettings playerShops) {

    public static final Pattern ID = Pattern.compile("[a-z0-9_]{1,32}");

    public static PintEconConfig load(FileConfiguration cfg, Logger log) {
        String singular = cfg.getString("currency.singular", "Ducket");
        String plural = cfg.getString("currency.plural", "Duckets");

        Map<String, TownDef> towns = new LinkedHashMap<>();
        ConfigurationSection townSec = cfg.getConfigurationSection("towns");
        if (townSec == null || townSec.getKeys(false).isEmpty()) {
            log.warning("[Config] No towns defined under 'towns:'. Treasury, wage and toll features will have nothing to pay into.");
        } else {
            for (String key : townSec.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                if (!ID.matcher(id).matches()) {
                    log.warning("[Config] Skipping town '" + key + "': ids must be 1-32 chars of a-z, 0-9, _.");
                    continue;
                }
                ConfigurationSection t = townSec.getConfigurationSection(key);
                String display = t != null ? t.getString("display-name", key) : key;
                long start = t != null ? Money.fromDouble(t.getDouble("starting-balance", 0)) : 0;
                if (start < 0) {
                    log.warning("[Config] Town '" + id + "' has a negative starting-balance; using 0.");
                    start = 0;
                }
                long healthy = t != null && t.contains("healthy-balance")
                        ? Money.fromDouble(t.getDouble("healthy-balance")) : start;
                towns.put(id, new TownDef(id, display, start, Math.max(healthy, 1)));
            }
        }

        int wageCheck = cfg.getInt("wages.check-interval-seconds", 60);
        if (wageCheck < 5) {
            log.warning("[Config] wages.check-interval-seconds must be at least 5; using 60.");
            wageCheck = 60;
        }

        int tollCooldown = cfg.getInt("tolls.default-cooldown-minutes", 10);
        if (tollCooldown < 0) {
            log.warning("[Config] tolls.default-cooldown-minutes cannot be negative; using 10.");
            tollCooldown = 10;
        }

        com.pintland.econ.modifier.Categories categories =
                com.pintland.econ.modifier.Categories.load(cfg.getConfigurationSection("categories"), log);
        PintEconConfig config = new PintEconConfig(
                singular, plural, Collections.unmodifiableMap(towns),
                cfg.getBoolean("wages.enabled", true), wageCheck,
                cfg.getBoolean("wages.notify-admins-on-town-skip", true),
                cfg.getBoolean("tolls.enabled", true), tollCooldown,
                cfg.getBoolean("tolls.notify-player", true),
                cfg.getBoolean("tolls.charge-on-teleport", true),
                cfg.getBoolean("tolls.full-height", true),
                cfg.getString("storage.sqlite-file", "pintecon.db"),
                cfg.getBoolean("debug", false),
                TaxPolicy.load(cfg.getConfigurationSection("tax"), log),
                RosterSettings.load(cfg.getConfigurationSection("roster"), log),
                SupplySettings.load(cfg.getConfigurationSection("money-supply"), cfg.getConfigurationSection("tills"), log),
                HealthSettings.load(cfg.getConfigurationSection("health"), cfg.getConfigurationSection("alerts"),
                        cfg.getConfigurationSection("canon"), log),
                PricingSettings.load(cfg.getConfigurationSection("pricing.global-drift"), log),
                zone(cfg.getString("time-zone", ""), log),
                com.pintland.econ.prosperity.ProsperitySettings.load(cfg.getConfigurationSection("prosperity"), log),
                categories,
                com.pintland.econ.modifier.ModifierSettings.load(cfg.getConfigurationSection("modifiers"), categories, log),
                com.pintland.econ.exchange.ExchangeSettings.load(cfg.getConfigurationSection("exchange"), log),
                com.pintland.econ.pshop.PlayerShopSettings.load(cfg.getConfigurationSection("player-shops"), log));

        log.info("[Config] Loaded: " + towns.size() + " town(s) " + towns.keySet()
                + ", wages " + (config.wagesEnabled ? "on (every " + wageCheck + "s)" : "off")
                + ", tolls " + (config.tollsEnabled ? "on (default cooldown " + tollCooldown + "m)" : "off")
                + (config.debug ? ", debug on" : ""));
        return config;
    }

    /** Time zone for every time shown to players/staff and for "daily" limits. Blank = the server's zone. */
    private static java.time.ZoneId zone(String id, Logger log) {
        if (id == null || id.isBlank()) {
            return java.time.ZoneId.systemDefault();
        }
        try {
            return java.time.ZoneId.of(id.trim());
        } catch (java.time.DateTimeException e) {
            log.warning("[Config] time-zone '" + id + "' isn't a valid zone (e.g. America/New_York); using the server's.");
            return java.time.ZoneId.systemDefault();
        }
    }

    /** "12.50 Duckets" / "1.00 Ducket" */
    public String money(long cents) {
        return Money.format(cents) + " " + (cents == 100 ? currencySingular : currencyPlural);
    }
}
