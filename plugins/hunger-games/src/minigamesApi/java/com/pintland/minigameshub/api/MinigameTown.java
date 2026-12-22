package com.pintland.minigameshub.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/** A town from the minigames hub's list: a WorldGuard region with a display name. */
public interface MinigameTown {

    /** Key from the minigames hub's config, e.g. "harbour". */
    String id();

    /** Name shown to players, e.g. "Harbour Town". */
    String displayName();

    /** The WorldGuard region id. */
    String regionId();

    World world();

    /** The region's block bounds (min corner inclusive, max corner exclusive, like BoundingBox.of(block, block)). */
    BoundingBox bounds();

    /** A safe standing spot at the horizontal centre of the region (on the highest solid block). */
    Location center();
}
