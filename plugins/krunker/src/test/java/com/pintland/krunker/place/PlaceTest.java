package com.pintland.krunker.place;

import com.pintland.minigameshub.api.Spot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

class PlaceTest {

    private static long[] floor(int x0, int z0, int x1, int z1, int y) {
        LongStream.Builder b = LongStream.builder();
        for (int x = x0; x < x1; x++) for (int z = z0; z < z1; z++) b.add(Spot.pack(x, y, z));
        return b.build().toArray();
    }

    private static long[] both(long[] a, long[] b) {
        return LongStream.concat(Arrays.stream(a), Arrays.stream(b)).toArray();
    }

    private static boolean has(WalkMap m, long s) {
        return Arrays.stream(m.spots()).anyMatch(o -> o == s);
    }

    @Test
    void roomBehindAClosedDoorIsLeftOut() {
        long door = Spot.pack(20, 64, 5), room = Spot.pack(25, 64, 5);
        long[] all = both(both(floor(0, 0, 20, 20, 64), new long[]{door}), floor(21, 0, 30, 10, 64));
        assertTrue(has(WalkMap.of(all, s -> false), room));
        WalkMap shut = WalkMap.of(all, s -> s == door);
        assertFalse(has(shut, room));
        assertEquals(400, shut.size());
    }

    @Test
    void placesYouCanOnlyDropIntoAreLeftOut() {
        WalkMap m = WalkMap.of(both(floor(-30, -30, 0, 0, 64), floor(0, -30, 5, 0, 61)), s -> false);
        assertEquals(900, m.size());
    }

    @Test
    void oneBlockStepsAndNegativeCoordinatesConnect() {
        assertEquals(1000, WalkMap.of(both(floor(-10, -25, 0, 25, -60), floor(0, -25, 10, 25, -59)), s -> false).size());
    }

    @Test
    void basesAreFairAndFarApart() {
        for (int seed = 0; seed < 50; seed++) {
            // An L-shaped town, so the straight line and the walk differ.
            WalkMap m = WalkMap.of(both(floor(0, 0, 80, 30, 64), floor(0, 30, 30, 80, 64)), s -> false);
            Layout l = new Layout(m, m.spots(), 40, 64, 40, new Random(seed));
            Layout.Bases b = l.bases(40);
            assertNotNull(b);
            assertTrue(WalkMap.apart(b.red(), b.blue()) >= 40);
            int[] walk = m.distances(m.closest(40, 64, 40));
            int r = walk[m.near(Spot.x(b.red()), 64, Spot.z(b.red()))], u = walk[m.near(Spot.x(b.blue()), 64, Spot.z(b.blue()))];
            assertTrue(Math.abs(r - u) <= Math.max(3, 0.15 * Math.max(r, u)), r + " vs " + u);
        }
    }

    @Test
    void noFairBasesInASmallPlace() {
        WalkMap m = WalkMap.of(floor(0, 0, 25, 25, 64), s -> false);
        assertNull(new Layout(m, m.spots(), 12, 64, 12, new Random(1)).bases(40));
    }

    @Test
    void hillsNeedMoreThanOneWayIn() {
        // A dead-end alcove: a 9 wide room with a corridor on one side only.
        long[] alcove = both(floor(0, 0, 9, 9, 64), floor(9, 3, 40, 6, 64));
        WalkMap m = WalkMap.of(alcove, s -> false);
        Layout l = new Layout(m, m.spots(), 4, 64, 4, new Random(1));
        assertFalse(l.open(Spot.pack(4, 64, 4), 4));
        WalkMap square = WalkMap.of(floor(0, 0, 30, 30, 64), s -> false);
        assertTrue(new Layout(square, square.spots(), 15, 64, 15, new Random(1)).open(Spot.pack(15, 64, 15), 4));
    }

    @Test
    void hillsMoveAwayFromTheLastOne() {
        WalkMap m = WalkMap.of(floor(0, 0, 60, 60, 64), s -> false);
        List<Long> hills = new Layout(m, m.spots(), 30, 64, 30, new Random(3)).hills(6, 4, 15);
        assertEquals(6, hills.size());
        for (int i = 1; i < hills.size(); i++) assertTrue(WalkMap.apart(hills.get(i), hills.get(i - 1)) >= 15);
    }
}
