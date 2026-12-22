package com.pintland.regiontool.api;

import java.util.List;

/**
 * The play areas drawn with the Pintland Region Tool. Get it from Bukkit's services manager:
 * <pre>
 *   ArenaService arenas = getServer().getServicesManager().load(ArenaService.class); // null without the plugin
 * </pre>
 *
 * <p>Safe to call from any thread. {@link ArenasChangedEvent} is fired after every change.
 */
public interface ArenaService {

    /** Goes up when something is added here. Nothing is ever taken away. This is 1. */
    int apiVersion();

    /** Every arena in every world, also the ones switched off, sorted by town (the full town first) and then name. */
    List<Arena> all();

    /** The arena with this id as it is now, or null when there is none (any more). */
    Arena get(String id);
}
