package com.pintland.minigameshub.area;

import com.pintland.minigameshub.api.Spot;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

/** A play area in the shape of an L, 20 x 20 with the corner x, z >= 10 missing, blocks 64 to 70. */
class ShapeTest {

    private static final Shape L = new Shape() {
        @Override
        public boolean contains(int x, int y, int z) {
            return x >= 0 && x < 20 && z >= 0 && z < 20 && !(x >= 10 && z >= 10) && y >= 64 && y <= 70;
        }

        @Override
        public int[] column(int x, int z) {
            return contains(x, 64, z) ? new int[]{64, 70} : new int[0];
        }

        @Override
        public BoundingBox bounds() {
            return new BoundingBox(0, 64, 0, 20, 71, 20);
        }
    };

    private static final World WORLD = (World) Proxy.newProxyInstance(ShapeTest.class.getClassLoader(), new Class[]{World.class},
            (p, m, a) -> m.getName().equals("equals") ? p == a[0] : m.getName().equals("hashCode") ? 1 : null);

    private static Location at(double x, double y, double z) {
        return new Location(WORLD, x, y, z);
    }

    private static Area area(long... spots) {
        return new Area(WORLD, L.bounds(), Area.middle(WORLD, L.bounds(), spots, spots, L), spots, spots, null, L);
    }

    @Test
    void theOutlineIsTheEdgeNotTheBox() {
        Area a = area(Spot.pack(5, 64, 5));
        assertTrue(a.contains(at(9.9, 65, 9.9)));
        assertTrue(a.contains(at(19.5, 65, 9.5)));
        assertFalse(a.contains(at(10.1, 65, 10.1)));
        assertFalse(a.contains(at(-0.1, 65, 5)));
        assertTrue(a.containsColumn(at(15, 65, 15), 0)); // still protected ground
    }

    @Test
    void feetMayBeOnTopAndOnPaths() {
        assertTrue(L.feet(5, 71.4, 5)); // on the highest block, or jumping there
        assertFalse(L.feet(5, 72.1, 5));
        assertTrue(L.feet(5, 63.94, 5)); // a path is a little lower than a full block
        assertFalse(L.feet(5, 63.2, 5));
    }

    @Test
    void theMiddleIsOnTheGround() {
        // Most of the ground is in one arm, so the middle is there and not at the corner of the box's middle.
        long[] spots = new long[60];
        for (int i = 0; i < 60; i++) spots[i] = Spot.pack(i % 5, 64, 5 + i / 5);
        Location c = area(spots).center();
        assertTrue(c.getX() < 5 && c.getZ() > 8 && c.getZ() < 13, c.toString());
    }

    @Test
    void pushedBackAwayFromTheInnerCorner() {
        Location in = area(Spot.pack(5, 64, 5)).awayFromEdge(at(9.95, 65, 15));
        assertEquals(9.4, in.getX(), 1e-9);
        assertEquals(15, in.getZ(), 1e-9);
        in = area(Spot.pack(5, 64, 5)).awayFromEdge(at(0.01, 65, 0.02));
        assertEquals(0.6, in.getX(), 1e-9);
        assertEquals(0.6, in.getZ(), 1e-9);
    }
}
