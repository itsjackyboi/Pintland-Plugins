package com.pintland.econ.roster;

import com.pintland.econ.pricing.Volatility;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Reads plugins/PintEcon/rosters/*.yml (files starting with "_" are examples and
 * skipped). Bad entries are skipped with a warning naming the file and line item;
 * a bad file never stops the other towns from loading.
 */
public final class RosterLoader {

    static final Pattern SECTION_ID = Pattern.compile("[a-z0-9_]{1,48}");
    private static final Pattern DURATION = Pattern.compile("(\\d+[smhdw]\\s*)+");

    /**
     * ESGUI item keys the "esgui:" passthrough may not set: they would override the
     * validated prices (sell > buy loop), switch currency (dodging tax), or override
     * the roster's own stock fields.
     */
    static final List<String> RESERVED_PASSTHROUGH = List.of("material", "buy", "sell", "buy-prices", "sell-prices",
            "economy", "stock-limit-global", "auto-restock-global", "auto-restock-global-frequency", "refill-stock",
            "sell-limit-global", "auto-restock-global-sell", "auto-restock-global-sell-frequency",
            "sell-limit-player", "auto-restock-player-sell", "auto-restock-player-sell-frequency",
            "stock-limit-player", "auto-restock-player", "auto-restock-player-frequency");
    /** Allowed, but they can move money outside PintEcon's view, so they're flagged. */
    static final List<String> RISKY_PASSTHROUGH = List.of("dynamic-pricing", "sell-commands", "buy-commands",
            "click-commands");

    private final Logger log;
    private final Predicate<String> isTown;
    private final Predicate<String> isMaterial;
    private final Set<String> reservedSections;

    /**
     * @param isMaterial       validates material names (Bukkit's Material lookup on the server)
     * @param reservedSections sections PintEcon must never own (the vanilla ones it disables)
     */
    public RosterLoader(Logger log, Predicate<String> isTown, Predicate<String> isMaterial, Set<String> reservedSections) {
        this.log = log;
        this.isTown = isTown;
        this.isMaterial = isMaterial;
        this.reservedSections = reservedSections;
    }

    /** Loads every roster file; returns shops keyed by section id, in file order. */
    public Map<String, RosterShop> loadAll(File folder) {
        Map<String, RosterShop> shops = new LinkedHashMap<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml") && !n.startsWith("_"));
        if (files == null || files.length == 0) {
            log.info("[Roster] No roster files in " + folder.getName() + "/ (see _example.yml).");
            return shops;
        }
        java.util.Arrays.sort(files);
        for (File f : files) {
            for (RosterShop shop : loadFile(f.getName(), YamlConfiguration.loadConfiguration(f))) {
                if (shops.containsKey(shop.section())) {
                    log.warning("[Roster] " + f.getName() + ": section '" + shop.section()
                            + "' is already used by town " + shops.get(shop.section()).town() + "; skipped.");
                    continue;
                }
                shops.put(shop.section(), shop);
            }
        }
        Map<String, Integer> perTown = new LinkedHashMap<>();
        int items = 0;
        for (RosterShop s : shops.values()) {
            perTown.merge(s.town(), 1, Integer::sum);
            items += s.items().size();
        }
        log.info("[Roster] Loaded " + shops.size() + " shop(s), " + items + " item(s): " + perTown);
        return shops;
    }

    public List<RosterShop> loadFile(String fileName, ConfigurationSection yaml) {
        List<RosterShop> out = new ArrayList<>();
        String town = lower(yaml.getString("town"));
        if (town == null || !isTown.test(town)) {
            log.warning("[Roster] " + fileName + ": 'town: " + yaml.getString("town")
                    + "' is not a town in config.yml; whole file skipped.");
            return out;
        }
        ConfigurationSection shops = yaml.getConfigurationSection("shops");
        if (shops == null) {
            log.warning("[Roster] " + fileName + ": no 'shops:' section.");
            return out;
        }
        Volatility townVolatility = parseVolatility(fileName, yaml, Volatility.NORMAL);
        for (String rawId : shops.getKeys(false)) {
            String section = rawId.toLowerCase(Locale.ROOT);
            String where = fileName + " > " + rawId;
            if (!SECTION_ID.matcher(section).matches()) {
                log.warning("[Roster] " + where + ": shop ids must be a-z, 0-9, _ (max 48); skipped.");
                continue;
            }
            if (reservedSections.contains(section)) {
                log.warning("[Roster] " + where + ": '" + section + "' is a vanilla section PintEcon disables; pick another id.");
                continue;
            }
            ConfigurationSection s = shops.getConfigurationSection(rawId);
            if (s == null) {
                continue;
            }
            String icon = s.getString("icon", "CHEST").toUpperCase(Locale.ROOT);
            if (!isMaterial.test(icon)) {
                log.warning("[Roster] " + where + ": icon '" + icon + "' is not a material; using CHEST.");
                icon = "CHEST";
            }
            int rows = s.getInt("rows", 6);
            if (rows < 2 || rows > 6) {
                log.warning("[Roster] " + where + ": rows must be 2-6; using 6.");
                rows = 6;
            }
            List<Integer> npcs = new ArrayList<>();
            if (s.isList("npc")) {
                npcs.addAll(s.getIntegerList("npc"));
            } else if (s.isInt("npc")) {
                npcs.add(s.getInt("npc"));
            }
            List<RosterItem> items = parseItems(where, s.getMapList("items"));
            if (items.isEmpty()) {
                log.warning("[Roster] " + where + ": no valid items; shop skipped.");
                continue;
            }
            out.add(new RosterShop(town, section, s.getString("title", rawId), icon, List.copyOf(npcs), rows, items,
                    parseTill(where, s.getConfigurationSection("till")), parseVolatility(where, s, townVolatility)));
        }
        return out;
    }

