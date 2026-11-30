package com.pintland.minigames;

/**
 * One trigger point: a web game bound to a spot in the world.
 * The id is the stable key. It is used in games.yml, in commands, and later for scores.
 *
 * Phase 2: extra per-game data such as a score sign location becomes a new field here
 * plus one extra key in GameManager's read/write. Old games.yml files without the key keep loading.
 */
public record Game(
        String id,
        String displayName,
        String url,
        String world,
        double x,
        double y,
        double z,
        int radius,
        boolean paid
) {
    public double radiusSquared() {
        return (double) radius * radius;
    }

    public Game withRadius(int newRadius) {
        return new Game(id, displayName, url, world, x, y, z, newRadius, paid);
    }
}
