package com.pintland.regiontool.common.geom;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Ray hits, handle picking, face drags, moving, clamping, corner edits and undo. */
class EditingTest {

    static final int LO = -64, HI = 319;

    static Ray ray(double ox, double oy, double oz, double dx, double dy, double dz) {
        return new Ray(new V3(ox, oy, oz), new V3(dx, dy, dz));
    }

    // ---- rays and boxes -----------------------------------------------------------------------

    @Test
    void rayEntersTheFaceItHits() {
        Aabb box = Aabb.ofBlocks(0, 0, 0, 4, 4, 4); // spans 0..5
        Aabb.Hit h = box.intersect(ray(-10, 2.5, 2.5, 1, 0, 0), 100);
        assertEquals(Face.WEST, h.face());
        assertEquals(10, h.t(), 1e-9);
        assertEquals(Face.UP, box.intersect(ray(2.5, 20, 2.5, 0, -1, 0), 100).face());
        assertEquals(Face.SOUTH, box.intersect(ray(2.5, 2.5, 30, 0, 0, -1), 100).face());
    }

    @Test
    void fromInsideYouGrabTheWallYouLookAt() {
        Aabb box = Aabb.ofBlocks(0, 0, 0, 100, 50, 100);
        Aabb.Hit h = box.intersect(ray(50, 10, 50, 1, 0, 0), 500);
        assertEquals(Face.EAST, h.face());
        assertEquals(51, h.t(), 1e-9);
    }

    @Test
    void missesAndFarHitsReturnNothing() {
        Aabb box = Aabb.ofBlocks(0, 0, 0, 4, 4, 4);
        assertNull(box.intersect(ray(-10, 20, 2.5, 1, 0, 0), 100));   // passes above
        assertNull(box.intersect(ray(-10, 2.5, 2.5, -1, 0, 0), 100)); // points away
        assertNull(box.intersect(ray(-300, 2.5, 2.5, 1, 0, 0), 100)); // beyond reach
        assertNotNull(box.intersect(ray(-300, 2.5, 2.5, 1, 0, 0), 400)); // long reach, like Axiom
    }

    // ---- picking --------------------------------------------------------------------------------

    @Test
    void polygonHandles() {
        Shape s = BordersTest.poly(0, 0, 20, 0, 20, 20, 0, 20).withY(60, 80);
        // corner 1 is the block at (20, 0): its pillar covers x 20..21
        Picking.Handle h = Picking.pick(s, ray(20.5, 70, -30, 0, 0, 1), 200);
        assertEquals(Picking.Kind.VERTEX, h.kind());
        assertEquals(1, h.index());
        // halfway along edge 0 (between block centres 0.5 and 20.5): the "+" pillar
        h = Picking.pick(s, ray(10.5, 70, -30, 0, 0, 1), 200);
        assertEquals(Picking.Kind.EDGE, h.kind());
        assertEquals(0, h.index());
        // looking down onto the middle: the top
        h = Picking.pick(s, ray(5.5, 200, 7.5, 0, -1, 0), 300);
        assertEquals(Picking.Kind.TOP, h.kind());
        assertEquals(81, h.point().y(), 1e-9);
        // looking up from below: the bottom
        assertEquals(Picking.Kind.BOTTOM, Picking.pick(s, ray(5.5, 0, 7.5, 0, 1, 0), 300).kind());
        // nothing there
        assertNull(Picking.pick(s, ray(50.5, 70, -30, 0, 0, 1), 200));
    }

    @Test
    void openPolygonOnlyOffersCorners() {
        Shape s = BordersTest.poly(0, 0, 20, 0, 20, 20).withY(60, 80);
        assertNull(Picking.pickVertices(s.points(), 60, 80, ray(10.5, 70, -30, 0, 0, 1), 200));
        assertEquals(0, Picking.pickVertices(s.points(), 60, 80, ray(0.5, 70, -30, 0, 0, 1), 200).index());
    }

    // ---- dragging faces -------------------------------------------------------------------------

    @Test
    void draggingAFaceMovesOnlyThatFace() {
        Shape box = Shape.cuboid(0, 60, 0, 9, 69, 9); // east face at x = 10
        V3 grab = new V3(10, 65, 5);
        // eye to the south looking at x = 15.4 on the line through the grab point
        Ray r = ray(15.4, 65, 30, 0, 0, -1);
        Shape out = Edits.dragFace(box, Face.EAST, grab, r, LO, HI);
        assertEquals(Shape.cuboid(0, 60, 0, 14, 69, 9), out); // edge rounds to 15, last block 14
    }

    @Test
    void aFaceStopsAtTheOppositeFace() {
        Shape box = Shape.cuboid(0, 60, 0, 9, 69, 9);
        Shape out = Edits.dragFace(box, Face.EAST, new V3(10, 65, 5), ray(-40, 65, 30, 0, 0, -1), LO, HI);
        assertEquals(0, out.minX());
        assertEquals(0, out.maxX()); // one block thick, never inside out
        out = Edits.dragFace(box, Face.WEST, new V3(0, 65, 5), ray(80, 65, 30, 0, 0, -1), LO, HI);
        assertEquals(9, out.minX());
    }

    @Test
    void heightIsClampedToTheWorld() {
        Shape box = Shape.cuboid(0, 300, 0, 9, 310, 9);
        Shape out = Edits.dragFace(box, Face.UP, new V3(5, 311, 5), ray(5.5, 500, 40, 0, 0, -1), LO, HI);
        assertEquals(HI, out.maxY());
        out = Edits.nudgeFace(Shape.cuboid(0, -64, 0, 1, 0, 1), Face.DOWN, 1, LO, HI);
        assertEquals(LO, out.minY());
    }