    /**
     * "volatility: volatile" (calm|normal|volatile|wild|none) or
     * "volatility: { max-stock: 150, buy-scaling: 50, sell-scaling: 45 }". Missing = the fallback.
     */
    private Volatility parseVolatility(String where, ConfigurationSection s, Volatility fallback) {
        if (s.isConfigurationSection("volatility")) {
            ConfigurationSection v = s.getConfigurationSection("volatility");
            return Volatility.custom(v.getInt("max-stock", 800), v.getInt("buy-scaling", 25), v.getInt("sell-scaling", 25));
        }
        if (!s.contains("volatility")) {
            return fallback;
        }
        Volatility named = Volatility.named(s.getString("volatility"));
        if (named == null) {
            log.warning("[Roster] " + where + ": volatility '" + s.getString("volatility")
                    + "' should be calm, normal, volatile, wild or none; using " + fallback.name() + ".");
            return fallback;
        }
        return named;
    }

    private List<RosterItem> parseItems(String where, List<Map<?, ?>> raw) {
        List<RosterItem> items = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int n = 0;
        for (Map<?, ?> m : raw) {
            n++;
            String at = where + " item #" + n;
            String material = lower(str(m.get("material")));
            if (material == null || !isMaterial.test(material.toUpperCase(Locale.ROOT))) {
                log.warning("[Roster] " + at + ": unknown material '" + m.get("material") + "'; skipped.");
                continue;
            }
            material = material.toUpperCase(Locale.ROOT);
            Double buy = num(m.get("buy"));
            Double sell = num(m.get("sell"));
            if (buy == null || sell == null) {
                log.warning("[Roster] " + at + " (" + material + "): needs numeric 'buy' and 'sell' (-1 = disabled); skipped.");
                continue;
            }
            if (buy < 0 && sell < 0) {
                log.warning("[Roster] " + at + " (" + material + "): both buy and sell are disabled; skipped.");
                continue;
            }
            if (buy >= 0 && sell > buy) {
                log.warning("[Roster] " + at + " (" + material + "): sell " + sell + " > buy " + buy
                        + " is an infinite-money loop; skipped.");
                continue;
            }

            String key = lower(str(m.get("id")));
            if (key == null) {
                key = material.toLowerCase(Locale.ROOT);
                for (int i = 2; keys.contains(key); i++) {
                    key = material.toLowerCase(Locale.ROOT) + "_" + i;
                }
            } else if (!SECTION_ID.matcher(key).matches()) {
                log.warning("[Roster] " + at + ": id '" + key + "' must be a-z, 0-9, _; skipped.");
                continue;
            } else if (keys.contains(key)) {
                log.warning("[Roster] " + at + ": duplicate id '" + key + "'; skipped.");
                continue;
            }

            Integer stock = intOrNull(m.get("stock"));
            Integer sellLimit = intOrNull(m.get("sell-limit"));
            if ((stock != null && stock < 0) || (sellLimit != null && sellLimit < 0)) {
                log.warning("[Roster] " + at + " (" + material + "): stock/sell-limit can't be negative; skipped.");
                continue;
            }
            String restock = duration(at, "restock", m.get("restock"));
            String sellRestock = duration(at, "sell-restock", m.get("sell-restock"));
            // restock-schedule: "cron"  or  { default: "cron", poor: "cron", booming: "cron", ... }
            Map<String, String> byBand = new LinkedHashMap<>();
            String schedule;
            if (m.get("restock-schedule") instanceof Map<?, ?> sm) {
                sm.forEach((k, v) -> byBand.put(String.valueOf(k).toLowerCase(Locale.ROOT), String.valueOf(v)));
                schedule = byBand.remove("default");
                if (schedule == null && !byBand.isEmpty()) {
                    log.warning("[Roster] " + at + " (" + material + "): restock-schedule has per-band entries but no "
                            + "'default'; bands without an entry won't restock on a schedule.");
                }
            } else {
                schedule = str(m.get("restock-schedule"));
            }
            if (restock != null && (schedule != null || !byBand.isEmpty())) {
                log.warning("[Roster] " + at + " (" + material + "): use restock OR restock-schedule, not both; using restock.");
                schedule = null;
                byBand.clear();
            }
            Integer sellLimitPlayer = intOrNull(m.get("sell-limit-player"));
            Integer stockPlayer = intOrNull(m.get("stock-player"));
            if ((sellLimitPlayer != null && sellLimitPlayer < 0) || (stockPlayer != null && stockPlayer < 0)) {
                log.warning("[Roster] " + at + " (" + material + "): sell-limit-player / stock-player can't be negative; ignored.");
                sellLimitPlayer = null;
                stockPlayer = null;
            }
            String sellRestockPlayer = duration(at, "sell-restock-player", m.get("sell-restock-player"));
            String restockPlayer = duration(at, "restock-player", m.get("restock-player"));
            Boolean refill = m.get("refill-on-sell") instanceof Boolean b ? b : null;

            List<String> lore = new ArrayList<>();
            if (m.get("lore") instanceof List<?> l) {
                l.forEach(o -> lore.add(String.valueOf(o)));
            }
            Map<String, Object> extra = new LinkedHashMap<>();
            if (m.get("esgui") instanceof Map<?, ?> e) {
                e.forEach((k, v) -> extra.put(String.valueOf(k), v));
            } else if (m.get("esgui") instanceof ConfigurationSection cs) {
                extra.putAll(cs.getValues(true));
            }
            for (String reserved : RESERVED_PASSTHROUGH) {
                if (extra.remove(reserved) != null) {
                    log.warning("[Roster] " + at + " (" + material + "): 'esgui: " + reserved + "' is not allowed "
                            + "(it would bypass PintEcon's price, currency, tax or stock checks); removed.");
                }
            }
            for (String risky : RISKY_PASSTHROUGH) {
                if (extra.containsKey(risky)) {
                    log.warning("[Roster] " + at + " (" + material + "): 'esgui: " + risky + "' can change what a "
                            + "trade pays out; check it can't be used to create money.");
                }
            }

            keys.add(key);
            items.add(new RosterItem(key, material, buy, sell, stock, restock, schedule, refill, sellLimit,
                    sellRestock, str(m.get("name")), List.copyOf(lore), extra, Map.copyOf(byBand), sellLimitPlayer,
                    sellRestockPlayer, stockPlayer, restockPlayer));
        }
        return items;
    }

