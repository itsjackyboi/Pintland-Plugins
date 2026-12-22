package com.pintland.minigameshub.api;

/**
 * The play area a game asks for. It is always a square, and in a town it always fits inside the town's region:
 * if {@code size} doesn't fit, the largest square that does is used, and towns where not even {@code minSize}
 * fits aren't offered.
 *
 * @param size       side length wanted, in blocks
 * @param minSize    smallest side length the game can be played on
 * @param minSpots   how many standing spots must be reachable on foot
 * @param scan       look for reachable spots. False for huge areas: {@link PlayArea#spots()} is then empty
 * @param keepInside keep players inside in the wild too (in a town that always happens)
 */
public record AreaRequest(int size, int minSize, int minSpots, boolean scan, boolean keepInside) {

    public AreaRequest {
        size = Math.max(8, Math.min(3000, size));
        minSize = Math.max(8, Math.min(size, minSize));
        minSpots = Math.max(1, minSpots);
    }

    /** A scanned area with an edge. */
    public static AreaRequest of(int size, int minSize) {
        return new AreaRequest(size, minSize, 40, true, true);
    }

    /** Only a centre and a size: no scan, and no edge in the wild. For games that run their own border there. */
    public static AreaRequest open(int size) {
        return new AreaRequest(size, 8, 1, false, false);
    }

    /** The same request without an edge in the wild, for games with their own border. */
    public AreaRequest ownEdgeInWild() {
        return new AreaRequest(size, minSize, minSpots, scan, false);
    }
}
