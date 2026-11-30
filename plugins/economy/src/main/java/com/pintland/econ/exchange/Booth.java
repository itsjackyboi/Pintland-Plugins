package com.pintland.econ.exchange;

import com.pintland.econ.account.AccountKinds;
import com.pintland.econ.treasury.EconomyRecords.Kind;

import java.util.List;

/**
 * An exchange booth (exchange.yml). Players reach it by standing in its WorldGuard region or
 * by clicking its Citizens NPC; either way they trade with /exchange, so Denizen can drive it.
 *
 * @param world         world of the region (null if none)
 * @param region        WorldGuard region id, lowercase (null if none)
 * @param managedRegion PintEcon created the region and deletes it with the booth
 * @param npcId         Citizens NPC id, or -1
 * @param media         media traded here; empty = every medium the town has a rate for
 * @param spread        a per-booth spread override, or -1 for the town's (standard) / black-market default
 */
public record Booth(String name, String town, Type type, String world, String region, boolean managedRegion,
                    int npcId, List<String> media, double spread) {

    public enum Type { STANDARD, BLACK_MARKET }

    public String account() {
        return AccountKinds.id(Kind.FX, name);
    }

    public boolean blackMarket() {
        return type == Type.BLACK_MARKET;
    }

    public boolean trades(String medium) {
        return media.isEmpty() || media.contains(medium);
    }

    public Booth withRegion(String w, String r, boolean managed) {
        return new Booth(name, town, type, w, r, managed, npcId, media, spread);
    }

    public Booth withNpc(int id) {
        return new Booth(name, town, type, world, region, managedRegion, id, media, spread);
    }

    public Booth withMedia(List<String> m) {
        return new Booth(name, town, type, world, region, managedRegion, npcId, List.copyOf(m), spread);
    }

    public Booth withSpread(double s) {
        return new Booth(name, town, type, world, region, managedRegion, npcId, media, s);
    }
}
