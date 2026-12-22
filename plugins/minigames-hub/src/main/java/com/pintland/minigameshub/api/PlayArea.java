package com.pintland.minigameshub.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.util.List;
import java.util.function.Predicate;

/**
 * Where a match is played, and the spots people can walk to. In the wild it's a square. In a town it can be any shape
 * drawn with the Region Tool, with holes, slopes and several floors: always ask {@link #contains}, never work with
 * {@link #bounds} alone. The hub keeps players inside and shows them the edge.
 */
public interface PlayArea {

    World world();

    /** A safe standing spot near the middle. */
    Location center();

    /** Side of the smallest square around it, in blocks. */
    double size();

    /** The box around it. Its middle may be outside a drawn play area: use {@link #center}. In the wild it reaches from the bottom to the top of the world. */
    BoundingBox bounds();

    boolean contains(Location location);

    /** Every spot found where a player can stand and that can be reached on foot, packed ({@link Spot}). */
    long[] spots();

    /** The spots among {@link #spots()} with room for a chest or an item: open air on a full block. */
    long[] openSpots();

    /**
     * Up to {@code count} random standing spots, at least {@code spacing} blocks apart (less if they don't fit),
     * facing the middle. Each is checked against the world as it is now.
     */
    List<Location> pick(int count, double spacing);

    /** The same, only from spots that pass the test. */
    List<Location> pick(int count, double spacing, Predicate<Location> test);
}
