package com.pintland.horror.session;

import java.util.UUID;

/**
 * The nearest killer to one survivor, as of the last ThreatTracker update.
 *
 * @param tier          tier for the scaled distance
 * @param scaledDistance distance divided by the killer's static range multiplier; this is what the
 *                      tier boundaries in config.yml are compared against
 * @param distance      real distance in blocks
 * @param blocked       true when a wall is between them
 * @param killer        the killer, or null for NONE
 */
public record Threat(Tier tier, double scaledDistance, double distance, boolean blocked, UUID killer) {

    public static final Threat NONE = new Threat(Tier.NONE, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, false, null);
}
