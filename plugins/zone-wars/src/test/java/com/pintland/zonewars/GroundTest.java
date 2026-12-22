package com.pintland.zonewars;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroundTest {

    private static final double[] SIZES = {60, 40.1, 26.8, 17.9, 12, 8};

    private interface Land {
        boolean walkable(int x, int z);
    }

    private static List<int[]> land(int side, Land l) {
        List<int[]> out = new ArrayList<>();
        for (int x = 0; x < side; x++) for (int z = 0; z < side; z++) if (l.walkable(x, z)) out.add(new int[]{x, 64, z});
        return out;
    }

    private static Ground ground(List<int[]> l) {
        return new Ground(l.stream().mapToInt(a -> a[0]).toArray(), l.stream().mapToInt(a -> a[1]).toArray(),
                l.stream().mapToInt(a -> a[2]).toArray());
    }

    private static void insideEachOther(Ground.Route r, int side) {
        assertTrue(new Zone(side / 2.0, side / 2.0, side).contains(r.stops().getFirst()));
        for (int i = 1; i < r.stops().size(); i++) assertTrue(r.stops().get(i - 1).contains(r.stops().get(i)), "step " + i);
    }

    @Test
    void everyZoneLiesInsideTheOneBefore() {
        Ground g = ground(land(90, (x, z) -> true));
        for (int seed = 0; seed < 50; seed++) {
            Ground.Route r = g.route(new Ground.Bounds(0, 0, 90, 90), SIZES, 0.5, new Random(seed));
            insideEachOther(r, 90);
            assertTrue(r.worst() > 0.75, "" + r.worst());
        }
    }

    @Test
    void theLastZoneCanBeWalkedToFromEveryStart() {
        // Two halves with a wall between them and one gap, and a lake.
        Land l = (x, z) -> (x != 45 || z == 10) && Math.hypot(x - 20, z - 60) > 14;
        for (int seed = 0; seed < 50; seed++) {
            List<int[]> spots = land(90, l);
            Ground.Route r = ground(spots).route(new Ground.Bounds(0, 0, 90, 90), SIZES, 0.5, new Random(seed));
            insideEachOther(r, 90);
            assertTrue(r.worst() >= 0.4, "seed " + seed + ": " + r.worst());
            Zone first = r.stops().getFirst(), last = r.stops().getLast();
            // From one start, without leaving the first zone, to every other start and to the last zone.
            Set<Long> reached = new HashSet<>();
            Deque<int[]> todo = new ArrayDeque<>(List.of(spots.get(r.start()[0])));
            boolean arrived = false;
            while (!todo.isEmpty()) {
                int[] a = todo.poll();
                if (!l.walkable(a[0], a[2]) || !first.contains(a[0] + 0.5, a[2] + 0.5) || !reached.add(a[0] * 1000L + a[2])) continue;
                arrived |= last.contains(a[0] + 0.5, a[2] + 0.5);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) todo.add(new int[]{a[0] + d[0], 64, a[2] + d[1]});
            }
            assertTrue(arrived);
            for (int s : r.start()) assertTrue(reached.contains(spots.get(s)[0] * 1000L + spots.get(s)[2]));
        }
    }

    @Test
    void aTallLedgeSplitsTheGround() {
        List<int[]> spots = new ArrayList<>();
        for (int x = 0; x < 30; x++) for (int z = 0; z < 30; z++) spots.add(new int[]{x, x < 10 ? 66 : 64, z});
        Ground.Route r = ground(spots).route(new Ground.Bounds(0, 0, 30, 30), new double[]{30}, 0.5, new Random(1));
        assertEquals(600, r.start().length);
    }

    @Test
    void aSmallTownStillGetsARoute() {
        Ground g = ground(land(30, (x, z) -> x % 7 != 0));
        Ground.Route r = g.route(new Ground.Bounds(0, 0, 30, 30), new double[]{30, 18, 11, 8}, 0.95, new Random(3));
        insideEachOther(r, 30);
        assertTrue(r.start().length > 0);
    }

    @Test
    void startsAreEvenlySpreadAlongTheEdge() {
        Zone z = new Zone(10, 20, 60);
        for (int n = 2; n <= 12; n++) {
            double[][] at = Ground.around(z, n, 5, 0.37);
            for (int i = 0; i < n; i++) {
                assertEquals(5, z.depth(at[i][0], at[i][1]), 1e-9);
                double[] b = at[(i + 1) % n];
                assertTrue(Math.hypot(at[i][0] - b[0], at[i][1] - b[1]) >= Math.min(50, 200.0 / n / Math.sqrt(2)) - 1e-6, n + " players");
            }
        }
    }
}
