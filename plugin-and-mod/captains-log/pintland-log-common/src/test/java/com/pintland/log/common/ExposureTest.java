package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class ExposureTest {

    private static int[] scene(int w, int h, int max) {
        Random r = new Random(3);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int v = r.nextInt(max + 1);
            px[i] = 0xFF000000 | (v << 16) | (Math.min(255, v + 4) << 8) | Math.max(0, v - 3);
        }
        return px;
    }

    @Test
    void aNightFrameBecomesClearlyVisible() {
        int[] night = scene(80, 60, 30); // what Minecraft hands the camera at midnight
        assertTrue(Exposure.meanLuma(night) < 0.07);
        int[] shot = Exposure.apply(night, 80, 60, false);
        assertTrue(Exposure.meanLuma(shot) > 0.30, "bright enough to see: " + Exposure.meanLuma(shot));
        long blue = 0, red = 0;
        for (int c : shot) {
            blue += c & 255;
            red += (c >> 16) & 255;
        }
        assertTrue(blue > red, "still looks like night: a cool tint");
    }

    @Test
    void daylightIsLeftExactlyAlone() {
        int[] day = scene(40, 30, 255);
        assertArrayEquals(day, Exposure.apply(day, 40, 30, false));
    }

    @Test
    void theFlashLightsTheMiddleMoreThanTheEdges() {
        int w = 80, h = 60;
        int[] night = scene(w, h, 20);
        int[] shot = Exposure.apply(night, w, h, true);
        double mid = 0, edge = 0;
        int nm = 0, ne = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double l = (shot[y * w + x] >> 8 & 255);
                if (Math.abs(x - w / 2) < 8 && Math.abs(y - h * 0.55) < 6) {
                    mid += l;
                    nm++;
                } else if (x < 6 || x > w - 7) {
                    edge += l;
                    ne++;
                }
            }
        }
        assertTrue(mid / nm > 1.8 * (edge / ne), "flash pool " + mid / nm + " vs edges " + edge / ne);
    }
}
