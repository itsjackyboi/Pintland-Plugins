package com.pintland.minigameshub.area;

import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TownShapeTest {

    private static void assertInside(TownShape.Columns region, TownShape.Square s) {
        for (int x = s.minX(); x < s.minX() + s.size(); x++) {
            for (int z = s.minZ(); z < s.minZ() + s.size(); z++) {
                assertTrue(region.contains(x, z), "column " + x + ", " + z + " of " + s + " is outside the region");
            }
        }
    }

    private static BoundingBox box(int x0, int z0, int x1, int z1) {
        return new BoundingBox(x0, 0, z0, x1, 100, z1);
    }

    @Test
    void rectangleGivesItsShortSide() {
        TownShape.Columns r = (x, z) -> x >= -50 && x < 70 && z >= 10 && z < 90;
        TownShape.Square s = TownShape.fit(r, box(-50, 10, 70, 90), 400);
        assertEquals(80, s.size());
        assertInside(r, s);
    }

    @Test
    void smallRequestSitsInTheMiddle() {
        TownShape.Columns r = (x, z) -> x >= 0 && x < 200 && z >= 0 && z < 200;
        TownShape.Square s = TownShape.fit(r, box(0, 0, 200, 200), 40);
        assertEquals(new TownShape.Square(80, 80, 40), s);
    }

    @Test
    void diamondNeverSticksOut() {
        TownShape.Columns r = (x, z) -> Math.abs(x) + Math.abs(z) <= 60;
        TownShape.Square s = TownShape.fit(r, box(-60, -60, 61, 61), 400);
        assertInside(r, s);
        assertTrue(s.size() >= 60, "got " + s);
    }

    @Test
    void lShapeUsesOneArm() {
        TownShape.Columns r = (x, z) -> x >= 0 && z >= 0 && (x < 40 && z < 200 || z < 40 && x < 200);
        TownShape.Square s = TownShape.fit(r, box(0, 0, 200, 200), 400);
        assertEquals(40, s.size());
        assertInside(r, s);
    }

    @Test
    void hugeRegionIsSampledButStillExact() {
        TownShape.Columns r = (x, z) -> (long) x * x + (long) z * z <= 900L * 900;
        for (int want : new int[]{50, 399, 1000, 5000}) {
            TownShape.Square s = TownShape.fit(r, box(-900, -900, 901, 901), want);
            assertNotNull(s);
            assertInside(r, s);
            assertTrue(s.size() >= Math.min(want, 1200), "wanted " + want + ", got " + s);
        }
    }

    @Test
    void emptyRegion() {
        assertNull(TownShape.fit((x, z) -> false, box(0, 0, 10, 10), 40));
    }
}
