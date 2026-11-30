package com.pintland.econ.tax;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * Pure tax maths in cents. No Bukkit or ESGUI types, so it is unit-tested directly.
 *
 * A trade can touch several towns (a sell-all across sections), so the trade price
 * is first apportioned to towns by weight, then each town's share is taxed at that
 * town's rate.
 */
public final class TaxCalculator {

    private TaxCalculator() {
    }

    /** Tax in cents owed on {@code priceCents} at {@code rate} (0.05 = 5%). */
    public static long taxFor(long priceCents, double rate) {
        // TODO(human): turn priceCents * rate into whole cents.
        return 0;
    }

    /** What the player pays (buy) or receives (sell) once tax is applied. */
    public static long adjustedPrice(long priceCents, long totalTax, boolean buy) {
        return buy ? priceCents + totalTax : Math.max(0, priceCents - totalTax);
    }

    /**
     * Splits a trade's price across towns by weight and taxes each share.
     *
     * @param priceCents total trade price
     * @param weights    town -> weight (e.g. unit price x amount). A null town key is untaxed.
     * @param rateFor    town -> tax rate
     * @return town -> tax in cents (towns owing 0 are left out)
     */
    public static Map<String, Long> taxByTown(long priceCents, Map<String, Double> weights,
                                              ToDoubleFunction<String> rateFor) {
        return taxByTown(priceCents, weights, rateFor, TaxCalculator::taxFor);
    }

    /** Same, with an explicit per-share tax function (the simulation compares rounding rules with it). */
    public static Map<String, Long> taxByTown(long priceCents, Map<String, Double> weights,
                                              ToDoubleFunction<String> rateFor, TaxEngine.TaxFunction taxFn) {
        Map<String, Long> out = new LinkedHashMap<>();
        double total = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        if (priceCents <= 0 || total <= 0) {
            return out;
        }
        for (Map.Entry<String, Double> e : weights.entrySet()) {
            if (e.getKey() == null) {
                continue;
            }
            long share = Math.round(priceCents * (e.getValue() / total));
            double rate = rateFor.applyAsDouble(e.getKey());
            long tax = rate <= 0 ? 0 : Math.min(share, Math.max(0, taxFn.taxFor(share, rate)));
            if (tax > 0) {
                out.put(e.getKey(), tax);
            }
        }
        return out;
    }
}
