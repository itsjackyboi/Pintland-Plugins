package com.pintland.econ.pricing;

import java.util.Locale;

/**
 * How hard a shop's prices swing with local supply and demand, written into the ESGUI
 * section as its native dynamic pricing (needs global dynamic-pricing enabled in
 * EconomyShopGUI-Premium's config.yml).
 *
 * @param maxStock     ESGUI virtual stock: SMALLER = prices move faster per item traded
 * @param buyScaling   max % the buy price can move either way (40 = +-40%)
 * @param sellScaling  max % the sell price can move either way; never above buyScaling, so
 *                     at any moment a shop's sell price stays below its buy price
 */
public record Volatility(String name, int maxStock, int buyScaling, int sellScaling) {

    public static final Volatility NONE = new Volatility("none", 0, 0, 0);
    public static final Volatility CALM = new Volatility("calm", 2000, 10, 10);
    public static final Volatility NORMAL = new Volatility("normal", 800, 25, 25);
    public static final Volatility VOLATILE = new Volatility("volatile", 300, 40, 40);
    public static final Volatility WILD = new Volatility("wild", 100, 60, 60);

    public boolean dynamic() {
        return maxStock > 0;
    }

    /** Profile by name; null if unknown. */
    public static Volatility named(String name) {
        if (name == null) {
            return null;
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "none", "off", "fixed" -> NONE;
            case "calm" -> CALM;
            case "normal" -> NORMAL;
            case "volatile" -> VOLATILE;
            case "wild" -> WILD;
            default -> null;
        };
    }

    /** Explicit numbers; sellScaling is capped at buyScaling (see class doc). */
    public static Volatility custom(int maxStock, int buyScaling, int sellScaling) {
        int buy = Math.max(0, Math.min(90, buyScaling));
        return new Volatility("custom", Math.max(10, maxStock), buy, Math.max(0, Math.min(buy, sellScaling)));
    }

    /** Lowest buy price ESGUI can reach, as a factor of base. */
    public double minBuyFactor() {
        return 1 - buyScaling / 100.0;
    }

    /** Highest sell price ESGUI can reach, as a factor of base. */
    public double maxSellFactor() {
        return 1 + sellScaling / 100.0;
    }
}
