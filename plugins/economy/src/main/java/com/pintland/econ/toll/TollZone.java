package com.pintland.econ.toll;

/**
 * A toll zone backed by a WorldGuard region.
 *
 * @param managed true if PintEcon created the region (it is deleted with the toll);
 *                false for an existing region attached with /pintecon toll link (left alone)
 */
public record TollZone(String name, String world, String region, String town, long fee,
                       int cooldownMinutes, boolean managed) {

    public long cooldownMillis() {
        return cooldownMinutes * 60_000L;
    }
}
