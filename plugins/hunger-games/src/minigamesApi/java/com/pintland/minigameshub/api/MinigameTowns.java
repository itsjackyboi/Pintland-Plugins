package com.pintland.minigameshub.api;

import java.util.List;

/**
 * The towns minigames can be played in, for games that let admins set something up per town. The hub registers it as a
 * Bukkit service:
 * <pre>
 *   MinigameTowns towns = getServer().getServicesManager().load(MinigameTowns.class);
 * </pre>
 * Ask it again each time instead of keeping the towns: they change when an admin edits the config or a region.
 */
public interface MinigameTowns {

    /** The towns in the hub's config whose region exists. */
    List<MinigameTown> all();

    /** The town with this id from the hub's config, or null if there is none. */
    MinigameTown get(String id);
}