    /** "till: { start: 500, target: 500, max: 2000 }" in Duckets; null = use config defaults. */
    private RosterShop.TillSpec parseTill(String where, ConfigurationSection t) {
        if (t == null) {
            return null;
        }
        long target = com.pintland.econ.money.Money.fromDouble(t.getDouble("target", -1));
        long start = t.contains("start") ? com.pintland.econ.money.Money.fromDouble(t.getDouble("start")) : target;
        long max = com.pintland.econ.money.Money.fromDouble(t.getDouble("max", -1));
        if (target < 0 || max < 0 || start < 0 || target > max || start > max) {
            log.warning("[Roster] " + where + ": till needs 0 <= start, target <= max (Duckets); using config defaults.");
            return null;
        }
        return new RosterShop.TillSpec(start, target, max);
    }

    private String duration(String at, String field, Object value) {
        String s = str(value);
        if (s == null) {
            return null;
        }
        if (!DURATION.matcher(s.trim()).matches()) {
            log.warning("[Roster] " + at + ": " + field + " '" + s + "' should look like 30m, 12h, 1d or 1d 12h; ignored.");
            return null;
        }
        return s.trim();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String lower(String s) {
        return s == null ? null : s.toLowerCase(Locale.ROOT);
    }

    private static Double num(Object o) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return o == null ? null : Double.parseDouble(String.valueOf(o));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer intOrNull(Object o) {
        Double d = num(o);
        return d == null ? null : d.intValue();
    }

    /** Section -> town for every loaded shop (used by tax). */
    public static Map<String, String> sectionTowns(Map<String, RosterShop> shops) {
        Map<String, String> out = new HashMap<>();
        shops.values().forEach(s -> out.put(s.section(), s.town()));
        return out;
    }
}
