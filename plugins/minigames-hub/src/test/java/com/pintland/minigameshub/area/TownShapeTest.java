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

    // ------------------------------------------------------------------ squares that must contain certain spots

    private static void assertCovers(TownShape.Square s, TownShape.Rect r) {
        assertNotNull(s);
        assertTrue(s.minX() <= r.minX() && s.minZ() <= r.minZ() && s.minX() + s.size() > r.maxX()
                && s.minZ() + s.size() > r.maxZ(), s + " doesn't contain " + r);
    }

    @Test
    void coveringMovesTheSquareToTheSpots() {
        TownShape.Columns r = (x, z) -> x >= 0 && x < 200 && z >= 0 && z < 200;
        TownShape.Rect corner = new TownShape.Rect(2, 190, 9, 199);
        TownShape.Square s = TownShape.fit(r, box(0, 0, 200, 200), 40, corner);
        assertEquals(new TownShape.Square(2, 160, 40), s);
    }

    @Test
    void coveringGrowsWhenTheSpotsNeedIt() {
        TownShape.Columns r = (x, z) -> x >= 0 && x < 200 && z >= 0 && z < 200;
        TownShape.Rect wide = new TownShape.Rect(20, 50, 149, 60);
        TownShape.Square s = TownShape.fit(r, box(0, 0, 200, 200), 40, wide);
        assertEquals(130, s.size());
        assertCovers(s, wide);
        assertInside(r, s);
    }

    @Test
    void coveringUsesTheArmTheSpotsAreIn() {
        TownShape.Columns r = (x, z) -> x >= 0 && z >= 0 && (x < 40 && z < 200 || z < 40 && x < 200);
        TownShape.Rect end = new TownShape.Rect(5, 180, 20, 199);
        TownShape.Square s = TownShape.fit(r, box(0, 0, 200, 200), 400, end);
        assertEquals(new TownShape.Square(0, 160, 40), s);
    }

    @Test
    void coveringRefusesSpotsThatDoNotFit() {
        TownShape.Columns r = (x, z) -> x >= 0 && z >= 0 && (x < 40 && z < 200 || z < 40 && x < 200);
        // One spot in each arm: every square with both of them sticks out of the region.
        assertNull(TownShape.fit(r, box(0, 0, 200, 200), 40, new TownShape.Rect(10, 10, 150, 150)));
        // Outside the region, but inside its outer box; and outside both.
        assertNull(TownShape.fit(r, box(0, 0, 200, 200), 40, new TownShape.Rect(150, 150, 150, 150)));
        assertNull(TownShape.fit(r, box(0, 0, 200, 200), 40, new TownShape.Rect(-5, 10, 3, 10)));
    }

    /** Against every possible square, in regions of random shape. */
    @Test
    void coveringFindsTheBestThereIs() {
        java.util.Random random = new java.util.Random(7);
        int found = 0, none = 0;
        for (int round = 0; round < 400; round++) {
            boolean[][] in = new boolean[30][30];
            for (int i = 0; i < 4; i++) {
                int x0 = random.nextInt(20), z0 = random.nextInt(20), w = 4 + random.nextInt(20), d = 4 + random.nextInt(20);
                for (int x = x0; x < Math.min(30, x0 + w); x++) for (int z = z0; z < Math.min(30, z0 + d); z++) in[x][z] = true;
            }
            TownShape.Columns r = (x, z) -> x >= 0 && z >= 0 && x < 30 && z < 30 && in[x][z];
            int ax = random.nextInt(30), az = random.nextInt(30);
            TownShape.Rect must = new TownShape.Rect(ax, az, Math.min(29, ax + random.nextInt(8)), Math.min(29, az + random.nextInt(8)));
            int need = Math.max(must.maxX() - must.minX(), must.maxZ() - must.minZ()) + 1, wanted = 1 + random.nextInt(20);
            int best = 0;
            for (int size = Math.max(wanted, need); size >= need && best == 0; size--) {
                for (int x = 0; x + size <= 30 && best == 0; x++) {
                    for (int z = 0; z + size <= 30 && best == 0; z++) {
                        if (x > must.minX() || z > must.minZ() || x + size <= must.maxX() || z + size <= must.maxZ()) continue;
                        boolean all = true;
                        for (int i = x; i < x + size && all; i++) for (int j = z; j < z + size && all; j++) all = in[i][j];
                        if (all) best = size;
                    }
                }
            }
            TownShape.Square s = TownShape.fit(r, box(0, 0, 30, 30), wanted, must);
            assertEquals(best, s == null ? 0 : s.size(), "round " + round);
            if (s == null) {
                none++;
            } else {
                found++;
                assertCovers(s, must);
                assertInside(r, s);
            }
        }
        assertTrue(found > 50 && none > 50, found + " found, " + none + " not");
    }

    @Test
    void coveringInAHugeRegion() {
        TownShape.Columns r = (x, z) -> (long) x * x + (long) z * z <= 1500L * 1500;
        BoundingBox b = box(-1500, -1500, 1501, 1501);
        for (int want : new int[]{100, 1000, 3000}) {
            for (TownShape.Rect must : new TownShape.Rect[]{new TownShape.Rect(-40, 1300, 60, 1450), new TownShape.Rect(-1500, 0, -1500, 0),
                    new TownShape.Rect(-900, -900, 900, 900)}) {
                TownShape.Square s = TownShape.fit(r, b, want, must);
                assertCovers(s, must);
                assertInside(r, s);
            }
        }
    }
}
