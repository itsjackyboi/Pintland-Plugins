package com.pintland.econ.roster;

import com.pintland.econ.pricing.Volatility;

import java.util.List;

/**
 * One ESGUI section owned by a town.
 *
 * @param section    ESGUI section id (lowercase, unique server-wide); file names are section + ".yml"
 * @param npcs       Citizens NPC ids that open this shop when right-clicked
 * @param rows       GUI rows per page (2-6); the bottom row is ESGUI's navigation bar
 * @param till       this shop's cash settings, or null to use config defaults
 * @param volatility how hard ESGUI's dynamic pricing swings this shop's prices
 */
public record RosterShop(String town, String section, String title, String icon, List<Integer> npcs,
                         int rows, List<RosterItem> items, TillSpec till, Volatility volatility) {

    public RosterShop(String town, String section, String title, String icon, List<Integer> npcs,
                      int rows, List<RosterItem> items, TillSpec till) {
        this(town, section, title, icon, npcs, rows, items, till, Volatility.NONE);
    }

    public RosterShop(String town, String section, String title, String icon, List<Integer> npcs,
                      int rows, List<RosterItem> items) {
        this(town, section, title, icon, npcs, rows, items, null, Volatility.NONE);
    }

    public int itemsPerPage() {
        return (rows - 1) * 9;
    }

    /**
     * A shop's till, in cents. start: funded from the town treasury when the till is first
     * created. target: the hourly sweep tops it up to this from the treasury. max: anything
     * above this is swept into the treasury as town income.
     */
    public record TillSpec(long start, long target, long max) {
    }
}
