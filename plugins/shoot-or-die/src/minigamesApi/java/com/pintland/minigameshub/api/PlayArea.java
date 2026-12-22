package com.pintland.minigameshub.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.util.List;
import java.util.function.Predicate;

/** Where a match is played: a square (with a floor and a ceiling in towns) and the spots people can walk to. */
public interface PlayArea {

    World world();

    /** A safe standing spot near the middle. */
    Location center();

    /** Side length in blocks. */
    double size();

    /** The box nobody can leave. In the wild it reaches from the bottom to the top of the world. */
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
