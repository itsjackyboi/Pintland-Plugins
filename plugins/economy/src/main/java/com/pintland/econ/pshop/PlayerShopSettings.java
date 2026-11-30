package com.pintland.econ.pshop;

import com.pintland.econ.money.Money;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * player-shops: section of config.yml (Tier 3b Part 5). Rent and licence amounts/periods are under
 * tax.types.property / tax.types.licence.
 *
 * @param graceDays        rent/licence may be this many days overdue before the lot is repossessed
 * @param abandonDays      an owner offline this long loses the lot (stock is escrowed)
 * @param transferFee      fraction of the lot price the NEW owner pays the town on a transfer
 * @param tillKeep         auto-collect leaves this much in the till for rent and licence
 * @param minMult / maxMult a listing's price per item must be within these multiples of the town's
 *                         effective ambient (town-shop) price for that item
 * @param guardCustom      also guard named/enchanted/custom items against the plain item's price
 * @param overrides        MATERIAL -> {min, max} Duckets per item, replacing the multipliers
 * @param clerkWage        a hired clerk's wage per interval, paid by the owner to the town
 * @param clerkGraceHours  a clerk unpaid this long past its interval quits
 * @param washTrades       trades between the same buyer and owner per day that flag possible wash trading
 * @param washVolume       ... or Duckets between them per day
 */
public record PlayerShopSettings(boolean enabled, int maxLotsPerPlayer, int graceDays, int abandonDays,
                                 double transferFee, boolean autoCollect, long tillKeep, double minMult, double maxMult,
                                 boolean guardCustom, Map<String, long[]> overrides, long clerkWage,
                                 int clerkIntervalMinutes, int clerkGraceHours, int washTrades, long washVolume) {

    public static final PlayerShopSettings DEFAULTS = new PlayerShopSettings(true, 1, 3, 30, 0.10, true, 100_00, 0.5, 3.0,
            false, Map.of(), 20_00, 1440, 24, 20, 2_000_00);

    public static PlayerShopSettings load(ConfigurationSection s, Logger log) {
        s = s != null ? s : new MemoryConfiguration();
        Map<String, long[]> overrides = new HashMap<>();
        ConfigurationSection o = s.getConfigurationSection("price-overrides");
        if (o != null) {
            for (String mat : o.getKeys(false)) {
                long min = Money.fromDouble(o.getDouble(mat + ".min", 0));
                long max = Money.fromDouble(o.getDouble(mat + ".max", 0));
                if (min < 0 || max <= 0 || min > max) {
                    log.warning("[Config] player-shops.price-overrides." + mat + " needs 0 <= min <= max, max > 0; skipped.");
                    continue;
                }
                overrides.put(mat.toUpperCase(Locale.ROOT), new long[]{min, max});
            }
        }
        double min = Math.max(0, s.getDouble("price-guard.min", 0.5));
        double max = Math.max(min, s.getDouble("price-guard.max", 3.0));
        PlayerShopSettings p = new PlayerShopSettings(s.getBoolean("enabled", true), Math.max(0, s.getInt("max-lots-per-player", 1)),
                Math.max(0, s.getInt("grace-days", 3)), Math.max(1, s.getInt("abandon-days", 30)),
                Math.max(0, Math.min(1, s.getDouble("transfer-fee", 0.10))), s.getBoolean("auto-collect", true),
                Money.fromDouble(Math.max(0, s.getDouble("till-keep", 100))), min, max, s.getBoolean("price-guard.guard-custom-items", false),
                Map.copyOf(overrides), Money.fromDouble(Math.max(0, s.getDouble("clerk.wage", 20))),
                Math.max(5, s.getInt("clerk.interval-minutes", 1440)), Math.max(0, s.getInt("clerk.grace-hours", 24)),
                Math.max(1, s.getInt("wash.trades-per-day", 20)), Money.fromDouble(Math.max(1, s.getDouble("wash.volume-per-day", 2000))));
        log.info("[Config] Player shops " + (p.enabled ? "on" : "off") + ": " + p.maxLotsPerPlayer + " lot(s)/player, grace "
                + p.graceDays + "d, abandon " + p.abandonDays + "d, prices x" + min + "-x" + max + " of town price, clerk "
                + Money.format(p.clerkWage) + "/" + p.clerkIntervalMinutes + "m, transfer fee " + Math.round(p.transferFee * 100) + "%");
        return p;
    }
}
