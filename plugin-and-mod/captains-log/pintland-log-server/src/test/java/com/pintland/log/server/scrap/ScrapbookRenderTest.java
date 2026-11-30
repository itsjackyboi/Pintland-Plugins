package com.pintland.log.server.scrap;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.log.common.Sketch;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.db.ScrapbookRepository;
import com.pintland.log.server.lore.ChartRenderer;
import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ScrapbookRenderTest {

    @Test
    void chartRendersAPngWithTheRoute() throws Exception {
        ChartRenderer.Cell[][] cells = new ChartRenderer.Cell[64][64];
        for (int z = 0; z < 64; z++) {
            for (int x = 0; x < 64; x++) {
                boolean water = x > 40;
                cells[z][x] = new ChartRenderer.Cell(water ? 0x4040FF : 0x7FB238, 64 + (x * z) % 7, water, true);
            }
        }
        var terrain = new ChartRenderer.Terrain(0, 0, 4, cells);
        var points = List.of(new ScrapbookRepository.Point("me", 1, "world", 10, 10),
                new ScrapbookRepository.Point("me", 2, "world", 100, 120), new ScrapbookRepository.Point("other", 1, "world", 50, 50));
        var stops = List.of(new ScrapbookRepository.Stop("Stank Tank", "stop", null, "world", 60, 60, 1),
                new ScrapbookRepository.Stop("fell here", "death", "me", "world", 100, 120, 2));
        byte[] png = ChartRenderer.render(terrain, points, stops, "me", "A Walk on Owe Block", "drawn in a test");
        var img = ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull(img);
        assertTrue(img.getWidth() >= 512 && img.getHeight() >= 512);
    }

    @Test
    void exportIsObsidianFriendly() throws Exception {
        var owner = LogRepository.Owner.player("a");
        long day = 1_763_000_000_000L;
        var log = new LogRepository.ItemView("1", owner, "log", "first-visit", day, 1L, "Mooringday", "world", 1.0, 2.0, 3.0,
                "aleforge", 1, null, "First sight of Aleforge.", false, "server", null);
        var page = new LogRepository.ItemView("2", owner, "journal", "journal-page", day + 1, 1L, "Mooringday", null, null, null,
                null, null, 1, null, "Dear diary", false, "a", "{\"title\":\"The barrel\"}");
        var quote = new LogRepository.ItemView("3", owner, "quotes", "quote", day + 2, 1L, "Mooringday", null, null, null, null,
                null, 1, null, "A barrel doesn't walk.", false, "server", "{\"who\":\"Old Mags\"}");
        Sketch s = new Sketch();
        s.strokes.add(new Sketch.Stroke("pen", Sketch.INKS[0], 3, new int[] {1, 1, 50, 50}));
        var sketch = new LogRepository.ItemView("4", owner, "sketches", "sketch", day + 3, 1L, "Mooringday", null, null, null,
                null, null, 1, null, null, false, "a", "{\"title\":\"Ship\",\"image\":true}");
        Map<String, byte[]> blobs = new LinkedHashMap<>();
        blobs.put("4|sketch-v1", s.encode());
        byte[] zip = ExportService.build("cap-log", "Captain", List.of(log, page, quote, sketch), blobs);
        List<String> names = ExportService.names(zip);
        assertTrue(names.stream().anyMatch(n -> n.startsWith("cap-log/Log/") && n.endsWith(".md")), names.toString());
        assertTrue(names.contains("cap-log/Journal/001 The barrel.md"), names.toString());
        assertTrue(names.contains("cap-log/Quotes.md"));
        assertTrue(names.stream().anyMatch(n -> n.startsWith("cap-log/Images/Ship-") && n.endsWith(".png")), names.toString());
        assertTrue(entry(zip, "cap-log/Sketches.md").contains("![["), "images are linked Obsidian-style");
        assertTrue(entry(zip, "cap-log/Journal/001 The barrel.md").startsWith("---" + "\n" + "date: "), "front matter");
    }

    @Test
    void latinNamesAreStable() {
        assertEquals(SpecimenNames.latin("zombie"), SpecimenNames.latin("zombie"));
        assertTrue(SpecimenNames.latin("cave_spider").startsWith("Cavespider"));
        assertEquals("Cave Spider", SpecimenNames.pretty("cave_spider"));
    }

    private static String entry(byte[] zip, String name) throws Exception {
        try (var in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (e.getName().equals(name)) {
                    return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
            }
        }
        return "";
    }
}
