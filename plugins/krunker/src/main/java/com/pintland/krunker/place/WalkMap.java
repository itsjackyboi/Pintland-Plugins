package com.pintland.krunker.place;

import com.pintland.minigameshub.api.Spot;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongPredicate;

/**
 * The spots of a play area that people can walk between in both directions: the largest connected part, without
 * what lies behind closed doors. Spots are packed like {@link Spot}. Contains no server code.
 */
public final class WalkMap {

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] STEPS = {0, 1, -1};

    private final long[] spots;
    private final Map<Long, Integer> index;

    private WalkMap(long[] spots) {
        this.spots = spots;
        this.index = index(spots);
    }

    /** @param closed spots nobody can pass, such as a closed door */
    public static WalkMap of(long[] all, LongPredicate closed) {
        WalkMap open = new WalkMap(Arrays.stream(all).filter(s -> !closed.test(s)).distinct().toArray());
        int[] part = new int[open.spots.length];
        int parts = 0, best = 0, bestSize = 0;
        for (int i = 0; i < part.length; i++) {
            if (part[i] != 0) continue;
            int id = ++parts, size = 0;
            int[] distance = open.distances(i);
            for (int j = 0; j < distance.length; j++) {
                if (distance[j] < 0) continue;
                part[j] = id;
                size++;
            }
            if (size > bestSize) {
                bestSize = size;
                best = id;
            }
            if (bestSize * 2 >= part.length) break; // nothing larger can be left
        }
        int keep = best;
        return new WalkMap(java.util.stream.IntStream.range(0, part.length).filter(i -> part[i] == keep)
                .mapToLong(i -> open.spots[i]).toArray());
    }

    private static Map<Long, Integer> index(long[] spots) {
        Map<Long, Integer> map = new HashMap<>(spots.length * 2);
        for (int i = 0; i < spots.length; i++) map.put(spots[i], i);
        return map;
    }

    public int size() {
        return spots.length;
    }

    public long spot(int i) {
        return spots[i];
    }

    public long[] spots() {
        return spots.clone();
    }

    /** The spot in this column at most one step higher or lower, or -1. */
    public int near(int x, int y, int z) {
        for (int dy : STEPS) {
            Integer i = index.get(Spot.pack(x, y + dy, z));
            if (i != null) return i;
        }
        return -1;
    }

    /** Steps to walk from one spot to every other. -1 = can't be reached. */
    public int[] distances(int from) {
        int[] distance = new int[spots.length];
        Arrays.fill(distance, -1);
        int[] queue = new int[spots.length];
        int head = 0, tail = 0;
        queue[tail++] = from;
        distance[from] = 0;
        while (head < tail) {
            int i = queue[head++];
            long s = spots[i];
            for (int[] side : SIDES) {
                for (int dy : STEPS) {
                    Integer n = index.get(Spot.pack(Spot.x(s) + side[0], Spot.y(s) + dy, Spot.z(s) + side[1]));
                    if (n == null || distance[n] >= 0) continue;
                    distance[n] = distance[i] + 1;
                    queue[tail++] = n;
                }
            }
        }
        return distance;
    }

    /** The spot closest to a point, or -1 if the map is empty. */
    public int closest(double x, double y, double z) {
        int best = -1;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < spots.length; i++) {
            double dx = Spot.x(spots[i]) + 0.5 - x, dy = Spot.y(spots[i]) - y, dz = Spot.z(spots[i]) + 0.5 - z;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < least) {
                least = d;
                best = i;
            }
        }
        return best;
    }

    /** Straight distance over the ground. */
    public static double apart(long a, long b) {
        return Math.hypot(Spot.x(a) - Spot.x(b), Spot.z(a) - Spot.z(b));
    }
}
