package com.pintland.regiontool.common.geom;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.net.Json;
import com.pintland.regiontool.common.net.Messages;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Uneven floors and ceilings, towns made of parts, carving round a neighbour, and the easier handles. */
class TownsTest {

    static Ray to(double ox, double oy, double oz, double tx, double ty, double tz) {
        return new Ray(new V3(ox, oy, oz), new V3(tx - ox, ty - oy, tz - oz));
    }

    // ---- corner heights --------------------------------------------------------------------------

    @Test
    void aFloorSlopesEvenlyBetweenItsCorners() {
        Shape ramp = Shape.uneven(List.of(new Col(0, 0), new Col(20, 0), new Col(20, 10), new Col(0, 10)),
                List.of(-60, -40, -40, -60), List.of(0, 0, 0, 0));
        Solid s = new Solid(ramp);
        for (int x = 0; x <= 20; x++) {
            for (int z = 0; z <= 10; z++) {
                assertEquals(-60 + x, s.floor(x, z), x + "," + z);
                assertEquals(0, s.ceiling(x, z));
                assertTrue(s.contains(x, -60 + x, z));
                assertFalse(s.contains(x, -61 + x, z));
            }
        }
        assertEquals(-60, ramp.minY());
        assertNull(ramp.tops(), "an even ceiling is stored as one height");
    }

    @Test
    void everyOutlineIsCutIntoTrianglesThatCoverItExactly() {
        Map<String, Shape> all = new java.util.LinkedHashMap<>(SampleCities.all());
        all.put("harbour", SampleCities.harbour());
        all.put("underground", SampleCities.underhillUnderground());
        all.forEach((id, shape) -> {
            long sum = 0;
            for (int[] t : Solid.triangulate(shape.points())) {
                sum += Math.abs(PolygonMath.twiceArea(List.of(shape.points().get(t[0]), shape.points().get(t[1]), shape.points().get(t[2]))));
            }
            assertEquals(Math.abs(PolygonMath.twiceArea(shape.points())), sum, id);
        });
    }

    @Test
    void heightsStayBetweenTheCornersAndHitThemExactly() {
        Random rnd = new Random(5);
        for (int round = 0; round < 200; round++) {
            Shape flat = BordersTest.randomStar(rnd, 0, 0);
            if (PolygonMath.selfIntersects(flat.points())) continue;
            List<Integer> low = flat.points().stream().map(c -> rnd.nextInt(60) - 2000).toList();
            List<Integer> high = low.stream().map(y -> y + rnd.nextInt(3000)).toList();
            Shape s = Shape.uneven(flat.points(), low, high);
            Solid solid = new Solid(s);
            for (int i = 0; i < s.points().size(); i++) {
                Col c = s.points().get(i);
                assertEquals(s.bottomAt(i), solid.floor(c.x(), c.z()));
                assertEquals(s.topAt(i), solid.ceiling(c.x(), c.z()));
            }
            for (int z = s.minZ(); z <= s.maxZ(); z++) {
                for (int x = s.minX(); x <= s.maxX(); x++) {
                    if (!s.containsColumn(x, z)) continue;
                    int f = solid.floor(x, z), c = solid.ceiling(x, z);
                    assertTrue(f >= s.minY() && c <= s.maxY() && f <= c, s + " at " + x + "," + z + ": " + f + ".." + c);
                }
            }
        }
    }

    @Test
    void cornerHeightsFollowEveryEdit() {
        Shape s = SampleCities.underhillUnderground();
        Shape more = s.insertCorner(0, new Col(965, 8));
        assertEquals(-30, more.bottomAt(1), "a new corner halfway along carries on the slope");
        assertEquals(s, more.removeCorner(1));
        assertEquals(s.bottomAt(2), Edits.setPoint(s.points(), 2, new Col(1060, 20)).isEmpty() ? 0 : s.withPoints(Edits.setPoint(s.points(), 2, new Col(1060, 20))).bottomAt(2));
        Shape up = s.translate(0, 5, 0);
        assertEquals(-55, up.bottomAt(2));
        assertEquals(-5, up.topAt(2));
        Shape lower = Edits.setFace(s, Face.DOWN, s.minY() - 10, -64, 319);
        assertEquals(-64, lower.bottomAt(2), "stopped at the bottom of the world");
        assertEquals(-24, lower.bottomAt(0), "and the rest moved with it");
        assertFalse(s.withY(-50, 10).isUneven());
        assertEquals(s, Json.GSON.fromJson(Json.GSON.toJson(s), Shape.class));
        assertFalse(Json.GSON.toJson(s.withY(0, 5)).contains("bottoms"), "level shapes look the same as before on the wire");
        Shape box = Shape.cuboid(0, 0, 0, 9, 10, 9).withCornerY(2, -5, 10);
        assertTrue(box.isPolygon() && box.bottomAt(2) == -5 && box.bottomAt(0) == 0);
        assertNotNull(new Shape(Shape.POLYGON, 0, 5, s.points(), List.of(1, 2), null).problem());
    }

