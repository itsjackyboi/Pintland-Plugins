package com.pintland.regiontool.api;

import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/**
 * One play area, exactly as it was when you asked for it. It never changes: after an edit the service hands
 * out a new object, and the one you hold keeps its old shape, so a running match can keep using it.
 *
 * <p>Everything here is safe to call from any thread, except {@link #world()} and
 * {@link #contains(Location)}, which are for the main thread.
 */
public interface Arena {

    /** Permanent and unique on the server: a-z 0-9 _ -, at most 40. Renaming never changes it, and it is never used again. */
    String id();

    /** What players see, e.g. "Harbour Town". Plain text. */
    String name();

    /** The town it is grouped under, or null. */
    String town();

    /** True for the one arena that is the whole of {@link #town()}. */
    boolean fullTown();

    /** The name of its world. */
    String worldName();

    /** Its world, or null while that isn't loaded. */
    default World world() {
        return Bukkit.getWorld(worldName());
    }

    /** Switched on. {@link ArenaService#all()} also lists arenas that are switched off. */
    boolean enabled();

    /** True when every game may use it, also games installed later. */
    boolean allGames();

    /** The ids of the games that may use it. Empty when {@link #allGames()} is true, or when nothing is ticked. */
    Set<String> games();

    /** Whether this game may use it. Whether it is switched on, or big enough, is not looked at. */
    default boolean allows(String gameId) {
        return allGames() || games().contains(gameId);
    }

    /** The box round it: lowest corner inclusive, highest corner exclusive, like BoundingBox.of(block, block). A new copy each time. */
    BoundingBox bounds();

    /** Whether this block is inside, exactly: every part, slopes, and what is cut out. The world isn't looked at. */
    boolean contains(int x, int y, int z);

    /** The same for a location, which also has to be in the arena's world. */
    default boolean contains(Location l) {
        return l != null && l.getWorld() != null && l.getWorld().getName().equals(worldName())
                && contains(l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    /**
     * The lowest and highest block of every stretch in one column, lowest stretch first:
     * {low, high, low, high, ...}, both inclusive. Empty when the column is outside. A new array each time.
     *
     * <p>Much quicker than asking {@link #contains(int, int, int)} for each height of a tall world.
     */
    int[] column(int x, int z);
}
