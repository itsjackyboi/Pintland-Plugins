package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SketchTest {

    @Test
    void strokesAndLifeLayerRoundTrip() throws Exception {
        Sketch s = new Sketch();
        s.strokes.add(new Sketch.Stroke("pen", Sketch.INKS[2], 3, new int[] {10, 10, 100, 60, 120, 80}));
        s.strokes.add(new Sketch.Stroke("charcoal", Sketch.INKS[0], 6, new int[] {50, 50}));
        s.life = new byte[Sketch.W * Sketch.H];
        s.life[5000] = (byte) 200;
        s.lifeVisible = false;
        byte[] data = s.encode();
        assertTrue(data.length < 4000, "a few strokes should be tiny: " + data.length);
        Sketch back = Sketch.decode(data);
        assertEquals(2, back.strokes.size());
        assertArrayEquals(new int[] {10, 10, 100, 60, 120, 80}, back.strokes.get(0).points());
        assertEquals((byte) 200, back.life[5000]);
        assertFalse(back.lifeVisible);
    }

    @Test
    void penPaintsAndEraserClears() {
        Sketch s = new Sketch();
        s.strokes.add(new Sketch.Stroke("pen", 0xFF112233, 3, new int[] {20, 20, 60, 20}));
        assertEquals(0xFF112233, s.raster()[20 * Sketch.W + 40]);
        s.strokes.add(new Sketch.Stroke("eraser", 0, 5, new int[] {40, 20}));
        assertEquals(0, s.raster()[20 * Sketch.W + 40], "rubbed out");
        assertEquals(0xFF112233, s.raster()[20 * Sketch.W + 25], "the rest of the line stays");
    }

    @Test
    void eraserNeverTouchesTheLifeLayer() {
        Sketch s = new Sketch();
        s.life = new byte[Sketch.W * Sketch.H];
        s.life[30 * Sketch.W + 30] = (byte) 255;
        s.strokes.add(new Sketch.Stroke("eraser", 0, 9, new int[] {30, 30}));
        assertNotEquals(0, s.raster()[30 * Sketch.W + 30]);
        s.lifeVisible = false;
        assertEquals(0, s.raster()[30 * Sketch.W + 30], "hidden, not deleted");
        assertNotNull(s.life);
    }

    @Test
    void lifeFromPixelsFindsEdges() {
        int w = 512, h = 384;
        int[] img = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img[y * w + x] = x < w / 2 ? 0xFF000000 : 0xFFFFFFFF; // one hard vertical edge
            }
        }
        byte[] life = Sketch.lifeFromPixels(img, w, h);
        int edge = life[100 * Sketch.W + Sketch.W / 2] & 0xFF;
        int flatBright = life[100 * Sketch.W + Sketch.W - 10] & 0xFF;
        assertTrue(edge > 200, "edge should be dark: " + edge);
        assertEquals(0, flatBright, "plain bright area stays empty");
    }

    @Test
    void garbageIsNotASketch() {
        assertThrows(ProtocolException.class, () -> Sketch.decode(new byte[] {1, 2, 3}));
    }
}
