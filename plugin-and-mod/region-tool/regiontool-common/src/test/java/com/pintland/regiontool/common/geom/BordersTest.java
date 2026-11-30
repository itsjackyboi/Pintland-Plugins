package com.pintland.regiontool.common.geom;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** WorldGuard's edge rules, overlap, snapping and the neighbour rule: the "no shared blocks" promise. */
class BordersTest {

    static Shape poly(int... xz) {
        List<Col> pts = new ArrayList<>();
        for (int i = 0; i < xz.length; i += 2) pts.add(new Col(xz[i], xz[i + 1]));
        return Shape.polygon(pts, -64, 319);
    }

    // ---- WorldGuard's inside test ----------------------------------------------------------

    @Test
    void cornersAndEdgesAreInside() {
        Shape tri = poly(0, 0, 10, 0, 0, 10);
        assertTrue(tri.containsColumn(0, 0));   // corner
        assertTrue(tri.containsColumn(10, 0));  // corner
        assertTrue(tri.containsColumn(5, 0));   // on the straight edge
        assertTrue(tri.containsColumn(5, 5));   // on the diagonal edge
        assertTrue(tri.containsColumn(2, 2));   // inside
        assertFalse(tri.containsColumn(6, 5));  // just past the diagonal
        assertFalse(tri.containsColumn(11, 0));
        assertFalse(tri.containsColumn(-1, 0));
    }

    @Test
    void cuboidIsInclusive() {
        Shape box = Shape.cuboid(0, 0, 0, 4, 10, 4);
        assertTrue(box.contains(4, 10, 4));
        assertTrue(box.contains(0, 0, 0));
        assertFalse(box.contains(5, 5, 2));
        assertFalse(box.contains(2, 11, 2));
    }

    // ---- overlap ----------------------------------------------------------------------------

    @Test
    void sharingAnEdgeLineIsAnOverlap() {
        Shape a = Shape.cuboid(0, -64, 0, 10, 319, 10);
        Shape b = Shape.cuboid(10, -64, 0, 20, 319, 10); // x = 10 is in both
        Overlap.Result o = Overlap.find(a, b, 100);
        assertEquals(11, o.columns());
        assertTrue(o.samples().stream().allMatch(c -> c.x() == 10));
    }

    @Test
    void oneBlockApartIsClean() {
        Shape a = Shape.cuboid(0, -64, 0, 10, 319, 10);
        Shape b = Shape.cuboid(11, -64, 0, 20, 319, 10);
        assertFalse(Overlap.find(a, b, 100).any());
    }

    @Test
    void differentHeightsNeverOverlap() {
        Shape a = Shape.cuboid(0, 0, 0, 10, 50, 10);
        Shape b = Shape.cuboid(0, 51, 0, 10, 90, 10);
        assertFalse(Overlap.find(a, b, 100).any());
        Overlap.Result o = Overlap.find(a, b.withY(50, 90), 100);
        assertEquals(121, o.columns());
        assertEquals(50, o.sharedMinY());
        assertEquals(50, o.sharedMaxY());
    }

    /**
     * Diagonal borders: the edge of one region on the next whole-block line over from the other's
     * tiles the ground exactly. No column is in both and none is in neither.
     */
    @Test
    void diagonalNeighboursOnAdjacentLinesTileExactly() {
        // A: below the line z = x / 2 (from (0,0) to (20,10)). B: on the next line, through (1,1) and (21,11).
        Shape a = poly(0, 0, 20, 10, 20, -10, 0, -10);
        Shape b = poly(1, 1, 21, 11, 1, 30);
        assertFalse(Overlap.find(a, b, 100).any(), "diagonal neighbours must not share a block");
        for (int x = 1; x <= 20; x++) {
            for (int z = 0; z <= 11; z++) {
                // between A's line z = x / 2 and B's line z = (x + 1) / 2, edges included
                boolean betweenLines = 2 * z >= x && 2 * z <= x + 1;
                if (betweenLines) {
                    assertTrue(a.containsColumn(x, z) || b.containsColumn(x, z), "gap at " + x + "," + z);
                }
            }
        }
    }

    // ---- snapping ---------------------------------------------------------------------------

