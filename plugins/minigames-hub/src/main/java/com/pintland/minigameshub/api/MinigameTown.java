package com.pintland.minigameshub.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/** Somewhere games can be played: a play area drawn with the Region Tool, or a town from the hub's config. */
public interface MinigameTown {

    /** Permanent id, e.g. "harbour". Safe to save your own data under. */
    String id();

    /** Name shown to players, e.g. "Harbour Town". */
    String displayName();

    /** The WorldGuard region id. Empty for a drawn play area: it has nothing to do with regions. */
    String regionId();

    World world();

    /** The box round it. A drawn play area may have any shape in there, so ask {@link #contains}. (Min corner inclusive, max corner exclusive, like BoundingBox.of(block, block)). */
    BoundingBox bounds();

    /** A safe standing spot at the horizontal centre of the region (on the highest solid block). */
    Location center();

    /** Is this exactly inside? Since 2.4.0. */
    default boolean contains(Location l) {
        return l.getWorld() != null && l.getWorld().equals(world()) && bounds().contains(l.toVector());
    }
}
