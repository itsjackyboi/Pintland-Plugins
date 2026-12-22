package com.pintland.minigameshub.api;

import org.bukkit.Location;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The play area a game asks for. In the wild it's a square of this size. A play area drawn with the Region Tool is always
 * played whole, whatever {@code size} says; {@code minSize} only counts if it's open to every game, not if this game was
 * ticked by name. In a town from the hub's config it's a square inside the town's region:
 * if {@code size} doesn't fit, the largest square that does is used, and towns where not even {@code minSize}
 * fits aren't offered.
 *
 * @param size       side length wanted, in blocks
 * @param minSize    smallest side length the game can be played on
 * @param minSpots   how many standing spots must be reachable on foot
 * @param scan       look for reachable spots. False for huge areas: {@link PlayArea#spots()} is then empty
 * @param keepInside keep players inside in the wild too (in a town that always happens)
 * @param mustContain spots in a town that have to be inside the square, see {@link #covering}
 */
public record AreaRequest(int size, int minSize, int minSpots, boolean scan, boolean keepInside, List<Location> mustContain) {

    public AreaRequest {
        size = Math.max(8, Math.min(3000, size));
        minSize = Math.max(8, Math.min(size, minSize));
        minSpots = Math.max(1, minSpots);
        mustContain = mustContain.stream().map(Location::clone).toList();
    }

    public AreaRequest(int size, int minSize, int minSpots, boolean scan, boolean keepInside) {
        this(size, minSize, minSpots, scan, keepInside, List.of());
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
        return new AreaRequest(size, minSize, minSpots, scan, false, mustContain);
    }

    /**
     * The same request, for a square that also contains all of these spots. It's made larger than {@code size} if they
     * need it, and a town where no such square fits inside the region isn't offered. Only means something in a town:
     * return it from {@link Minigame#area(MinigameTown, java.util.Map)}.
     */
    public AreaRequest covering(Collection<Location> spots) {
        List<Location> all = new ArrayList<>(mustContain);
        all.addAll(spots);
        return new AreaRequest(size, minSize, minSpots, scan, keepInside, all);
    }
}
