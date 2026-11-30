package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Renders every sketch look from real screenshots (tools/testserver/fixtures/looks-*.png and the
 * upload fixture) into contact sheets under mockups/looks/, so the looks can be judged by eye.
 * Also checks each look is deterministic and fully opaque.
 */
class LooksPreviewTest {

    @Test
    void contactSheets() throws Exception {
        Path fixtures = Path.of("../tools/testserver/fixtures");
        if (!Files.isDirectory(fixtures)) {
            return;
        }
        Path out = Path.of("../mockups/looks");
        Files.createDirectories(out);
        List<Path> inputs;
        try (Stream<Path> s = Files.list(fixtures)) {
            inputs = s.filter(p -> p.getFileName().toString().endsWith(".png")).sorted().toList();
        }
        for (Path in : inputs) {
            BufferedImage src = ImageIO.read(in.toFile());
            int sw = src.getWidth(), sh = src.getHeight();
            int[] px = src.getRGB(0, 0, sw, sh, null, 0, sw);
            int w = 360, h = (int) Math.round(360.0 * sh / sw);
            int cols = 3, rows = (Looks.IDS.length + 1 + cols - 1) / cols;
            BufferedImage sheet = new BufferedImage(cols * (w + 8) + 8, rows * (h + 8) + 8, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < sheet.getWidth() * sheet.getHeight(); i++) {
                sheet.setRGB(i % sheet.getWidth(), i / sheet.getWidth(), 0xFF5A3A24);
            }
            int[] original = Looks.resample(px, sw, sh, w, h);
            place(sheet, original, w, h, 0);
            for (int k = 0; k < Looks.IDS.length; k++) {
                String look = Looks.IDS[k];
                int[] a = Looks.apply(look, Looks.Params.defaults(look), px, sw, sh, w, h);
                for (int c : a) {
                    assertEquals(0xFF, c >>> 24, look + " must be opaque");
                }
                place(sheet, a, w, h, k + 1);
            }
            String name = in.getFileName().toString().replace(".png", "");
            StringBuilder sizes = new StringBuilder();
            for (int ow : new int[] {360, 480, 560}) {
                int oh = (int) Math.round((double) ow * sh / sw);
                for (String look : Looks.IDS) {
                    long t = System.nanoTime();
                    int[] big = Looks.apply(look, Looks.Params.defaults(look), px, sw, sh, ow, oh);
                    long ms = (System.nanoTime() - t) / 1_000_000;
                    sizes.append(ow).append(' ').append(look).append(' ').append(Png.encode(ow, oh, big).length / 1024).append(" KB ")
                            .append(ms).append(" ms").append(System.lineSeparator());
                }
            }
            Files.writeString(out.resolve(name + "-sizes.txt"), sizes.toString());
            ImageIO.write(sheet, "png", new File(out.toFile(), name + "-looks.png"));
        }
        int[] tiny = new int[64 * 48];
        java.util.Arrays.fill(tiny, 0xFF336699);
        for (String look : Looks.IDS) {
            assertArrayEquals(Looks.apply(look, Looks.Params.defaults(look), tiny, 64, 48, 32, 24),
                    Looks.apply(look, Looks.Params.defaults(look), tiny, 64, 48, 32, 24), look);
        }
    }

    private static void place(BufferedImage sheet, int[] img, int w, int h, int slot) {
        int cols = 3;
        int ox = 8 + (slot % cols) * (w + 8), oy = 8 + (slot / cols) * (h + 8);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                sheet.setRGB(ox + x, oy + y, img[y * w + x]);
            }
        }
    }
}
