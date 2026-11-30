package com.pintland.econ.modifier;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * modifiers: section of config.yml.
 *
 * @param caps       per scope, the product of all modifiers of that scope is clamped to [min, max]
 * @param totalCap   then the product of every scope (with drift) is clamped to [min, max]
 * @param threshold  re-push ESGUI only if an effective price factor moved more than this (0.005 = 0.5%)
 * @param standing   trade relations written in config (source "config"), always active
 */
public record ModifierSettings(Map<Modifier.Scope, double[]> caps, double[] totalCap, double threshold,
                               List<Modifier> standing) {

    public static final ModifierSettings DEFAULTS = new ModifierSettings(defaultCaps(), new double[]{0.25, 4.0}, 0.005,
            List.of());

    private static Map<Modifier.Scope, double[]> defaultCaps() {
        Map<Modifier.Scope, double[]> m = new EnumMap<>(Modifier.Scope.class);
        for (Modifier.Scope s : Modifier.Scope.values()) {
            m.put(s, new double[]{0.5, 2.0});
        }
        return m;
    }

    public double[] cap(Modifier.Scope s) {
        return caps.getOrDefault(s, new double[]{0.5, 2.0});
    }

    public static ModifierSettings load(ConfigurationSection s, Categories categories, Logger log) {
        if (s == null) {
            log.info("[Config] Price modifiers: default caps, no standing trade relations.");
            return DEFAULTS;
        }
        Map<Modifier.Scope, double[]> caps = defaultCaps();
        ConfigurationSection c = s.getConfigurationSection("caps");
        double[] total = {0.25, 4.0};
        if (c != null) {
            for (Modifier.Scope scope : Modifier.Scope.values()) {
                List<Double> v = c.getDoubleList(scope.name().toLowerCase(Locale.ROOT));
                if (v.size() == 2 && v.get(0) > 0 && v.get(0) <= 1 && v.get(1) >= 1) {
                    caps.put(scope, new double[]{v.get(0), v.get(1)});
                }
            }
            List<Double> t = c.getDoubleList("total");
            if (t.size() == 2 && t.get(0) > 0 && t.get(0) <= 1 && t.get(1) >= 1) {
                total = new double[]{t.get(0), t.get(1)};
            }
        }
        List<Modifier> standing = new ArrayList<>();
        for (Map<?, ?> m : s.getMapList("standing")) {
            try {
                String town = String.valueOf(m.get("town") == null ? "*" : m.get("town")).toLowerCase(Locale.ROOT);
                Object mat = m.get("material");
                Object cat = m.get("category");
                Modifier.Scope scope = mat != null ? Modifier.Scope.MATERIAL : cat != null ? Modifier.Scope.CATEGORY
                        : Modifier.Scope.ALL;
                String target = mat != null ? String.valueOf(mat).toUpperCase(Locale.ROOT)
                        : cat != null ? String.valueOf(cat).toLowerCase(Locale.ROOT) : "";
                if (scope == Modifier.Scope.CATEGORY && !categories.exists(target)) {
                    log.warning("[Config] modifiers.standing: unknown category '" + target + "'; skipped.");
                    continue;
                }
                double factor = Double.parseDouble(String.valueOf(m.get("factor")));
                if (factor <= 0) {
                    throw new NumberFormatException("factor must be > 0");
                }
                standing.add(new Modifier(0, town, scope, target, Modifier.Op.MUL, factor, "config",
                        String.valueOf(m.get("reason") == null ? "trade relations" : m.get("reason")), 0, 0));
            } catch (RuntimeException e) {
                log.warning("[Config] modifiers.standing entry " + m + " is invalid (" + e.getMessage() + "); skipped.");
            }
        }
        double threshold = Math.max(0.0005, s.getDouble("push-threshold", 0.005));
        log.info("[Config] Price modifiers: " + standing.size() + " standing trade relation(s), total cap x" + total[0]
                + "..x" + total[1] + ", re-push above " + Math.round(threshold * 1000) / 10.0 + "%");
        return new ModifierSettings(caps, total, threshold, List.copyOf(standing));
    }
}
