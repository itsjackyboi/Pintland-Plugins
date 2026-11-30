package com.pintland.econ.pricing;

import com.pintland.econ.treasury.EconomyRecords.Flow;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The slow, Isles-wide half of dynamic pricing (the fast, local half is ESGUI's own per-shop
 * dynamic pricing). Pure maths, unit-tested.
 *
 * For every town T and material M that T sells:
 *
 *   pressure(T,M) = net buying of M in OTHER towns / max(their total volume, minVolume)   in [-1, 1]
 *   target(T,M)   = 1 + spill x pressure, clamped to 1 +- maxDrift
 *   factor(T,M)  += smoothing x (target - factor)          each update (hourly)
 *
 * T's own trades are left out on purpose: ESGUI already moves T's prices fast and hard for
 * those. So a buying run on iron in Aleforge spikes Aleforge within minutes, and only nudges
 * Providence's and Roto's iron up by a fraction, over hours. With no trading the pressure is 0
 * and every factor relaxes back toward 1 (the roster's base price).
 */
public final class GlobalDrift {

    private GlobalDrift() {
    }

    /**
     * @param flows    trades in the window (qty > 0 = players bought, < 0 = players sold)
     * @param catalog  town -> materials it sells (only these get a factor)
     * @param previous town -> material -> factor from the last update (missing = 1.0)
     * @return town -> material -> new factor
     */
    public static Map<String, Map<String, Double>> update(Collection<Flow> flows, Map<String, Set<String>> catalog,
                                                          Map<String, Map<String, Double>> previous, PricingSettings s) {
        // material -> town -> [net, gross]
        Map<String, Map<String, long[]>> byMaterial = new HashMap<>();
        for (Flow f : flows) {
            long[] v = byMaterial.computeIfAbsent(f.material(), k -> new HashMap<>())
                    .computeIfAbsent(f.town(), k -> new long[2]);
            v[0] += f.qty();
            v[1] += Math.abs(f.qty());
        }
        Map<String, Map<String, Double>> out = new HashMap<>();
        for (Map.Entry<String, Set<String>> town : catalog.entrySet()) {
            Map<String, Double> factors = new HashMap<>();
            for (String material : town.getValue()) {
                long net = 0;
                long gross = 0;
                for (Map.Entry<String, long[]> e : byMaterial.getOrDefault(material, Map.of()).entrySet()) {
                    if (!e.getKey().equals(town.getKey())) {
                        net += e.getValue()[0];
                        gross += e.getValue()[1];
                    }
                }
                double pressure = (double) net / Math.max(gross, s.minVolume());
                double target = clamp(1 + s.spill() * pressure, 1 - s.maxDrift(), 1 + s.maxDrift());
                double prev = previous.getOrDefault(town.getKey(), Map.of()).getOrDefault(material, 1.0);
                double next = prev + s.smoothing() * (target - prev);
                factors.put(material, clamp(round4(next), 1 - s.maxDrift(), 1 + s.maxDrift()));
            }
            out.put(town.getKey(), factors);
        }
        return out;
    }

    /** True if any factor moved by more than {@code threshold} (e.g. 0.005 = half a percent). */
    public static boolean changed(Map<String, Map<String, Double>> before, Map<String, Map<String, Double>> after,
                                  double threshold) {
        for (Map.Entry<String, Map<String, Double>> t : after.entrySet()) {
            for (Map.Entry<String, Double> m : t.getValue().entrySet()) {
                double old = before.getOrDefault(t.getKey(), Map.of()).getOrDefault(m.getKey(), 1.0);
                if (Math.abs(m.getValue() - old) > threshold) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double round4(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }
}
