package com.pintland.minigameshub.api;

/**
 * What a game needs from a random spot in the wild.
 *
 * @param minDistance blocks from the centre set in the minigames hub's config, at least (0 = the config's own range)
 * @param newLand     only land nobody has ever visited (chunks that were never generated)
 */
public record WildRequest(double minDistance, boolean newLand) {

    public static final WildRequest NORMAL = new WildRequest(0, false);
}
