package com.pintland.econ.modifier;

import java.util.Locale;

/**
 * A price modifier: trade relations, embargoes, a festival, a tariff. Multiplies BOTH buy and
 * sell prices of the items it covers, so a shop's sell price stays below its buy price.
 *
 * @param id        database id (0 for standing modifiers from config.yml)
 * @param town      town it applies in, or "*" for every town
 * @param scope     what it covers: ALL items in the town, one MATERIAL, a CATEGORY from config,
 *                  or ROUTE (reserved for Tier 4 trade routes / insurance; has no price effect yet)
 * @param target    the material or category name (empty for ALL)
 * @param op        how {@code value} is applied; MUL = multiply (0.8 = 20% cheaper)
 * @param source    who/what made it: a staff name, "config", later an EconomicEvent id
 * @param startsAt  epoch millis it takes effect
 * @param expiresAt epoch millis it ends; 0 = never
 */
public record Modifier(long id, String town, Scope scope, String target, Op op, double value, String source,
                       String reason, long startsAt, long expiresAt) {

    public enum Scope { ALL, MATERIAL, CATEGORY, ROUTE }

    public enum Op { MUL }

    public boolean activeAt(long ts) {
        return ts >= startsAt && (expiresAt == 0 || ts < expiresAt);
    }

    public boolean appliesToTown(String t) {
        return town.equals("*") || town.equalsIgnoreCase(t);
    }

    /** The multiplier this modifier contributes. */
    public double factor() {
        return switch (op) {
            case MUL -> value;
        };
    }

    /** Short human label, e.g. "providence #armor x0.85". */
    public String label() {
        String what = switch (scope) {
            case ALL -> "all goods";
            case MATERIAL -> target;
            case CATEGORY -> "#" + target;
            case ROUTE -> "route " + target;
        };
        return (town.equals("*") ? "every town" : town) + " " + what + String.format(Locale.ROOT, " x%.3f", factor());
    }
}
