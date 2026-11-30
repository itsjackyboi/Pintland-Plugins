package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Layers, new tools, looks and photo styles: stored small, drawn the same every time. */
class SketchV2Test {

    private static int[] scene(int w, int h) {
        int[] img = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean sky = y < h / 2;
                img[y * w + x] = sky ? 0xFF6FA8DC : (x / 20 % 2 == 0 ? 0xFF3A7D2A : 0xFF7A5230);
            }
        }
        return img;
    }

    @Test
    void v2RoundTripKeepsLayersLabelsGuidesAndLook() throws Exception {
        Sketch s = Sketch.blank("page", 2);
        assertEquals(138, s.w);
        assertEquals(172, s.h);
        s.strokes.add(new Sketch.Stroke("wash", Palettes.DYES[3], 8, new int[] {10, 10, 60, 30}, 0, 255));
        s.strokes.add(new Sketch.Stroke("quill", Palettes.INKS[0], 3, new int[] {5, 5, 40, 40, 90, 50}, 2, 200));
        s.labels.add(new Sketch.Label(12, 80, "Rum Ridge", Palettes.INKS[2], 8));
        s.guides.add(new Sketch.Guide("minecraft:cod", 70, 90, 32));
        s.layerOpacity[0] = 60;
        s.layerVisible[2] = false;
        s.setSource(scene(640, 360), 640, 360);
        s.setLook("watercolor", Looks.Params.defaults("watercolor"));
        byte[] data = s.encode();
        assertTrue(data.length < Protocol.MAX_SKETCH_BYTES, "fits the upload limit: " + data.length);
        Sketch back = Sketch.decode(data);
        assertEquals(138, back.w);
        assertEquals(2, back.grain);
        assertEquals(0, back.strokes.get(0).layer());
        assertEquals(200, back.strokes.get(1).alpha());
        assertEquals("Rum Ridge", back.labels.get(0).text());
        assertEquals("minecraft:cod", back.guides.get(0).item());
        assertEquals(60, back.layerOpacity[0]);
        assertFalse(back.layerVisible[2]);
        assertEquals("watercolor", back.look);
        assertArrayEquals(s.raster(), back.raster(), "client and server draw identical pixels");
    }

    @Test
    void reRunningALookNeverTouchesStrokes() {
        Sketch s = Sketch.blank("small", 1);
        s.strokes.add(new Sketch.Stroke("pen", 0xFF112233, 3, new int[] {20, 20, 60, 20}));
        s.setSource(scene(320, 240), 320, 240);
        s.setLook("pencil", Looks.Params.defaults("pencil"));
        int[] a = s.raster();
        s.setLook("pen", Looks.Params.defaults("pen"));
        int[] b = s.raster();
        assertNotEquals(a[150 * s.w + 10], b[150 * s.w + 10], "the life layer changed");
        assertEquals(0xFF112233, b[20 * s.w + 40], "the ink line is still on top");
        assertEquals(1, s.strokes.size());
    }

    @Test
    void hiddenLayerIsHiddenNotDeleted() {
        Sketch s = Sketch.blank("small", 1);
        s.strokes.add(new Sketch.Stroke("pen", 0xFF112233, 3, new int[] {20, 20, 60, 20}, 2, 255));
        s.layerVisible[2] = false;
        assertEquals(0, s.raster()[20 * s.w + 40]);
        s.layerVisible[2] = true;
        assertEquals(0xFF112233, s.raster()[20 * s.w + 40]);
    }

    @Test
    void fillFloodsAnEnclosedShapeOnly() {
        Sketch s = Sketch.blank("small", 1);
        s.strokes.add(new Sketch.Stroke("rect", 0xFF000000, 1, new int[] {10, 10, 40, 40}));
        s.strokes.add(new Sketch.Stroke("fill", 0xFFB02E26, 1, new int[] {25, 25}));
        int[] px = s.raster();
        assertEquals(0xFFB02E26, px[25 * s.w + 25], "inside filled");
        assertEquals(0, px[60 * s.w + 60], "outside untouched");
    }

    @Test
    void everyToolDrawsWithoutError() {
        for (String tool : Sketch.TOOLS) {
            Sketch s = Sketch.blank("small", 1);
            s.strokes.add(new Sketch.Stroke("pen", 0xFF000000, 4, new int[] {30, 30, 90, 30}));
            s.strokes.add(new Sketch.Stroke(tool, 0xFF3C44AA, 6, new int[] {30, 28, 90, 60, 120, 80}));
            assertEquals(s.w * s.h, s.raster().length, tool);
        }
    }

    @Test
    void v1SketchesStillDecodeAndDrawTheSame() throws Exception {
        String v1 = "{\"w\":256,\"h\":192,\"lifeVisible\":true,\"strokes\":[{\"t\":\"pen\",\"c\":-15658735,\"s\":3,\"p\":[20,20,60,20]}]}";
        Sketch s = Sketch.decode(Envelope.deflate(v1.getBytes(StandardCharsets.UTF_8)));
        assertEquals(Sketch.W, s.w);
        assertEquals(1, s.strokes.get(0).layer());
        assertEquals(-15658735, s.raster()[20 * Sketch.W + 40]);
    }

    @Test
    void everyLookIsDeterministic() {
        int[] src = scene(200, 150);
        for (String look : Looks.IDS) {
            int[] a = Looks.apply(look, Looks.Params.defaults(look), src, 200, 150, 128, 96);
            int[] b = Looks.apply(look, Looks.Params.defaults(look), src, 200, 150, 128, 96);
            assertArrayEquals(a, b, look);
        }
        JsonObject j = new Looks.Params(3, 10, 20, 30, 40, 50, 60, 70).toJson();
        assertEquals(new Looks.Params(3, 10, 20, 30, 40, 50, 60, 70), Looks.Params.fromJson(j, "pencil"));
    }

    @Test
    void photoStylesFrameAndStayUnderTheSizeCap() {
        int[] src = scene(854, 480);
        for (String style : PhotoStyle.IDS) {
            for (String shape : PhotoStyle.SHAPES) {
                var r = PhotoStyle.render(style, PhotoStyle.Params.defaults(style), src, 854, 480, shape, 300);
                assertTrue(Math.max(r.w(), r.h()) <= 320, style + " " + shape + " " + r.w() + "x" + r.h());
                assertEquals(r.w() * r.h(), r.argb().length);
                var again = PhotoStyle.render(style, PhotoStyle.Params.defaults(style), src, 854, 480, shape, 300);
                assertArrayEquals(r.argb(), again.argb(), "deterministic " + style);
            }
        }
        var instant = PhotoStyle.render("instant", PhotoStyle.Params.defaults("instant"), src, 854, 480, "square", 200);
        assertEquals(0xFFF4F1EA, instant.argb()[(instant.h() - 5) * instant.w() + instant.w() / 2], "white strip at the bottom");
        var block = PhotoStyle.render("blockprint", PhotoStyle.Params.defaults("blockprint"), src, 854, 480, "4:3", 200);
        for (int c : block.argb()) {
            assertEquals(c, Palettes.nearest(c, Palettes.DYES), "only dye colours");
        }
        int[] wh = Png.dimensions(Png.encode(instant.w(), instant.h(), instant.argb()));
        assertArrayEquals(new int[] {instant.w(), instant.h()}, wh);
    }
}
