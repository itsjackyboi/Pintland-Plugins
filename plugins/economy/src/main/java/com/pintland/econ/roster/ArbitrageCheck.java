package com.pintland.econ.roster;

import com.pintland.econ.pricing.Volatility;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;

/**
 * Finds loops across ALL rosters: an item a player can buy in one shop and sell in another
 * for more than they paid, after tax - evaluated at the WORST case the price engines allow
 * (ESGUI dynamic pricing at its scaling limits, global drift at its cap).
 *
 * With a fixed money supply every loop is bounded by the selling shop's till (the trader is
 * paid with the town's real money and the till runs dry), so findings are information about
 * where savvy traders will profit. Without it, an unlimited loop is an infinite money printer.
 */
public final class ArbitrageCheck {

    private ArbitrageCheck() {
    }

    public record Finding(String signature, String buyShop, double buyPrice, String sellShop, double sellPrice,
                          double profitPerItem, boolean bounded, String boundBy) {
        @Override
        public String toString() {
            return String.format(java.util.Locale.ROOT,
                    "%s: buy at %s from %.2f, sell at %s for up to %.2f -> up to +%.2f per item after tax%s",
                    signature, buyShop, buyPrice, sellShop, sellPrice, profitPerItem,
                    bounded ? " (bounded by " + boundBy + ")" : " (UNLIMITED)");
        }
    }

    /** Static prices only (no dynamic pricing, no drift, no tills). */
    public static List<Finding> scan(Collection<RosterShop> shops, ToDoubleFunction<String> rateForTown) {
        return scan(shops, rateForTown, 0, false);
    }

    /**
     * @param maxDrift   global drift cap (0.15 = prices may sit 15% above/below base)
     * @param tillsBound true when the money supply is fixed, so every sale is paid from a finite till
     */
    public static List<Finding> scan(Collection<RosterShop> shops, ToDoubleFunction<String> rateForTown,
                                     double maxDrift, boolean tillsBound) {
        record Offer(RosterShop shop, RosterItem item) {
        }
        Map<String, List<Offer>> bySig = new TreeMap<>();
        for (RosterShop s : shops) {
            for (RosterItem i : s.items()) {
                bySig.computeIfAbsent(signature(i), k -> new ArrayList<>()).add(new Offer(s, i));
            }
        }
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<String, List<Offer>> e : bySig.entrySet()) {
            for (Offer b : e.getValue()) {
                if (b.item().buy() < 0) {
                    continue;
                }
                Volatility vb = b.shop().volatility() == null ? Volatility.NONE : b.shop().volatility();
                double cheapest = b.item().buy() * vb.minBuyFactor() * (1 - maxDrift);
                double cost = cheapest * (1 + rateForTown.applyAsDouble(b.shop().town()));
                for (Offer s : e.getValue()) {
                    if (s.item().sell() < 0 || s == b) {
                        continue; // the same item in the same shop shares one price state: covered by sell <= buy
                    }
                    Volatility vs = s.shop().volatility() == null ? Volatility.NONE : s.shop().volatility();
                    double richest = s.item().sell() * vs.maxSellFactor() * (1 + maxDrift);
                    double gain = richest * (1 - rateForTown.applyAsDouble(s.shop().town()));
                    if (gain - cost > 0.004) {
                        String bound = tillsBound ? "the " + s.shop().section() + " till"
                                : b.item().stock() != null ? "stock at " + b.shop().section()
                                : s.item().sellLimit() != null ? "sell-limit at " + s.shop().section() : null;
                        out.add(new Finding(e.getKey(), b.shop().section(), cheapest, s.shop().section(), richest,
                                gain - cost, bound != null, bound));
                    }
                }
            }
        }
        return out;
    }

    static String signature(RosterItem i) {
        return i.extra().isEmpty() ? i.material() : i.material() + new TreeMap<>(i.extra());
    }
}
