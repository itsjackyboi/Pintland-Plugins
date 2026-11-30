package com.pintland.econ.roster;

import java.util.List;
import java.util.Map;

/**
 * One item line in a town roster. Prices are ESGUI doubles (-1 = can't buy/sell);
 * every stock field is optional (null = not limited).
 *
 * @param key               stable ESGUI item key; Premium stores stock against it, so it
 *                          survives reordering the roster (defaults to the material name)
 * @param stock             stock-limit-global
 * @param restock           auto-restock-global: refill this long after selling out ("12h");
 *                          scaled by the town's prosperity band
 * @param restockSchedule   auto-restock-global-frequency: Quartz cron ("0 0 6 * * ?")
 * @param refillOnSell      refill-stock: players selling the item back add to stock
 * @param sellLimit         sell-limit-global: how many the shop will buy before it's "full"
 * @param sellRestock       auto-restock-global-sell (scaled by prosperity)
 * @param extra             raw ESGUI item keys copied through unchanged (the roster's "esgui:" block)
 * @param scheduleByBand    optional cron per prosperity band ("poor" -> weekly...); missing = restockSchedule
 * @param sellLimitPlayer   sell-limit-player: anti-farm cap per player (ESGUI Premium)
 * @param sellRestockPlayer auto-restock-player-sell: when a player's cap resets (scaled by prosperity)
 * @param stockPlayer       stock-limit-player: per-player purchase cap
 * @param restockPlayer     auto-restock-player (scaled by prosperity)
 */
public record RosterItem(String key, String material, double buy, double sell,
                         Integer stock, String restock, String restockSchedule, Boolean refillOnSell,
                         Integer sellLimit, String sellRestock,
                         String name, List<String> lore, Map<String, Object> extra,
                         Map<String, String> scheduleByBand, Integer sellLimitPlayer, String sellRestockPlayer,
                         Integer stockPlayer, String restockPlayer) {

    public RosterItem(String key, String material, double buy, double sell,
                      Integer stock, String restock, String restockSchedule, Boolean refillOnSell,
                      Integer sellLimit, String sellRestock,
                      String name, List<String> lore, Map<String, Object> extra) {
        this(key, material, buy, sell, stock, restock, restockSchedule, refillOnSell, sellLimit, sellRestock,
                name, lore, extra, Map.of(), null, null, null, null);
    }

    /** Same item at different prices (used to compose live prices). */
    public RosterItem withPrices(double newBuy, double newSell) {
        return new RosterItem(key, material, newBuy, newSell, stock, restock, restockSchedule, refillOnSell, sellLimit,
                sellRestock, name, lore, extra, scheduleByBand, sellLimitPlayer, sellRestockPlayer, stockPlayer,
                restockPlayer);
    }
}
