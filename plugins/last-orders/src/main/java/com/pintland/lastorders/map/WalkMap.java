package com.pintland.lastorders.map;

import com.pintland.minigameshub.api.Spot;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Everywhere that can be walked to from one spot, and how far it is. Doors count as walls: only open places are part of
 * a map. Spots are packed like {@link Spot}. No server code.
 */
public final class WalkMap {

    /** Can a player stand with their feet in this block? */
    public interface Ground {
        boolean stand(int x, int y, int z);
    }

    private static final int LIMIT = 150_000;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] CORNERS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[] STEPS = {0, 1, -1};

    private final Map<Long, Integer> index = new HashMap<>();
    private long[] spots = new long[1024];

    private WalkMap() {}

    /** @return an empty map if nobody can stand at the start */
    public static WalkMap from(int x, int y, int z, Ground ground) {
        WalkMap map = new WalkMap();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        for (int dy : STEPS) {
            if (!ground.stand(x, y + dy, z)) continue;
            map.add(Spot.pack(x, y + dy, z));
            queue.add(Spot.pack(x, y + dy, z));
            break;
        }
        while (!queue.isEmpty() && map.size() < LIMIT) {
            long s = queue.poll();
            for (int[] side : SIDES) {
                for (int dy : STEPS) {
                    int nx = Spot.x(s) + side[0], ny = Spot.y(s) + dy, nz = Spot.z(s) + side[1];
                    long n = Spot.pack(nx, ny, nz);
                    if (map.index.containsKey(n) || !ground.stand(nx, ny, nz)) continue;
                    map.add(n);
                    queue.add(n);
                }
            }
        }
        map.spots = Arrays.copyOf(map.spots, map.size());
        return map;
    }

    private void add(long spot) {
        int i = index.size();
        if (i == spots.length) spots = Arrays.copyOf(spots, i * 2);
        spots[i] = spot;
        index.put(spot, i);
    }

    public int size() {
        return index.size();
    }

    public long spot(int i) {
        return spots[i];
    }

    /** The spot in this column at most one step higher or lower, or -1. */
    public int near(int x, int y, int z) {
        for (int dy : STEPS) {
            Integer i = index.get(Spot.pack(x, y + dy, z));
            if (i != null) return i;
        }
        return -1;
    }

    /** The spot closest to a point, or -1 if the map is empty. */
    public int closest(double x, double y, double z) {
        int best = -1;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < size(); i++) {
            double dx = Spot.x(spots[i]) + 0.5 - x, dy = Spot.y(spots[i]) - y, dz = Spot.z(spots[i]) + 0.5 - z;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < least) {
                least = d;
                best = i;
            }
        }
        return best;
    }

    /** Blocks to walk between two spots, diagonals included. Infinite if there's no way. */
    public double distance(int from, int to) {
        if (from < 0 || to < 0) return Double.POSITIVE_INFINITY;
        double[] far = new double[size()];
        Arrays.fill(far, Double.POSITIVE_INFINITY);
        PriorityQueue<double[]> queue = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        far[from] = 0;
        queue.add(new double[]{0, from});
        while (!queue.isEmpty()) {
            double[] next = queue.poll();
            int i = (int) next[1];
            if (next[0] > far[i]) continue;
            if (i == to) return next[0];
            int x = Spot.x(spots[i]), y = Spot.y(spots[i]), z = Spot.z(spots[i]);
            for (int[] side : SIDES) step(queue, far, i, near(x + side[0], y, z + side[1]), 1);
            for (int[] c : CORNERS) {
                if (near(x + c[0], y, z) < 0 || near(x, y, z + c[1]) < 0) continue; // no squeezing past a corner
                step(queue, far, i, near(x + c[0], y, z + c[1]), Math.sqrt(2));
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    private static void step(PriorityQueue<double[]> queue, double[] far, int from, int to, double length) {
        if (to < 0 || far[from] + length >= far[to]) return;
        far[to] = far[from] + length;
        queue.add(new double[]{far[to], to});
    }
}
