package com.pintland.regiontool.server;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Overlap;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.SampleCities;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Messages;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Odd town outlines, checked block by block against the real WorldGuard classes: what WorldGuard
 * counts as inside must be exactly what the tool shows, counts and promises.
 */
class StrangeCitiesTest {

    static final int Y = 64;

    static boolean in(ProtectedRegion r, int x, int z) {
        return r.contains(BlockVector3.at(x, Y, z));
    }

    @Test
    void everyCityMatchesWorldGuardBlockForBlock() {
        for (Map.Entry<String, Shape> e : SampleCities.all().entrySet()) {
            Shape s = e.getValue();
            assertNull(s.problem(), e.getKey());
            ProtectedRegion wg = WgRulesMatchWorldGuardTest.real(e.getKey(), s);
            long count = 0;
            for (int z = s.minZ() - 2; z <= s.maxZ() + 2; z++) {
                for (int x = s.minX() - 2; x <= s.maxX() + 2; x++) {
                    boolean w = in(wg, x, z);
                    assertEquals(w, s.containsColumn(x, z), e.getKey() + " at " + x + "," + z);
                    if (w) count++;
                }
            }
            assertTrue(count > 0, e.getKey());
            assertEquals(count, PolygonMath.columns(s), e.getKey() + ": the block count the tool shows");
        }
        assertEquals(200, SampleCities.coast().points().size(), "the coastline really has 200 corners");
    }

    @Test
    void harbourBayIsOutsideAndItsShoreIsInside() {
        ProtectedRegion h = WgRulesMatchWorldGuardTest.real("harbour", SampleCities.harbour());
        assertFalse(in(h, 350, 0), "the middle of the bay is water, not town");
        assertFalse(in(h, 379, 0), "the bay's mouth is open");
        assertTrue(in(h, 320, 0), "the shore at the back of the bay is town");
        assertTrue(in(h, 310, 0));
        assertTrue(in(h, 370, -50), "the angled corner is town");
        assertFalse(in(h, 380, -60), "outside the cut corner");
        assertEquals(PolygonMath.columns(SampleCities.harbour()), count(h, SampleCities.harbour()));
    }

    @Test
    void serpentineCoversExactlyItsWindingBand() {
        Shape s = SampleCities.serpentine();
        ProtectedRegion wg = WgRulesMatchWorldGuardTest.real("serpentine", s);
        for (int z = -85; z <= 85; z++) {
            for (int x = 415; x <= 480; x++) {
                boolean meant = false;
                for (int[] r : SampleCities.serpentineBlocks()) meant |= x >= r[0] && x <= r[2] && z >= r[1] && z <= r[3];
                assertEquals(meant, in(wg, x, z), "at " + x + "," + z);
            }
        }
    }

    @Test
    void interlockingCombsShareNothingAndLeaveNoGap() {
        ProtectedRegion a = WgRulesMatchWorldGuardTest.real("comb_a", SampleCities.combA());
        ProtectedRegion b = WgRulesMatchWorldGuardTest.real("comb_b", SampleCities.combB());
        for (int z = -100; z <= -30; z++) {
            for (int x = 600; x <= 639; x++) {
                int owners = (in(a, x, z) ? 1 : 0) + (in(b, x, z) ? 1 : 0);
                assertEquals(1, owners, "block " + x + "," + z + " should belong to exactly one comb");
            }
        }
        assertFalse(Overlap.find(SampleCities.combA(), SampleCities.combB(), 1).any());
        // and the plugin's rule agrees: same priority, no clash, so both may be defined
        List<Messages.Region> regions = List.of(new Messages.Region("comb_a", SampleCities.combA(), 0, null, "auto"));
        assertTrue(Neighbours.clashes(SampleCities.combB(), Neighbours.of(regions, "comb_b", 0, SampleCities.combB()), 5).isEmpty());
    }

    /**
     * WorldGuard polygons can't have holes. A ring town is drawn as one outline that runs in along a
     * slit, round the hole and back out. The hole must count as outside, so another town fits in it.
     */
    @Test
    void ringTownAroundACoreTownTilesTheSquareExactly() {
        ProtectedRegion ring = WgRulesMatchWorldGuardTest.real("ring_town", SampleCities.ring());
        ProtectedRegion core = WgRulesMatchWorldGuardTest.real("core_town", SampleCities.core());
        assertFalse(in(ring, 750, 0), "the hole is not part of the ring");
        assertTrue(in(ring, 750, -35), "the slit belongs to the ring");
        assertTrue(in(ring, 730, 0), "the hole's border belongs to the ring");
        for (int z = -50; z <= 50; z++) {
            for (int x = 700; x <= 800; x++) {
                int owners = (in(ring, x, z) ? 1 : 0) + (in(core, x, z) ? 1 : 0);
                assertEquals(1, owners, "block " + x + "," + z + " should belong to exactly one of ring and core");
            }
        }
    }

    @Test
    void starAndCoastAreSimpleOutlines() {
        assertFalse(PolygonMath.selfIntersects(SampleCities.star().points()));
        assertFalse(PolygonMath.selfIntersects(SampleCities.coast().points()));
        assertFalse(PolygonMath.selfIntersects(SampleCities.serpentine().points()));
        assertFalse(PolygonMath.selfIntersects(SampleCities.combA().points()));
        assertFalse(PolygonMath.selfIntersects(SampleCities.combB().points()));
    }

    static long count(ProtectedRegion r, Shape s) {
        long n = 0;
        for (int z = s.minZ(); z <= s.maxZ(); z++) {
            for (int x = s.minX(); x <= s.maxX(); x++) {
                if (in(r, x, z)) n++;
            }
        }
        return n;
    }
}
