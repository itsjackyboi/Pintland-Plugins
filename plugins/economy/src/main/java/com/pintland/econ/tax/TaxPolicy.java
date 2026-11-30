package com.pintland.econ.tax;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Taxes from config.yml:
 *  - tax.types.transaction: the shop transaction tax;
 *  - tax.types.property: rent on player-shop lots, paid each period in advance (Tier 3b Part 5);
 *  - tax.types.licence: a flat trading licence per player shop per period, by town - Roto's
 *    lore: no sales tax, a licence instead (Tier 3b Part 5).
 * luxury and tariff stay reserved and ignored.
 *
 * @param sectionTowns manual section -> town for ESGUI sections not in a roster
 */
public record TaxPolicy(boolean enabled, double defaultRate, Map<String, Double> townRates,
                        Map<String, String> sectionTowns, boolean notifyPlayer, Property property, Licence licence) {

    /** Lot rent. The amount is each lot's own rent; this sets whether it's charged and how often. */
    public record Property(boolean enabled, int periodDays) {
    }

    /** Flat licence per player shop per period. fee(town) = 0 means no licence there. */
    public record Licence(boolean enabled, int periodDays, long defaultFee, Map<String, Long> townFees) {
        public long fee(String town) {
            return enabled ? townFees.getOrDefault(town, defaultFee) : 0;
        }
    }

    public static final Property NO_PROPERTY = new Property(false, 7);
    public static final Licence NO_LICENCE = new Licence(false, 30, 0, Map.of());
    public static final TaxPolicy DISABLED = new TaxPolicy(false, 0, Map.of(), Map.of(), false, NO_PROPERTY, NO_LICENCE);

    public double rateFor(String town) {
        return townRates.getOrDefault(town, defaultRate);
    }

    public static TaxPolicy load(ConfigurationSection tax, Logger log) {
        if (tax == null) {
            log.info("[Config] No 'tax:' section; shop tax is off.");
            return DISABLED;
        }
        ConfigurationSection t = tax.getConfigurationSection("types.transaction");
        boolean enabled = t != null && t.getBoolean("enabled", true);
        double def = t == null ? 0 : rate(t.getDouble("default-rate", 0.05), "default-rate", log);
        Map<String, Double> perTown = new HashMap<>();
        ConfigurationSection tr = t == null ? null : t.getConfigurationSection("town-rates");
        if (tr != null) {
            for (String town : tr.getKeys(false)) {
                perTown.put(town.toLowerCase(Locale.ROOT), rate(tr.getDouble(town), "town-rates." + town, log));
            }
        }
        Map<String, String> sections = new HashMap<>();
        ConfigurationSection st = tax.getConfigurationSection("section-towns");
        if (st != null) {
            for (String section : st.getKeys(false)) {
                sections.put(section.toLowerCase(Locale.ROOT), st.getString(section, "").toLowerCase(Locale.ROOT));
            }
        }
        ConfigurationSection types = tax.getConfigurationSection("types");
        if (types != null) {
            for (String type : types.getKeys(false)) {
                if (!type.equals("transaction") && !type.equals("property") && !type.equals("licence")) {
                    log.info("[Config] tax.types." + type + " is reserved for a later version; ignored.");
                }
            }
        }
        ConfigurationSection ps = tax.getConfigurationSection("types.property");
        Property property = ps == null ? NO_PROPERTY
                : new Property(ps.getBoolean("enabled", true), Math.max(1, ps.getInt("period-days", 7)));
        ConfigurationSection ls = tax.getConfigurationSection("types.licence");
        Licence licence = NO_LICENCE;
        if (ls != null) {
            Map<String, Long> fees = new HashMap<>();
            ConfigurationSection tf = ls.getConfigurationSection("town-fees");
            if (tf != null) {
                for (String town : tf.getKeys(false)) {
                    fees.put(town.toLowerCase(Locale.ROOT), com.pintland.econ.money.Money.fromDouble(Math.max(0, tf.getDouble(town))));
                }
            }
            licence = new Licence(ls.getBoolean("enabled", true), Math.max(1, ls.getInt("period-days", 30)),
                    com.pintland.econ.money.Money.fromDouble(Math.max(0, ls.getDouble("default-fee", 0))),
                    Collections.unmodifiableMap(fees));
        }
        TaxPolicy p = new TaxPolicy(enabled, def, Collections.unmodifiableMap(perTown),
                Collections.unmodifiableMap(sections), tax.getBoolean("notify-player", true), property, licence);
        log.info("[Config] Property tax (lot rent) " + (property.enabled() ? "on, every " + property.periodDays() + " day(s)" : "off")
                + "; licence " + (licence.enabled() ? "on, every " + licence.periodDays() + " day(s), default "
                + com.pintland.econ.money.Money.format(licence.defaultFee()) + ", towns " + licence.townFees().keySet() : "off"));
        log.info("[Config] Transaction tax " + (enabled ? "on: default " + pct(def) + ", overrides " + pctMap(perTown)
                + (sections.isEmpty() ? "" : ", extra section mappings " + sections) : "off"));
        return p;
    }

    private static double rate(double r, String key, Logger log) {
        if (r < 0 || r > 1) {
            log.warning("[Config] tax " + key + " = " + r + " must be between 0 and 1 (0.05 = 5%); using 0.");
            return 0;
        }
        return r;
    }

    private static String pct(double r) {
        return String.format(Locale.ROOT, "%.2f%%", r * 100);
    }

    private static String pctMap(Map<String, Double> m) {
        StringBuilder sb = new StringBuilder("{");
        m.forEach((k, v) -> sb.append(sb.length() > 1 ? ", " : "").append(k).append('=').append(pct(v)));
        return sb.append('}').toString();
    }
}
