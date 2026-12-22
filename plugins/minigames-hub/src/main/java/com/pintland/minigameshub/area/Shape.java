package com.pintland.minigameshub.area;

import org.bukkit.util.BoundingBox;

/** The exact blocks of a drawn play area. It never changes, and any thread may ask. */
public interface Shape {

    boolean contains(int x, int y, int z);

    /** {low, high, low, high, ...} of one column, both inclusive. Empty outside. */
    int[] column(int x, int z);

    /** Lowest corner inclusive, highest corner exclusive. */
    BoundingBox bounds();

    /** Can feet be here? On top of the highest block counts too: people walk on roofs drawn as the top. */
    default boolean feet(int x, int y, int z) {
        return contains(x, y, z) || contains(x, y - 1, z);
    }

    /** The same for an exact height. A path or farmland is a little lower than the block above it. */
    default boolean feet(double x, double y, double z) {
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        return feet(bx, by, bz) || contains(bx, (int) Math.floor(y + 0.5), bz);
    }
}