    @Test
    void snapsNextToAStraightBorderNotOntoIt() {
        List<Footprint> n = List.of(new Footprint(Shape.cuboid(0, -64, 0, 10, 319, 10)));
        assertEquals(new Col(11, 5), Snapper.snap(new Col(13, 5), n, 3)); // pulled in
        assertEquals(new Col(11, 5), Snapper.snap(new Col(10, 5), n, 3)); // pushed out of the edge line
        assertEquals(new Col(11, 5), Snapper.snap(new Col(8, 5), n, 3));  // pushed out from inside
        assertEquals(new Col(20, 5), Snapper.snap(new Col(20, 5), n, 3)); // too far: left alone
    }

    @Test
    void snappedCornersNeverLandInANeighbour() {
        Random rnd = new Random(7);
        for (int round = 0; round < 300; round++) {
            Shape s = randomStar(rnd, rnd.nextInt(40) - 20, rnd.nextInt(40) - 20);
            List<Footprint> n = List.of(new Footprint(s));
            for (int k = 0; k < 20; k++) {
                Col want = new Col(s.minX() - 4 + rnd.nextInt(s.width() + 8), s.minZ() - 4 + rnd.nextInt(s.depth() + 8));
                Col got = Snapper.snap(want, n, 3);
                // The promise: if any clean block touching the neighbour is within reach, we land on one.
                boolean reachable = false;
                for (int dz = -3; dz <= 3 && !reachable; dz++) {
                    for (int dx = -3; dx <= 3 && !reachable; dx++) {
                        int x = want.x() + dx, z = want.z() + dz;
                        reachable = !Snapper.owned(n, x, z) && Snapper.touchesOwned(n, x, z);
                    }
                }
                if (!reachable) {
                    assertEquals(want, got, "nothing to snap to, so it should stay put");
                } else {
                    assertFalse(s.containsColumn(got.x(), got.z()), "snapped into the neighbour at " + got + " from " + want);
                    assertTrue(Snapper.touchesOwned(n, got.x(), got.z()), "snapped somewhere not touching: " + got);
                }
            }
        }
    }

    @Test
    void boxFaceStopsOneBlockShortOfANeighbour() {
        List<Footprint> n = List.of(new Footprint(Shape.cuboid(20, -64, -50, 40, 319, 50)));
        Shape box = Shape.cuboid(0, 60, 0, 9, 70, 9);
        // dragging the east face to edge 22 (last block 21, inside the neighbour): snaps back to last block 19
        Shape s = Snapper.snapBoxFace(box, Face.EAST, 22, n, 3, -64, 319);
        assertEquals(19, s.maxX());
        assertFalse(Overlap.find(s, n.get(0).shape, 1).any());
        // pulled in from a little short too
        assertEquals(19, Snapper.snapBoxFace(box, Face.EAST, 18, n, 3, -64, 319).maxX());
        // far away: left exactly where it was dragged
        assertEquals(11, Snapper.snapBoxFace(box, Face.EAST, 12, n, 3, -64, 319).maxX());
        // a neighbour on the west side
        List<Footprint> w = List.of(new Footprint(Shape.cuboid(-30, -64, 0, -5, 319, 9)));
        assertEquals(-4, Snapper.snapBoxFace(box, Face.WEST, -6, w, 3, -64, 319).minX());
        // top faces are never snapped
        assertEquals(80, Snapper.snapBoxFace(box, Face.UP, 81, n, 3, -64, 319).maxY());
    }

    // ---- the neighbour rule -----------------------------------------------------------------

    @Test
    void samePriorityIsANeighbourUnlessToggled() {
        assertTrue(Neighbours.isNeighbour(0, 0, "auto"));
        assertFalse(Neighbours.isNeighbour(0, 10, "auto"));
        assertTrue(Neighbours.isNeighbour(0, 10, "on"));
        assertFalse(Neighbours.isNeighbour(5, 5, "off"));
        assertTrue(Neighbours.isNeighbour(5, 5, null));
    }

