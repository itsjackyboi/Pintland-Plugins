package com.pintland.econ.roster;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Turns roster shops into ESGUI files: sections/&lt;id&gt;.yml + shops/&lt;id&gt;.yml.
 *
 * Safety rules: files PintEcon writes start with {@link #MARKER}; a file without it
 * is never overwritten. Nothing is ever deleted - retired and vanilla sections are
 * switched off with {@code enable: false}. Files are only rewritten when their
 * content changes, so ESGUI is only reloaded when something actually changed.
 */
public final class EsguiShopWriter {

    public static final String MARKER = "MANAGED BY PintEcon";

    private final File sectionsDir;
    private final File shopsDir;
    private final Logger log;
    /** shop|band combos already told "cron items aren't scaled", so the log says it once. */
    private static final Set<String> cronWarned = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public EsguiShopWriter(File esguiDataFolder, Logger log) {
        this.sectionsDir = new File(esguiDataFolder, "sections");
        this.shopsDir = new File(esguiDataFolder, "shops");
        this.log = log;
    }

    /** Outcome of a push, for the command reply and the console. */
    public record Result(int written, int unchanged, int retired, int disabledVanilla, List<String> refused) {
        public boolean changed() {
            return written + retired + disabledVanilla > 0;
        }
    }

    /**
     * Writes the given shops. When {@code full} is true, managed sections that are no
     * longer in any roster are retired (enable: false).
     */
    public Result push(Collection<RosterShop> shops, boolean full, boolean hidden, Set<String> allManagedIds,
                       List<String> disableVanilla) {
        return push(shops, full, hidden, allManagedIds, disableVanilla, Map.of());
    }

    /**
     * @param factors town -> material -> global drift factor applied to the roster's base buy/sell
     */
    public Result push(Collection<RosterShop> shops, boolean full, boolean hidden, Set<String> allManagedIds,
                       List<String> disableVanilla, Map<String, Map<String, Double>> factors) {
        return push(shops, full, hidden, allManagedIds, disableVanilla, RenderContext.ofDrift(factors));
    }

    /**
     * Everything that changes how a roster renders, beyond the roster itself.
     *
     * @param priceFactor (town, material) -> the multiplier applied to base buy AND sell
     *                    (global drift, and from Part 3 drift x price modifiers)
     * @param bands       town -> prosperity band; scales restock timers (missing = unscaled)
     */
    public record RenderContext(java.util.function.BiFunction<String, String, Double> priceFactor,
                                Map<String, com.pintland.econ.prosperity.ProsperitySettings.Band> bands) {

        public static RenderContext ofDrift(Map<String, Map<String, Double>> drift) {
            return new RenderContext((town, mat) -> drift.getOrDefault(town, Map.of()).getOrDefault(mat, 1.0), Map.of());
        }
    }

    public Result push(Collection<RosterShop> shops, boolean full, boolean hidden, Set<String> allManagedIds,
                       List<String> disableVanilla, RenderContext ctx) {
        sectionsDir.mkdirs();
        shopsDir.mkdirs();
        int written = 0;
        int unchanged = 0;
        List<String> refused = new ArrayList<>();
        int slot = 0;
        for (RosterShop shop : shops) {
            File sectionFile = new File(sectionsDir, shop.section() + ".yml");
            File shopFile = new File(shopsDir, shop.section() + ".yml");
            if (isForeign(sectionFile) || isForeign(shopFile)) {
                refused.add(shop.section());
                log.warning("[Roster] Not overwriting " + shop.section() + ".yml: it exists in ESGUI but wasn't "
                        + "created by PintEcon. Rename the roster shop or move that file.");
                continue;
            }
            boolean a = writeIfChanged(sectionFile, renderSection(shop, slot++, hidden));
            var band = ctx.bands().get(shop.town());
            boolean b = writeIfChanged(shopFile, renderShop(shop, m -> ctx.priceFactor().apply(shop.town(), m), band));
            if (band != null && band.restock() != 1.0) {
                long cronOnly = shop.items().stream().filter(i -> i.restockSchedule() != null
                        && !i.scheduleByBand().containsKey(band.name())).count();
                if (cronOnly > 0 && cronWarned.add(shop.section() + "|" + band.name())) {
                    log.info("[Roster] " + shop.section() + ": " + cronOnly + " item(s) restock on a fixed schedule with "
                            + "no '" + band.name() + "' entry, so prosperity doesn't change them.");
                }
            }
            if (a || b) {
                written++;
                log.info("[Roster] Wrote ESGUI section " + shop.section() + " (" + shop.town() + ", "
                        + shop.items().size() + " items)");
            } else {
                unchanged++;
            }
        }

        int retired = 0;
        if (full) {
            File[] existing = sectionsDir.listFiles((d, n) -> n.endsWith(".yml"));
            for (File f : existing == null ? new File[0] : existing) {
                String id = f.getName().substring(0, f.getName().length() - 4);
                if (!allManagedIds.contains(id) && isManaged(f) && setEnabled(f, false)) {
                    retired++;
                    log.info("[Roster] Retired section " + id + " (no longer in any roster): enable=false, file kept.");
                }
            }
        }

        int vanilla = 0;
        for (String name : disableVanilla) {
            File f = new File(sectionsDir, name + ".yml");
            if (f.exists() && setEnabled(f, false)) {
                vanilla++;
                log.info("[Roster] Disabled vanilla ESGUI section " + name + " (enable=false, file kept).");
            }
        }
        return new Result(written, unchanged, retired, vanilla, refused);
    }

    // ---- rendering (pure; unit-tested) ---------------------------------------------

    static String renderSection(RosterShop shop, int slot, boolean hidden) {
        YamlConfiguration y = new YamlConfiguration();
        header(y, shop);
        y.set("enable", true);
        y.set("slot", slot);
        y.set("title", shop.title());
        y.set("hidden", hidden);
        y.set("sub-section", false);
        y.set("display-item", false);
        y.set("fill-item.material", "AIR");
        y.set("nav-bar.mode", "INHERIT");
        if (shop.volatility() != null && shop.volatility().dynamic()) {
            // ESGUI Premium native dynamic pricing for this section (global dynamic-pricing must be enabled).
            y.set("dynamic-pricing.max-stock", shop.volatility().maxStock());
            y.set("dynamic-pricing.buyPriceScaling", shop.volatility().buyScaling());
            y.set("dynamic-pricing.sellPriceScaling", shop.volatility().sellScaling());
        }
        y.set("item.material", shop.icon());
        y.set("item.name", shop.title());
        y.set("item.displayname", shop.title());
        return y.saveToString();
    }

    static String renderShop(RosterShop shop) {
        return renderShop(shop, Map.of());
    }

    static String renderShop(RosterShop shop, Map<String, Double> factors) {
        return renderShop(shop, m -> factors.getOrDefault(m, 1.0), null);
    }

    /**
     * Applies the price factor (material -> multiplier) to base prices (-1 = disabled stays -1),
     * and scales restock timers by the town's prosperity band (null = unscaled).
     */
    static String renderShop(RosterShop shop, java.util.function.Function<String, Double> factor,
                             com.pintland.econ.prosperity.ProsperitySettings.Band band) {
        double speed = band == null ? 1.0 : band.restock();
        YamlConfiguration y = new YamlConfiguration();
        header(y, shop);
        int perPage = shop.itemsPerPage();
        List<RosterItem> items = shop.items();
        for (int i = 0; i < items.size(); i++) {
            int page = i / perPage + 1;
            String pagePath = "pages.page" + page;
            if (i % perPage == 0) {
                y.set(pagePath + ".gui-rows", shop.rows());
                y.set(pagePath + ".title", shop.title());
            }
            RosterItem it = items.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("material", it.material());
            double f = factor.apply(it.material());
            m.put("buy", it.buy() < 0 ? it.buy() : round2(it.buy() * f));
            m.put("sell", it.sell() < 0 ? it.sell() : round2(it.sell() * f));
            if (it.name() != null) {
                m.put("name", it.name());
            }
            if (!it.lore().isEmpty()) {
                m.put("lore", it.lore());
            }
            putIfSet(m, "stock-limit-global", it.stock());
            putIfSet(m, "auto-restock-global", scaled(it.restock(), speed));
            String cron = band != null && it.scheduleByBand().containsKey(band.name())
                    ? it.scheduleByBand().get(band.name()) : it.restockSchedule();
            putIfSet(m, "auto-restock-global-frequency", cron);
            putIfSet(m, "refill-stock", it.refillOnSell());
            putIfSet(m, "sell-limit-global", it.sellLimit());
            putIfSet(m, "auto-restock-global-sell", scaled(it.sellRestock(), speed));
            // Anti-farm: ESGUI Premium per-player caps.
            putIfSet(m, "sell-limit-player", it.sellLimitPlayer());
            putIfSet(m, "auto-restock-player-sell", scaled(it.sellRestockPlayer(), speed));
            putIfSet(m, "stock-limit-player", it.stockPlayer());
            putIfSet(m, "auto-restock-player", scaled(it.restockPlayer(), speed));
            m.putAll(it.extra());
            String base = pagePath + ".items." + it.key();
            m.forEach((k, v) -> y.set(base + "." + k, v));
        }
        return y.saveToString();
    }

    private static void header(YamlConfiguration y, RosterShop shop) {
        y.options().setHeader(List.of(
                MARKER + " - edits here are overwritten.",
                "Source: plugins/PintEcon/rosters/ (town: " + shop.town() + "). Edit the roster, then /pintecon roster push."));
    }

    private static String scaled(String duration, double speed) {
        return duration == null ? null : com.pintland.econ.prosperity.Prosperity.scale(duration, speed);
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static void putIfSet(Map<String, Object> m, String key, Object value) {
        if (value != null) {
            m.put(key, value);
        }
    }

    // ---- file helpers ---------------------------------------------------------------

    private static boolean isManaged(File f) {
        try {
            return f.exists() && Files.readString(f.toPath(), StandardCharsets.UTF_8).contains(MARKER);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isForeign(File f) {
        return f.exists() && !isManaged(f);
    }

    private boolean writeIfChanged(File f, String content) {
        try {
            if (f.exists() && Files.readString(f.toPath(), StandardCharsets.UTF_8).equals(content)) {
                return false;
            }
            Files.writeString(f.toPath(), content, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            log.severe("[Roster] Could not write " + f + ": " + e.getMessage());
            return false;
        }
    }

    /** Sets enable: on a section file (comments kept). Returns true if the file changed. */
    private boolean setEnabled(File f, boolean enabled) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        if (y.getBoolean("enable", true) == enabled) {
            return false;
        }
        y.set("enable", enabled);
        try {
            y.save(f);
            return true;
        } catch (IOException e) {
            log.severe("[Roster] Could not update " + f + ": " + e.getMessage());
            return false;
        }
    }
}
