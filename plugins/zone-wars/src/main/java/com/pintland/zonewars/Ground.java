package com.pintland.zonewars;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * The ground people can walk on, and zones that follow it. Every zone lies inside the one before, and is judged by its
 * largest piece of ground that hangs together without leaving the zone. Each piece is looked for within the one before,
 * so from there you can always walk to the last zone.
 */
final class Ground {

    record Bounds(double minX, double minZ, double maxX, double maxZ) {}

    /** @param stops the zones, first to last
     *  @param start the spots of the first zone's ground, as positions in the arrays given to the constructor
     *  @param worst the smallest part of any of the zones that is ground, 0 to 1 */
    record Route(List<Zone> stops, int[] start, double worst) {}

    private record Part(int[] spots, double share) {}

    private static final int ROUTES = 12, TRIES = 8;

    private final int[] x, y, z;
    /** Four per spot: where a step north, south, east or west leads, or -1. */
    private final int[] next;
    /** Marks which search saw a spot last, so nothing has to be wiped between searches. */
    private final int[] seen, allowed;
    private int search;

    Ground(int[] x, int[] y, int[] z) {
        this.x = x;
        this.y = y;
        this.z = z;
        int n = x.length;
        next = new int[n * 4];
        seen = new int[n];
        allowed = new int[n];
        Map<Long, Integer> at = new HashMap<>(n * 2);
        for (int i = 0; i < n; i++) at.put(key(x[i], y[i], z[i]), i);
        int[] dx = {1, -1, 0, 0}, dz = {0, 0, 1, -1};
        for (int i = 0; i < n; i++) {
            for (int d = 0; d < 4; d++) {
                int to = -1;
                // Only steps that also work the other way round: one up or one down at most.
                for (int dy = -1; dy <= 1 && to < 0; dy++) to = at.getOrDefault(key(x[i] + dx[d], y[i] + dy, z[i] + dz[d]), -1);
                next[i * 4 + d] = to;
            }
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    /** Zones of these sizes, large to small, that are ground for at least {@code share}. The best found if none are. */
    Route route(Bounds in, double[] sizes, double share, RandomGenerator r) {
        Route best = null;
        for (int i = 0; i < ROUTES && (best == null || best.worst < share); i++) {
            Route route = tryRoute(in, sizes, share, r);
            if (best == null || route.worst > best.worst) best = route;
        }
        return best;
    }

    private Route tryRoute(Bounds in, double[] sizes, double share, RandomGenerator r) {
        Zone[] stops = new Zone[sizes.length];
        int[] start = null, ground = null;
        double worst = 1;
        for (int s = 0; s < sizes.length; s++) {
            double half = sizes[s] / 2;
            Bounds b = s == 0 ? in : new Bounds(stops[s - 1].x() - sizes[s - 1] / 2, stops[s - 1].z() - sizes[s - 1] / 2,
                    stops[s - 1].x() + sizes[s - 1] / 2, stops[s - 1].z() + sizes[s - 1] / 2);
            Part best = null;
            for (int t = 0; t < TRIES && (best == null || best.share < share); t++) {
                Zone zone = new Zone(between(b.minX + half, b.maxX - half, r), between(b.minZ + half, b.maxZ - half, r), sizes[s]);
                Part part = largest(zone, ground);
                if (best == null || part.share > best.share) {
                    best = part;
                    stops[s] = zone;
                }
            }
            ground = best.spots;
            if (s == 0) start = ground;
            worst = Math.min(worst, best.share);
        }
        return new Route(List.of(stops), start, worst);
    }

    private static double between(double a, double b, RandomGenerator r) {
        return b <= a ? (a + b) / 2 : a + r.nextDouble() * (b - a);
    }

    /** The largest connected piece inside a zone, looking only at {@code within} (null = everything). */
    private Part largest(Zone zone, int[] within) {
        int mark = ++search, n = within == null ? x.length : within.length;
        for (int i = 0; i < n; i++) {
            int spot = within == null ? i : within[i];
            if (zone.contains(x[spot] + 0.5, z[spot] + 0.5)) allowed[spot] = mark;
        }
        int[] best = {}, queue = new int[n];
        for (int i = 0; i < n; i++) {
            int from = within == null ? i : within[i];
            if (allowed[from] != mark || seen[from] == mark) continue;
            int head = 0, tail = 0;
            queue[tail++] = from;
            seen[from] = mark;
            while (head < tail) {
                int spot = queue[head++];
                for (int d = 0; d < 4; d++) {
                    int to = next[spot * 4 + d];
                    if (to < 0 || allowed[to] != mark || seen[to] == mark) continue;
                    seen[to] = mark;
                    queue[tail++] = to;
                }
            }
            if (tail > best.length) best = Arrays.copyOf(queue, tail);
        }
        // Two floors above each other are one piece of the square.
        long columns = Arrays.stream(best).mapToLong(s -> key(x[s], 0, z[s])).distinct().count();
        return new Part(best, Math.min(1, columns / (zone.size() * zone.size())));
    }

    /** Up to {@code most} of these spots, nearest first, seen from above. */
    List<Integer> nearest(int[] among, double toX, double toZ, int most) {
        return Arrays.stream(among).boxed().sorted(Comparator.comparingDouble(s -> {
            double dx = x[s] + 0.5 - toX, dz = z[s] + 0.5 - toZ;
            return dx * dx + dz * dz;
        })).limit(most).toList();
    }

    Location location(World world, int spot) {
        return new Location(world, x[spot] + 0.5, y[spot], z[spot] + 0.5);
    }

    /** Points spread evenly around a zone, {@code inset} blocks inside its edge, as x, z pairs. */
    static double[][] around(Zone zone, int count, double inset, double turn) {
        double half = Math.max(0, zone.size() / 2 - inset);
        double[][] out = new double[count][];
        for (int i = 0; i < count; i++) {
            // Along the edge, not by angle: that way the gaps are the same at the corners.
            double side = (4.0 * i / count + turn * 4) % 4, along = (side % 1) * 2 - 1;
            out[i] = switch ((int) side) {
                case 0 -> new double[]{zone.x() + along * half, zone.z() - half};
                case 1 -> new double[]{zone.x() + half, zone.z() + along * half};
                case 2 -> new double[]{zone.x() - along * half, zone.z() + half};
                default -> new double[]{zone.x() - half, zone.z() - along * half};
            };
        }
        return out;
    }
}