    @Test
    void neighbourListSkipsSelfOtherPrioritiesAndOtherHeights() {
        Shape box = Shape.cuboid(0, 0, 0, 10, 50, 10);
        List<Messages.Region> all = List.of(
                new Messages.Region("town_a", box, 0, null, "auto"),
                new Messages.Region("tavern", box, 10, null, "auto"),
                new Messages.Region("forced", box, 10, null, "on"),
                new Messages.Region("ignored", box, 0, null, "off"),
                new Messages.Region("sky", box.withY(100, 120), 0, null, "auto"),
                new Messages.Region("me", box, 0, null, "auto"));
        List<String> ids = Neighbours.of(all, "ME", 0, box).stream().map(Messages.Region::id).toList();
        assertEquals(List.of("town_a", "forced"), ids);
    }

    @Test
    void changingPriorityClearsTheClash() {
        Shape town = Shape.cuboid(0, -64, 0, 100, 319, 100);
        Shape tavern = Shape.cuboid(10, -64, 10, 20, 319, 20);
        List<Messages.Region> all = List.of(new Messages.Region("town", town, 0, null, "auto"));
        assertEquals(1, Neighbours.clashes(tavern, Neighbours.of(all, null, 0, tavern), 10).size());
        assertEquals(121, Neighbours.clashes(tavern, Neighbours.of(all, null, 0, tavern), 10).get(0).columns());
        assertTrue(Neighbours.clashes(tavern, Neighbours.of(all, null, 10, tavern), 10).isEmpty());
    }

    // ---- block counts -------------------------------------------------------------------------

    @Test
    void picksTheoremMatchesWorldGuardCount() {
        Random rnd = new Random(42);
        for (int round = 0; round < 200; round++) {
            Shape s = randomStar(rnd, 0, 0);
            if (PolygonMath.selfIntersects(s.points())) continue;
            long brute = 0;
            for (int z = s.minZ(); z <= s.maxZ(); z++) {
                for (int x = s.minX(); x <= s.maxX(); x++) {
                    if (s.containsColumn(x, z)) brute++;
                }
            }
            assertEquals(brute, PolygonMath.columns(s), "for " + s);
        }
    }

    @Test
    void keyholeOutlinesCountEveryBlockOnce() {
        Shape ring = SampleCities.ring();
        long brute = 0;
        for (int z = ring.minZ(); z <= ring.maxZ(); z++) {
            for (int x = ring.minX(); x <= ring.maxX(); x++) {
                if (ring.containsColumn(x, z)) brute++;
            }
        }
        assertEquals(brute, PolygonMath.columns(ring), "the slit must not be counted twice");
        assertEquals(brute, PolygonMath.columns(ring), "and the remembered answer is the same");
    }

    @Test
    void touchingIsNotCrossing() {
        assertTrue(PolygonMath.edgesCross(poly(0, 0, 10, 10, 10, 0, 0, 10).points()), "a bow tie crosses");
        assertFalse(PolygonMath.edgesCross(SampleCities.ring().points()), "a keyhole slit only touches");
        assertTrue(PolygonMath.selfIntersects(SampleCities.ring().points()), "but it does touch");
        assertFalse(PolygonMath.edgesCross(SampleCities.harbour().points()));
    }

    @Test
    void crossingEdgesAreFound() {
        assertTrue(PolygonMath.selfIntersects(poly(0, 0, 10, 10, 10, 0, 0, 10).points())); // a bow tie
        assertFalse(PolygonMath.selfIntersects(poly(0, 0, 10, 0, 10, 10, 0, 10).points()));
        assertFalse(PolygonMath.selfIntersects(poly(0, 0, 10, 0, 5, 5).points()));
    }

    /** A random star-shaped polygon (corners sorted by angle round a centre), so edges never cross. */
    static Shape randomStar(Random rnd, int cx, int cz) {
        int n = 3 + rnd.nextInt(9);
        double[] angles = new double[n];
        for (int i = 0; i < n; i++) angles[i] = rnd.nextDouble() * Math.PI * 2;
        java.util.Arrays.sort(angles);
        List<Col> pts = new ArrayList<>();
        for (double a : angles) {
            double r = 3 + rnd.nextDouble() * 25;
            Col c = new Col(cx + (int) Math.round(Math.cos(a) * r), cz + (int) Math.round(Math.sin(a) * r));
            if (pts.isEmpty() || !pts.get(pts.size() - 1).equals(c)) pts.add(c);
        }
        while (pts.size() < 3) pts.add(new Col(cx + pts.size() * 5, cz - pts.size() * 3));
        return Shape.polygon(pts, -64, 319);
    }
}
