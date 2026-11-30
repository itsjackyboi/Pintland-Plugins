package com.pintland.regiontool.server;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Overlap;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Snapper;
import com.pintland.regiontool.common.geom.Footprint;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The mod and the plugin decide "inside or not" with our copy of WorldGuard's rule. This checks that
 * copy against the real WorldGuard classes, block by block, so what the tool shows is what
 * WorldGuard will do.
 */
class WgRulesMatchWorldGuardTest {

    static ProtectedRegion real(String id, Shape s) {
        if (s.isCuboid()) {
            Col a = s.points().get(0), b = s.points().get(1);
            return new ProtectedCuboidRegion(id, BlockVector3.at(a.x(), s.minY(), a.z()), BlockVector3.at(b.x(), s.maxY(), b.z()));
        }
        List<BlockVector2> pts = new ArrayList<>();
        for (Col c : s.points()) pts.add(BlockVector2.at(c.x(), c.z()));
        return new ProtectedPolygonalRegion(id, pts, s.minY(), s.maxY());
    }

    static Shape randomPolygon(Random rnd) {
        int n = 3 + rnd.nextInt(10);
        List<Col> pts = new ArrayList<>();
        // fully random corners: concave, collinear, repeated and even crossing outlines all included
        for (int i = 0; i < n; i++) pts.add(new Col(rnd.nextInt(41) - 20, rnd.nextInt(41) - 20));
        return Shape.polygon(pts, rnd.nextInt(10), 10 + rnd.nextInt(10));
    }

    @Test
    void polygonInsideTestMatchesWorldGuardExactly() {
        Random rnd = new Random(1);
        for (int round = 0; round < 2000; round++) {
            Shape s = randomPolygon(rnd);
            ProtectedRegion wg = real("r", s);
            for (int z = -22; z <= 22; z++) {
                for (int x = -22; x <= 22; x++) {
                    int y = rnd.nextInt(22);
                    assertEquals(wg.contains(BlockVector3.at(x, y, z)), s.contains(x, y, z),
                            "at " + x + "," + y + "," + z + " for " + s);
                }
            }
        }
    }

    @Test
    void cuboidInsideTestMatchesWorldGuard() {
        Random rnd = new Random(2);
        for (int round = 0; round < 300; round++) {
            Shape s = Shape.cuboid(rnd.nextInt(30) - 15, rnd.nextInt(10), rnd.nextInt(30) - 15,
                    rnd.nextInt(30) - 15, 10 + rnd.nextInt(10), rnd.nextInt(30) - 15);
            ProtectedRegion wg = real("r", s);
            for (int z = -16; z <= 16; z++) {
                for (int x = -16; x <= 16; x++) {
                    int y = rnd.nextInt(22);
                    assertEquals(wg.contains(BlockVector3.at(x, y, z)), s.contains(x, y, z));
                }
            }
        }
    }

    @Test
    void readingARegionBackGivesTheSameShape() {
        Random rnd = new Random(3);
        for (int i = 0; i < 100; i++) {
            Shape s = randomPolygon(rnd);
            assertEquals(s, RegionBridge.shapeOf(real("p", s)));
        }
        Shape box = Shape.cuboid(-5, 0, 3, 9, 40, 12);
        assertEquals(box, RegionBridge.shapeOf(real("b", box)));
    }

    /** Every column the overlap scan reports really is in both regions, by WorldGuard's own test, and none is missed. */
    @Test
    void overlapAgreesWithWorldGuard() {
        Random rnd = new Random(4);
        for (int round = 0; round < 300; round++) {
            Shape a = randomPolygon(rnd).withY(0, 10), b = randomPolygon(rnd).withY(0, 10);
            ProtectedRegion ra = real("a", a), rb = real("b", b);
            int expected = 0;
            for (int z = -20; z <= 20; z++) {
                for (int x = -20; x <= 20; x++) {
                    BlockVector3 p = BlockVector3.at(x, 5, z);
                    if (ra.contains(p) && rb.contains(p)) expected++;
                }
            }
            assertEquals(expected, Overlap.find(a, b, 0).columns(), a + " vs " + b);
        }
    }

    /**
     * A town drawn with snapped corners beside a straight-edged neighbour shares no block with it, by
     * WorldGuard's own test: the corners land one block off the neighbour's edge, never on it.
     */
    @Test
    void snappedTownLeavesTheNeighboursEdgeBlocksAlone() {
        Shape neighbour = Shape.polygon(List.of(new Col(0, 0), new Col(50, 0), new Col(50, 40), new Col(0, 40)), -64, 319);
        List<Footprint> fp = List.of(new Footprint(neighbour));
        // corners clicked roughly along the neighbour's east edge (x = 50), some on it, some inside
        List<Col> pts = new ArrayList<>();
        for (Col want : List.of(new Col(50, -2), new Col(49, 20), new Col(52, 42))) pts.add(Snapper.snap(want, fp, 3));
        pts.add(new Col(90, 42));
        pts.add(new Col(90, -2));
        Shape town = Shape.polygon(pts, -64, 319);
        ProtectedRegion rn = real("neighbour", neighbour), rt = real("town", town);
        for (int z = -5; z <= 45; z++) {
            for (int x = 40; x <= 95; x++) {
                BlockVector3 p = BlockVector3.at(x, 64, z);
                assertFalse(rn.contains(p) && rt.contains(p), "both own " + x + "," + z + " (town " + town + ")");
            }
        }
        List<Messages.Region> regions = List.of(new Messages.Region("neighbour", neighbour, 0, null, "auto"));
        assertTrue(Neighbours.clashes(town, Neighbours.of(regions, "town", 0, town), 10).isEmpty());
    }

    @Test
    void overlapMessageIsPlainWords() {
        String msg = Neighbours.overlapMessage(List.of(
                new Messages.Clash("north_town", 0, 12, -64, 319, List.of()),
                new Messages.Clash("east_town", 0, 1, -64, 319, List.of())), 0);
        assertTrue(msg.contains("north_town (12 columns) and east_town (1 column)"), msg);
        assertTrue(msg.contains("different priority"), msg);
        assertFalse(msg.contains("—"), "no em dashes in player-facing text");
    }
}
