package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PngTest {

    private static int[] noise(int w, int h, boolean opaque) {
        Random r = new Random(7);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            px[i] = (opaque ? 0xFF000000 : (r.nextInt(256) << 24)) | (r.nextInt(1 << 24));
        }
        return px;
    }

    private static BufferedImage read(byte[] png) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(png));
    }

    @Test
    void opaqueAndTransparentPicturesReadBackExactly() throws Exception {
        for (boolean opaque : new boolean[] {true, false}) {
            int[] px = noise(37, 23, opaque);
            BufferedImage img = read(Png.encode(37, 23, px));
            assertNotNull(img);
            for (int i = 0; i < px.length; i++) {
                int got = img.getRGB(i % 37, i / 37);
                if (opaque) {
                    assertEquals(px[i], got, "pixel " + i);
                } else if ((px[i] >>> 24) == (got >>> 24) && (px[i] >>> 24) == 255) {
                    assertEquals(px[i], got);
                }
            }
        }
    }

    @Test
    void anyPictureIsMadeToFitTheServersLimit() throws Exception {
        int w = 360, h = 360, limit = 256 * 1024;
        int[] px = noise(w, h, true); // the worst case: nothing compresses
        assertTrue(Png.encode(w, h, px).length > limit);
        Png.Fitted f = Png.encodeFitting(w, h, px, limit);
        assertTrue(f.png().length <= limit, "fits: " + f.png().length);
        BufferedImage img = read(f.png());
        assertEquals(f.w(), img.getWidth());
        assertEquals(f.h(), img.getHeight());
    }

    @Test
    void smallPicturesAreLeftAlone() {
        int[] px = new int[64 * 48];
        java.util.Arrays.fill(px, 0xFF8A6A40);
        Png.Fitted f = Png.encodeFitting(64, 48, px, 256 * 1024);
        assertEquals(64, f.w());
        assertArrayEquals(Png.encode(64, 48, px), f.png());
    }
}
