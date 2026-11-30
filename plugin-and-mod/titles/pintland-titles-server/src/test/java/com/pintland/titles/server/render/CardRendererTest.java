package com.pintland.titles.server.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pintland.titles.server.place.Place;
import com.pintland.titles.server.place.PlaceRegistry;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Draws every place in the shipped places.json, first visit and return visit, and checks the
 * layers are sane. The full cards are also written to build/cards/ so they can be compared with
 * the editor by eye (tools/mockup/sheet_from_cards.py puts them on the screenshots).
 */
class CardRendererTest {

    static final String DATE = "Mooringday, 10th Keg of Veilfrost, Year 466";
    static LookLibrary lib;
    static PlaceRegistry places;

    @BeforeAll
    static void load() throws Exception {
        Path tmp = Files.createTempDirectory("titles-looks");
        Path art = Path.of("../pintland-titles/src/main/resources/assets/pintland_titles");
        copy(Path.of("../shared/looks"), tmp.resolve("looks"));
        copy(art.resolve("font"), tmp.resolve("fonts"));
        copy(art.resolve("textures/card"), tmp.resolve("textures"));
        lib = LookLibrary.load(null, tmp);
        places = PlaceRegistry.load(Path.of("src/main/resources/places.json"));
    }

    static void copy(Path from, Path to) throws IOException {
        Files.createDirectories(to);
        try (Stream<Path> s = Files.list(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Files.copy(p, to.resolve(p.getFileName()));
            }
        }
    }

    @Test
    void lookLibraryLoadsCleanly() {
        assertTrue(lib.problems().isEmpty(), "problems: " + lib.problems());
        assertTrue(lib.towns().containsKey("aleforge"));
        assertNotNull(lib.texture("scroll_paper"));
    }

    @Test
    void everyPlaceDrawsBothCards() throws IOException {
        CardRenderer r = new CardRenderer(lib, places.poiTemplate(), places.tavernTemplate());
        Path out = Path.of("build/cards");
        Files.createDirectories(out);
        for (Place p : places.places().values()) {
            List<String> lines = new ArrayList<>();
            if (p.town() && p.showDate()) lines.add(DATE);
            if (p.town() && p.showRumor() && !p.rumors().isEmpty()) lines.add(p.rumors().get(0));
            CardRenderer.Card first = r.first(p, lines);
            assertTrue(first.layers().stream().anyMatch(l -> l.role().equals("name")), p.id() + " has no name layer");
            for (CardRenderer.Layer l : first.layers()) {
                assertTrue(l.x() >= -20 && l.y() >= -20 && l.x() + l.w() <= CardRenderer.GW + 20 && l.y() + l.h() <= CardRenderer.GH + 20,
                        p.id() + " " + l.role() + " is off the canvas");
            }
            assertFalse(first.effect().isBlank());
            ImageIO.write(flatten(first), "png", out.resolve(p.id() + "-first.png").toFile());

            String line = p.returnLines().isEmpty() ? "" : p.returnLines().get(0);
            CardRenderer.Card ret = r.ret(p, line);
            if (p.tavern()) {
                assertTrue(ret.layers().stream().anyMatch(l -> l.role().equals("name")), p.id() + " re-entry has no name");
                assertTrue(ret.card().x() < 40, p.id() + " re-entry sign should sit top left");
            } else {
                assertEquals(2, ret.layers().size());
            }
            ImageIO.write(flatten(ret), "png", out.resolve(p.id() + "-return.png").toFile());
        }
    }

    @Test
    void dayCardDrawsInEveryStyleAndSeason() throws IOException {
        CardRenderer r = new CardRenderer(lib, places.poiTemplate(), places.tavernTemplate());
        Path out = Path.of("build/cards");
        Files.createDirectories(out);
        com.pintland.titles.server.date.DayInfo[] days = {
                new com.pintland.titles.server.date.DayInfo("Tidecall", "in the 4th Keg of Stormtide", "stormtide", "Stormtide", 466, 94, 3, 83),
                new com.pintland.titles.server.date.DayInfo("Brewsday", "in the 10th Keg of Veilfrost", "veilfrost", "Veilfrost", 466, 94, 2, 34),
                new com.pintland.titles.server.date.DayInfo("Grogsnap", "of the Holiday Keg", "holiday-keg", "Holiday Keg", 466, 94, 4, 6)};
        for (String style : List.of("banner", "almanac", "dial", "slate")) {
            for (com.pintland.titles.server.date.DayInfo d : days) {
                Place.DaySettings s = new Place.DaySettings(style, "swallowtail", "cinzel", true, style.equals("slate"));
                CardRenderer.Card c = r.day(d, s);
                assertEquals("day", c.kind());
                assertEquals(List.of("under", "name", "tag"), c.layers().stream().map(CardRenderer.Layer::role).limit(3).toList());
                ImageIO.write(flatten(c), "png", out.resolve("day-" + style + "-" + d.season() + ".png").toFile());
            }
        }
        for (com.pintland.titles.server.date.DayInfo d : days) { // the look picked in the editor, as shipped in places.json
            ImageIO.write(flatten(r.day(d, places.day())), "png", out.resolve("day-shipped-" + d.season() + ".png").toFile());
        }
        for (String shape : List.of("point", "straight")) {
            CardRenderer.Card c = r.day(days[0], new Place.DaySettings("banner", shape, "fellsc", true, true));
            ImageIO.write(flatten(c), "png", out.resolve("day-banner-" + shape + ".png").toFile());
        }
    }

