package com.pintland.econ.exchange;

import com.pintland.econ.money.Money;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * exchange: section of config.yml (Tier 3b Part 4). Booths themselves live in exchange.yml.
 *
 * @param media          every alternate currency, by id
 * @param rates          town -> medium -> configured base rate (staff overrides live in the database)
 * @param perTradeMax    largest single trade, in Duckets (cents)
 * @param perPlayerDaily Duckets one player may trade at one booth per day (CalendarClock day)
 * @param floatStart     a standard booth's opening Ducket float, transferred from its town
 * @param floatTarget    the hourly sweep tops a booth up to this from its town (no floor: a poor town can't)
 * @param floatMax       cash above this is swept to the town as income
 * @param maxStock       a booth stops BUYING a medium once it holds this many
 * @param refuseCreative players in creative mode can't trade (creative-copy abuse)
 * @param useRadius      blocks from a booth NPC within which /exchange still counts as "at the booth"
 */
public record ExchangeSettings(boolean enabled, Map<String, Medium> media, Map<String, Map<String, Rate>> rates,
                               long perTradeMax, long perPlayerDaily, long floatStart, long floatTarget, long floatMax,
                               long maxStock, boolean refuseCreative, int useRadius, BlackMarket blackMarket) {

    /** mid = Duckets (cents) per unit of the medium; spread = total buy/sell gap as a fraction of mid. */
    public record Rate(long mid, double spread) {
    }

    /**
     * @param spread           a black-market booth's spread (replaces the town's)
     * @param openChance       chance per check that a closed black market opens
     * @param openMinutes      how long it stays open
     * @param checkMinutes     how often closed black markets roll to open
     * @param confiscation     the watch raids a trade (OFF by default)
     * @param confiscateChance per-trade chance when confiscation is on
     */
    public record BlackMarket(double spread, double openChance, int openMinutes, int checkMinutes,
                              boolean confiscation, double confiscateChance) {
    }

    public static final BlackMarket BM_DEFAULTS = new BlackMarket(0.30, 0.25, 60, 60, false, 0.05);

    public static final ExchangeSettings DEFAULTS = new ExchangeSettings(true, Map.of(), Map.of(), 500_00, 2_000_00,
            500_00, 500_00, 2_000_00, 10_000, true, 6, BM_DEFAULTS);

    public Medium medium(String id) {
        return id == null ? null : media.get(id.toLowerCase(Locale.ROOT));
    }

    /** The configured base rate, or null if this town doesn't trade that medium. */
    public Rate rate(String town, String medium) {
        Map<String, Rate> t = rates.get(town);
        return t == null ? null : t.get(medium);
    }

    public static ExchangeSettings load(ConfigurationSection s, Logger log) {
        s = s != null ? s : new MemoryConfiguration();
        Map<String, Medium> media = new LinkedHashMap<>();
        ConfigurationSection ms = s.getConfigurationSection("media");
        if (ms != null) {
            for (String key : ms.getKeys(false)) {
                ConfigurationSection m = ms.getConfigurationSection(key);
                String id = key.toLowerCase(Locale.ROOT);
                if (m == null || !id.matches("[a-z0-9_]{1,32}")) {
                    log.warning("[Config] exchange.media." + key + ": ids are 1-32 chars of a-z, 0-9, _; skipped.");
                    continue;
                }
                String material = m.getString("material", "").toUpperCase(Locale.ROOT);
                if (material.isEmpty()) {
                    log.warning("[Config] exchange.media." + key + " has no material; skipped.");
                    continue;
                }
                Medium.Kind kind;
                try {
                    kind = Medium.Kind.valueOf(m.getString("type", "token").toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    log.warning("[Config] exchange.media." + key + ".type must be token or item; using token.");
                    kind = Medium.Kind.TOKEN;
                }
                media.put(id, new Medium(id, kind, m.getString("name", key), material, List.copyOf(m.getStringList("lore"))));
            }
        }
        Map<String, Map<String, Rate>> rates = new LinkedHashMap<>();
        ConfigurationSection rs = s.getConfigurationSection("rates");
        if (rs != null) {
            for (String town : rs.getKeys(false)) {
                ConfigurationSection t = rs.getConfigurationSection(town);
                if (t == null) {
                    continue;
                }
                Map<String, Rate> byMedium = new LinkedHashMap<>();
                for (String med : t.getKeys(false)) {
                    String id = med.toLowerCase(Locale.ROOT);
                    if (!media.containsKey(id)) {
                        log.warning("[Config] exchange.rates." + town + "." + med + ": no such medium; skipped.");
                        continue;
                    }
                    long mid = Money.fromDouble(t.getDouble(med + ".mid", -1));
                    double spread = t.getDouble(med + ".spread", 0.06);
                    if (mid <= 0 || spread < 0 || spread >= 2) {
                        log.warning("[Config] exchange.rates." + town + "." + med + " needs mid > 0 and 0 <= spread < 2; skipped.");
                        continue;
                    }
                    byMedium.put(id, new Rate(mid, spread));
                }
                rates.put(town.toLowerCase(Locale.ROOT), Collections.unmodifiableMap(byMedium));
            }
        }
        ConfigurationSection f = s.getConfigurationSection("booth-float");
        long start = f != null ? Money.fromDouble(f.getDouble("start", 500)) : 500_00;
        long target = f != null ? Money.fromDouble(f.getDouble("target", 500)) : 500_00;
        long max = f != null ? Money.fromDouble(f.getDouble("max", 2000)) : 2_000_00;
        if (start < 0 || target < 0 || max < target) {
            log.warning("[Config] exchange.booth-float needs 0 <= target <= max; using 500 / 500 / 2000.");
            start = 500_00;
            target = 500_00;
            max = 2_000_00;
        }
        ConfigurationSection b = s.getConfigurationSection("black-market");
        b = b != null ? b : new MemoryConfiguration();
        BlackMarket bm = new BlackMarket(clamp(b.getDouble("spread", 0.30), 0, 1.9),
                clamp(b.getDouble("open-chance", 0.25), 0, 1), Math.max(1, b.getInt("open-minutes", 60)),
                Math.max(5, b.getInt("check-minutes", 60)), b.getBoolean("confiscation.enabled", false),
                clamp(b.getDouble("confiscation.chance", 0.05), 0, 1));
        ExchangeSettings x = new ExchangeSettings(s.getBoolean("enabled", true), Collections.unmodifiableMap(media),
                Collections.unmodifiableMap(rates), Money.fromDouble(Math.max(0.01, s.getDouble("per-trade-max", 500))),
                Money.fromDouble(Math.max(0.01, s.getDouble("per-player-daily", 2000))), start, target, max,
                Math.max(1, s.getLong("max-stock", 10_000)), s.getBoolean("refuse-creative", true),
                Math.max(1, s.getInt("use-radius", 6)), bm);
        List<String> rateList = new ArrayList<>();
        rates.forEach((t, m) -> m.forEach((id, r) -> rateList.add(t + "/" + id + " " + Money.format(r.mid()))));
        log.info("[Config] Exchange " + (x.enabled ? "on" : "off") + ": " + media.size() + " medium/media " + media.keySet()
                + ", " + rateList.size() + " town rate(s), limits " + Money.format(x.perTradeMax) + "/trade "
                + Money.format(x.perPlayerDaily) + "/day, black market spread " + bm.spread()
                + (bm.confiscation() ? ", confiscation ON" : ""));
        return x;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
