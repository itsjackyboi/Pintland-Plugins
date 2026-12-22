package com.pintland.krunker.place;

import com.pintland.minigameshub.api.Spot;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Picks fair flag bases and open hill zones. Contains no server code. */
public final class Layout {

    public record Bases(long red, long blue) {}

    private static final int TRIES = 600;
    /** How much longer one team's walk to the middle may be. */
    private static final double UNFAIR = 0.15;
    /** Share of a hill zone that must be floor. */
    private static final double FLOOR = 0.75;

    private final WalkMap map;
    private final long[] candidates;
    private final int middle;
    private final int[] fromMiddle;
    private final Random random;

    /** @param candidates spots that may be used, e.g. only the ones outdoors. Must be part of the map */
    public Layout(WalkMap map, long[] candidates, double midX, double midY, double midZ, Random random) {
        this.map = map;
        this.candidates = candidates;
        this.middle = map.closest(midX, midY, midZ);
        this.fromMiddle = middle < 0 ? new int[0] : map.distances(middle);
        this.random = random;
    }

    private long any() {
        return candidates[random.nextInt(candidates.length)];
    }

    private int walk(long spot) {
        return fromMiddle[map.near(Spot.x(spot), Spot.y(spot), Spot.z(spot))];
    }

    /** Two spots a similar walk from the middle, or null if there are none. The further apart, the better. */
    public Bases bases(double minApart) {
        if (candidates.length < 2) return null;
        Bases best = null;
        double bestScore = 0;
        for (int i = 0; i < TRIES; i++) {
            long a = any(), b = any();
            double apart = WalkMap.apart(a, b);
            if (apart < minApart) continue;
            int wa = walk(a), wb = walk(b);
            if (wa < 0 || wb < 0 || Math.abs(wa - wb) > Math.max(3, UNFAIR * Math.max(wa, wb))) continue;
            if (!roomy(a, 2) || !roomy(b, 2)) continue;
            double score = apart - 2 * Math.abs(wa - wb);
            if (best == null || score > bestScore) {
                best = random.nextBoolean() ? new Bases(a, b) : new Bases(b, a);
                bestScore = score;
            }
        }
        return best;
    }

    /** Up to {@code count} zones, the first near the middle and each well away from the one before. */
    public List<Long> hills(int count, double radius, double spacing) {
        List<Long> hills = new ArrayList<>();
        if (candidates.length == 0) return hills;
        for (int n = 0; n < count; n++) {
            long best = 0;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < TRIES / 2; i++) {
                long s = any();
                if (!open(s, radius)) continue;
                double score = hills.isEmpty() ? -WalkMap.apart(s, map.spot(middle)) : random.nextDouble() * 10;
                for (int k = 0; k < hills.size(); k++) {
                    double apart = WalkMap.apart(s, hills.get(k));
                    // The one before must be far; the older ones only shouldn't be the same spot again.
                    if (apart < (k == hills.size() - 1 ? spacing : radius)) score -= 1000;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = s;
                }
            }
            if (bestScore < -900 || bestScore == Double.NEGATIVE_INFINITY) break;
            hills.add(best);
        }
        return hills;
    }

    /** Floor all around, so a flag isn't stuck in a corner. */
    private boolean roomy(long s, int reach) {
        for (int dx = -reach; dx <= reach; dx += reach) {
            for (int dz = -reach; dz <= reach; dz += reach) {
                if (map.near(Spot.x(s) + dx, Spot.y(s), Spot.z(s) + dz) < 0) return false;
            }
        }
        return true;
    }

    /** Mostly level floor inside, and ways in from more than one side. */
    boolean open(long s, double radius) {
        int x = Spot.x(s), y = Spot.y(s), z = Spot.z(s), r = (int) Math.ceil(radius), all = 0, floor = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                all++;
                if (map.near(x + dx, y, z + dz) >= 0) floor++;
            }
        }
        if (floor < all * FLOOR) return false;
        boolean[] way = new boolean[8];
        for (int i = 0; i < 8; i++) {
            double angle = Math.PI / 4 * i;
            way[i] = true;
            // Far enough out to get past the corners of a room.
            for (int step = 1; step <= 4 && way[i]; step++) {
                way[i] = map.near(x + (int) Math.round(Math.cos(angle) * (radius + step)), y,
                        z + (int) Math.round(Math.sin(angle) * (radius + step))) >= 0;
            }
        }
        for (int i = 0; i < 8; i++) for (int k = 3; k <= 5; k++) if (way[i] && way[(i + k) % 8]) return true;
        return false;
    }
}
