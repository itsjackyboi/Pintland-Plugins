package com.pintland.econ.config;

/**
 * A town as declared in config.yml. Ids are lowercase a-z, 0-9, _.
 *
 * @param healthyBalance the treasury level health alerts are measured against (cents)
 */
public record TownDef(String id, String displayName, long startingBalance, long healthyBalance) {

    public TownDef(String id, String displayName, long startingBalance) {
        this(id, displayName, startingBalance, Math.max(startingBalance, 1));
    }
}