    @Test
    void dragAlongTheLineOfSightDoesNothing() {
        Shape box = Shape.cuboid(0, 60, 0, 9, 69, 9);
        assertEquals(box, Edits.dragFace(box, Face.EAST, new V3(10, 65, 5), ray(40, 65, 5, -1, 0, 0), LO, HI));
    }

    @Test
    void polygonTopAndBottomDrag() {
        Shape s = BordersTest.poly(0, 0, 20, 0, 0, 20).withY(60, 80);
        Shape out = Edits.dragFace(s, Face.UP, new V3(3, 81, 3), ray(3, 100.2, 40, 0, 0, -1), LO, HI);
        assertEquals(99, out.maxY());
        assertEquals(60, out.minY());
        assertEquals(s.points(), out.points());
        assertEquals(s, Edits.setFace(s, Face.EAST, 40, LO, HI)); // polygon sides move by corners only
    }

    @Test
    void nudgeMovesAFaceOneBlock() {
        Shape box = Shape.cuboid(0, 60, 0, 9, 69, 9);
        assertEquals(10, Edits.nudgeFace(box, Face.EAST, 1, LO, HI).maxX());
        assertEquals(8, Edits.nudgeFace(box, Face.EAST, -1, LO, HI).maxX());
        assertEquals(-1, Edits.nudgeFace(box, Face.WEST, 1, LO, HI).minX());
        assertEquals(70, Edits.nudgeFace(box, Face.UP, 1, LO, HI).maxY());
    }

    // ---- moving the whole shape ---------------------------------------------------------------

    @Test
    void altDragMovesTheWholeShapeOverTheGround() {
        Shape s = BordersTest.poly(0, 0, 20, 0, 0, 20).withY(60, 80);
        V3 grab = new V3(5.5, 70, 5.5);
        // looking straight down at a point 7 east and 3 north of the grab
        Shape out = Edits.dragMove(s, Face.SOUTH, grab, ray(12.5, 90, 2.5, 0, -1, 0), 100, LO, HI);
        assertEquals(s.translate(7, 0, -3), out);
    }

    @Test
    void moveStopsWholeAtTheWorldEdge() {
        Shape s = Shape.cuboid(0, 300, 0, 4, 315, 4);
        Shape out = Edits.moveClamped(s, 0, 20, 0, LO, HI);
        assertEquals(304, out.minY());
        assertEquals(HI, out.maxY());
    }

    // ---- corners --------------------------------------------------------------------------------

    @Test
    void cornerEdits() {
        List<Col> pts = BordersTest.poly(0, 0, 10, 0, 10, 10, 0, 10).points();
        assertEquals(new Col(5, -3), Edits.insertAfter(pts, 0, new Col(5, -3)).get(1));
        assertEquals(5, Edits.insertAfter(pts, 3, new Col(-2, 5)).size());
        assertEquals(new Col(-2, 5), Edits.insertAfter(pts, 3, new Col(-2, 5)).get(4)); // closing edge
        assertEquals(3, Edits.removePoint(pts, 2).size());
        List<Col> tri = Edits.removePoint(pts, 2);
        assertSame(tri, Edits.removePoint(tri, 0)); // never fewer than 3
        assertEquals(new Col(12, 12), Edits.setPoint(pts, 2, new Col(12, 12)).get(2));
        assertEquals(new Col(7, 4), Edits.columnAt(ray(7.9, 100, 4.1, 0, -1, 0), 64, 200));
    }

    // ---- shapes and selections -----------------------------------------------------------------

    @Test
    void boxCornersAreTidiedAndConvert() {
        Shape box = Shape.cuboid(10, 80, -5, 2, 60, 7);
        assertEquals(List.of(new Col(2, -5), new Col(10, 7)), box.points());
        assertEquals(60, box.minY());
        assertEquals(9, box.width());
        assertEquals(21, box.height());
        assertEquals(13, box.depth());
        Shape p = box.toPolygon();
        assertTrue(p.isPolygon());
        assertEquals(4, p.points().size());
        assertEquals(box, p.toCuboid());
        assertEquals(PolygonMath.columns(box), PolygonMath.columns(p)); // same blocks either way
        for (int x = 0; x <= 12; x++) {
            for (int z = -7; z <= 9; z++) {
                assertEquals(box.containsColumn(x, z), p.containsColumn(x, z), x + "," + z);
            }
        }
    }

    @Test
    void badShapesAreExplained() {
        assertNull(Shape.cuboid(0, 0, 0, 1, 1, 1).problem());
        assertNotNull(new Shape("sphere", 0, 1, List.of(new Col(0, 0))).problem());
        assertNotNull(new Shape(Shape.POLYGON, 0, 1, List.of(new Col(0, 0), new Col(1, 1))).problem());
        assertNotNull(new Shape(Shape.CUBOID, 5, 1, List.of(new Col(0, 0), new Col(1, 1))).problem());
    }

    @Test
    void undoAndRedo() {
        History<String> h = new History<>(3);
        assertNull(h.undo("a"));
        h.record("a"); // a -> b
        h.record("b"); // b -> c
        assertEquals("b", h.undo("c"));
        assertEquals("a", h.undo("b"));
        assertNull(h.undo("a"));
        assertEquals("b", h.redo("a"));
        h.record("b"); // a new edit drops the redo list
        assertFalse(h.canRedo());
        h.record("x");
        h.record("y");
        h.record("z");
        int n = 0;
        String cur = "w";
        while ((cur = h.undo(cur)) != null) n++;
        assertEquals(3, n); // only the last 3 are kept
    }
}
