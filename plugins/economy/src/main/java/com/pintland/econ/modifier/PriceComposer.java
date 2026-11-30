package com.pintland.econ.modifier;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * How a shop price is composed (pure, unit-tested):
 *
 *   effective factor = clamp_total( drift x  Π over scopes clamp_scope( Π modifiers of that scope ) )
 *   price            = roster base x effective factor      (buy AND sell, so sell <= buy holds)
 *
 * ESGUI's own local dynamic pricing then moves that price further inside the shop.
 *
 * Drift and modifiers are kept SEPARATE on purpose: GlobalDrift feeds its previous factors back
 * into its next update, so storing modifier-adjusted values in price_factors would compound
 * the modifiers every hour. Only this composer ever multiplies them together.
 */
public final class PriceComposer {

    private PriceComposer() {
    }

    /** One modifier's part in an explanation. */
    public record Applied(Modifier modifier, double factor) {
    }

    /**
     * @param drift     the global drift factor for this town/material
     * @param modifiers product of each scope after its cap (1.0 when none)
     * @param applied   every active modifier that matched, in order
     * @param raw       drift x all scope products before the total cap
     * @param factor    the final effective factor
     */
    public record Explanation(double drift, Map<Modifier.Scope, Double> modifiers, List<Applied> applied, double raw,
                              double factor) {
        public double modifierProduct() {
            return modifiers.values().stream().reduce(1.0, (a, b) -> a * b);
        }
    }

    public static Explanation explain(String town, String material, double drift, Collection<Modifier> active,
                                      Categories categories, ModifierSettings s, long now) {
        Map<Modifier.Scope, Double> byScope = new EnumMap<>(Modifier.Scope.class);
        List<Applied> applied = new ArrayList<>();
        for (Modifier m : active) {
            if (!m.activeAt(now) || !m.appliesToTown(town) || !covers(m, material, categories)) {
                continue;
            }
            if (m.scope() == Modifier.Scope.ROUTE) {
                applied.add(new Applied(m, 1.0)); // reserved for Tier 4: listed, no price effect yet
                continue;
            }
            byScope.merge(m.scope(), m.factor(), (a, b) -> a * b);
            applied.add(new Applied(m, m.factor()));
        }
        byScope.replaceAll((scope, product) -> clamp(product, s.cap(scope)));
        double raw = drift;
        for (double v : byScope.values()) {
            raw *= v;
        }
        return new Explanation(drift, byScope, applied, raw, clamp(raw, s.totalCap()));
    }

    public static double factor(String town, String material, double drift, Collection<Modifier> active,
                                Categories categories, ModifierSettings s, long now) {
        return explain(town, material, drift, active, categories, s, now).factor();
    }

    static boolean covers(Modifier m, String material, Categories categories) {
        return switch (m.scope()) {
            case ALL -> true;
            case MATERIAL -> m.target().equalsIgnoreCase(material);
            case CATEGORY -> categories.contains(m.target(), material);
            case ROUTE -> false;
        };
    }

    private static double clamp(double v, double[] range) {
        return Math.max(range[0], Math.min(range[1], v));
    }
}