    // ---- parts and carving ---------------------------------------------------------------------------

    static Messages.Region region(String id, Shape first, List<Shape> more, List<String> around) {
        return new Messages.Region(id, first, 0, null, "auto", more, around);
    }

    @Test
    void underhillUnderHilltownSharesNothingOnceHilltownMakesRoom() {
        Shape streets = SampleCities.underhillStreets(), under = SampleCities.underhillUnderground(), hilltown = SampleCities.hilltown();
        List<Shape> underhill = List.of(streets, under);
        List<Messages.Region> world = List.of(region("hilltown", hilltown, null, null));
        List<Messages.Region> near = Neighbours.of(world, "underhill", 0, underhill);
        assertEquals(1, Neighbours.clashes("underhill", underhill, null, null, near, world, 10).size(), "straight up and down they collide");
        assertTrue(Neighbours.clashes("underhill", underhill, List.of("Hilltown"), null, near, world, 10).isEmpty());
        assertTrue(Neighbours.clashes("underhill", underhill, null, List.of("hilltown"), near, world, 10).isEmpty());

        Volume s = new Volume(underhill, List.of()), f = new Volume(List.of(hilltown), underhill);
        Volume whole = Volume.of(hilltown);
        int underHilltown = 0;
        for (int z = 0; z <= 70; z++) {
            for (int x = 1000; x <= 1080; x++) {
                for (int y = -64; y <= 319; y += y < 30 ? 1 : 50) {
                    boolean inS = s.contains(x, y, z), inF = f.contains(x, y, z);
                    assertFalse(inS && inF, "shared at " + x + "," + y + "," + z);
                    assertEquals(whole.contains(x, y, z), inS || inF, "nobody owns " + x + "," + y + "," + z);
                    if (inS) underHilltown++;
                }
            }
        }
        assertTrue(underHilltown > 20_000, "Underhill really does run under Hilltown (" + underHilltown + ")");
        assertFalse(Overlap.find(s, f, 5).any());
    }

    @Test
    void spansAgreeWithContains() {
        Volume v = new Volume(List.of(SampleCities.underhillStreets(), SampleCities.underhillUnderground()), List.of(Shape.cuboid(960, 0, 20, 985, 40, 40)));
        for (int z = v.minZ - 1; z <= v.maxZ + 1; z += 3) {
            for (int x = v.minX - 1; x <= v.maxX + 1; x += 3) {
                int[] runs = v.spans(x, z);
                for (int y = -64; y <= 60; y++) {
                    boolean in = false;
                    for (int i = 0; i < runs.length; i += 2) in |= y >= runs[i] && y <= runs[i + 1];
                    assertEquals(v.contains(x, y, z), in, x + "," + y + "," + z);
                }
            }
        }
    }

    @Test
    void theOutlineOnFileReachesEveryBlock() {
        for (List<Shape> parts : List.of(List.of(SampleCities.underhillStreets(), SampleCities.underhillUnderground()), List.of(SampleCities.ring()),
                List.of(Shape.cuboid(0, 0, 0, 16, 9, 32)), List.of(SampleCities.serpentine(), SampleCities.star()))) {
            Shape o = Volume.outline(parts);
            assertNull(o.problem());
            assertTrue(WgChunkCache.missed(o).stream().noneMatch(c -> parts.stream().anyMatch(p -> p.containsColumn(c.x(), c.z()))));
            for (Shape p : parts) {
                for (int z = p.minZ(); z <= p.maxZ(); z++) {
                    for (int x = p.minX(); x <= p.maxX(); x++) if (p.containsColumn(x, z)) assertTrue(o.containsColumn(x, z));
                }
            }
        }
    }