    @Test
    void tavernDrawsInEveryStyle() throws IOException {
        Path out = Path.of("build/cards");
        Files.createDirectories(out);
        Place tav = places.places().values().stream().filter(Place::tavern).findFirst().orElseThrow();
        Place sample = new Place(tav.id(), "tavern", tav.name(), tav.region(), "Sample first entry line", List.of(), false, false,
                List.of("Sample re-entry line"), null, null, null, new com.google.gson.JsonObject(), new Place.Tavern("lion", "gules", "gilded", null));
        for (String style : List.of("heraldic", "sign", "front", "chalkboard", "barrel")) {
            CardRenderer r = new CardRenderer(lib, places.poiTemplate(), new Place.TavernTemplate(style, "fellsc", places.tavernTemplate().palette()));
            CardRenderer.Card first = r.first(sample, List.of()), ret = r.ret(sample, "");
            assertEquals(switch (style) { case "heraldic", "sign" -> "swing"; case "front" -> "unfurl"; case "chalkboard" -> "ink"; default -> "carve"; }, first.effect());
            assertEquals(style.equals("heraldic") || style.equals("sign"), first.layers().stream().anyMatch(l -> l.role().equals("fixed")), "only hanging signs have a fixed bracket");
            assertTrue(ret.layers().stream().anyMatch(l -> l.role().equals("fixed")), "the re-entry sign hangs from a bracket");
            ImageIO.write(flatten(first), "png", out.resolve("tavern-" + style + ".png").toFile());
            ImageIO.write(flatten(ret), "png", out.resolve("tavern-" + style + "-return.png").toFile());
        }
    }

    @Test
    void paintedEmblemAndTonesDraw() throws IOException {
        Place tav = places.places().values().stream().filter(Place::tavern).findFirst().orElseThrow();
        Files.createDirectories(Path.of("build/cards"));
        String art = ".".repeat(5 * 16) + ("....55555555....").repeat(6) + ".".repeat(5 * 16);
        CardRenderer r = new CardRenderer(lib, places.poiTemplate(), new Place.TavernTemplate("heraldic", "fellsc", places.tavernTemplate().palette()));
        for (String tone : List.of("natural", "gilded", "silvered")) {
            Place p = new Place(tav.id(), "tavern", tav.name(), tav.region(), "", List.of(), false, false, List.of(), null, null, null,
                    new com.google.gson.JsonObject(), new Place.Tavern("custom", "azure", tone, art));
            ImageIO.write(flatten(r.ret(p, "")), "png", Path.of("build/cards").resolve("tavern-painted-" + tone + ".png").toFile());
        }
    }

    @Test
    void sameInputGivesTheSameImages() {
        CardRenderer r = new CardRenderer(lib, places.poiTemplate(), places.tavernTemplate());
        Place p = places.places().get("owe_block");
        List<String> lines = List.of(DATE);
        assertEquals(r.first(p, lines).layers().stream().map(CardRenderer.Layer::sha1).toList(),
                r.first(p, lines).layers().stream().map(CardRenderer.Layer::sha1).toList(),
                "cards must be deterministic, or clients would re-download them every time");
    }

    static BufferedImage flatten(CardRenderer.Card c) throws IOException {
        BufferedImage out = new BufferedImage(CardRenderer.GW, CardRenderer.GH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        for (CardRenderer.Layer l : c.layers()) {
            g.drawImage(ImageIO.read(new ByteArrayInputStream(l.png())), l.x(), l.y(), null);
        }
        g.dispose();
        return out;
    }
}
