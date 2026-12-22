package com.pintland.regiontool.client;

import com.pintland.regiontool.common.geom.Shape;
import java.util.List;

/**
 * What the Play area panel holds about the arena being drawn, besides its shape.
 *
 * @param key   which arena this is, for undo: a number of the mod's own, also before the server gave it an id
 * @param games ids of the ticked games, or null for every game
 * @param cuts  what is cut out of the shape (copied from the region it was made of)
 */
public record ArenaForm(int key, String name, String town, boolean full, List<String> games, boolean enabled, List<Shape> cuts) {

    static ArenaForm blank(int key) {
        return new ArenaForm(key, "", "", false, null, true, List.of());
    }

    ArenaForm withName(String v) {
        return new ArenaForm(key, v, town, full, games, enabled, cuts);
    }

    ArenaForm withTown(String v) {
        return new ArenaForm(key, name, v, full, games, enabled, cuts);
    }

    ArenaForm withFull(boolean v) {
        return new ArenaForm(key, name, town, v, games, enabled, cuts);
    }

    ArenaForm withGames(List<String> v) {
        return new ArenaForm(key, name, town, full, v == null ? null : List.copyOf(v), enabled, cuts);
    }

    ArenaForm withEnabled(boolean v) {
        return new ArenaForm(key, name, town, full, games, v, cuts);
    }

    ArenaForm withCuts(List<Shape> v) {
        return new ArenaForm(key, name, town, full, games, enabled, List.copyOf(v));
    }
}