    // ---- handles ---------------------------------------------------------------------------------------

    @Test
    void cornersAreEasyToHitFromFarAway() {
        Shape s = SampleCities.hilltown();
        // 150 blocks off, aiming 3 blocks to the side of the corner
        Picking.Handle h = Picking.pick(s, to(1003.5, 100, -150, 1003.5, 60, 0.5), 384);
        assertEquals(Picking.Kind.VERTEX, h.kind());
        assertEquals(0, h.index());
        assertNotEquals(Picking.Kind.VERTEX, Picking.pick(s, to(1010, 100, -150, 1010, 60, 0.5), 384).kind());
        // close up, the same 3 blocks is clearly somewhere else
        Picking.Handle near = Picking.pick(s, to(1003.5, 62, -10, 1003.5, 60, 0.5), 384);
        assertEquals(Picking.Kind.SIDE, near.kind());
    }

    @Test
    void clickingABoxBorderTurnsItIntoAPolygonWithACornerThere() {
        Shape box = Shape.cuboid(0, 60, 0, 19, 69, 9);
        Picking.Handle h = Picking.pick(box, to(7.4, 80, -15, 7.4, 70, 0), 384); // the top line on the north side
        assertEquals(Picking.Kind.EDGE, h.kind());
        Shape p = box.insertCorner(h.index(), Picking.borderCol(box, h.point()));
        assertTrue(p.isPolygon());
        assertEquals(List.of(new Col(0, 0), new Col(7, 0), new Col(19, 0), new Col(19, 9), new Col(0, 9)), p.points());
        assertEquals(60, p.minY());
        assertEquals(69, p.maxY());
        h = Picking.pick(box, to(30, 80, 5.5, 20, 60, 5.5), 384); // the bottom line on the east side
        assertEquals(Picking.Kind.EDGE, h.kind());
        assertEquals(new Col(19, 5), Picking.borderCol(box, h.point()));
        assertEquals(Picking.Kind.FACE, Picking.pick(box, to(7.4, 72, -15, 7.4, 64, 0), 384).kind(), "faces still work");
        assertEquals(Shape.cuboid(0, 60, -4, 25, 69, 9), Edits.moveBoxCorner(box, 1, new Col(25, -4)));
    }

    @Test
    void polygonWallsPushLikeBoxFaces() {
        Shape s = SampleCities.hilltown();
        Picking.Handle h = Picking.pick(s, to(1100, 60, 20, 1080.5, 66, 20), 384);
        assertEquals(Picking.Kind.SIDE, h.kind());
        assertEquals(1, h.index());
        Shape out = Edits.pushWall(s, 1, 3);
        assertEquals(List.of(new Col(1000, 0), new Col(1083, 0), new Col(1083, 70), new Col(1000, 70)), out.points());
        assertEquals(s, Edits.pushWall(out, 1, -3));
        List<Footprint> n = List.of(new Footprint(Shape.cuboid(1090, -64, -10, 1120, 319, 90)));
        assertEquals(9, Snapper.snapWall(s, 1, 11, n, 3), "stops one block short of a neighbour");
        assertEquals(2, Snapper.snapWall(s, 1, 2, n, 3));
    }

    @Test
    void heightHandlesStayInViewInAVeryTallWorld() {
        Shape s = Shape.polygon(SampleCities.hilltown().points(), -2032, 2031);
        V3 eye = new V3(1040, 70, -60);
        double top = Picking.handleY(s, 0, true, eye), bottom = Picking.handleY(s, 0, false, eye);
        assertTrue(top > bottom && top < 120 && bottom > 20, bottom + ".." + top);
        Picking.Handle h = Picking.pickHeights(s, new Ray(eye, new V3(1000.5, bottom, 0.5).sub(eye)), 384);
        assertEquals(Picking.Kind.LOW, h.kind());
        assertEquals(0, h.index());
        // once the bottom is near, the handle sits right on it
        assertEquals(60, Picking.handleY(s.withY(60, 2031), 0, false, eye));
    }
}
