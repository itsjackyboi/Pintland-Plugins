package com.pintland.regiontool.server.arenas;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.geom.SampleCities;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.server.arenas.ArenaBook.Entry;
import com.pintland.regiontool.server.arenas.ArenaBook.Refused;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArenaBookTest {
    private static final String W = "Pintland's Test Isle (World 1)-2";
    private static final List<Shape> BOX = List.of(Shape.cuboid(0, 0, 0, 30, 9, 30));

    @TempDir
    Path dir;
    Path file;
    ArenaBook book;

    @BeforeEach
    void open() {
        file = dir.resolve("arenas.json");
        book = again();
    }

    private ArenaBook again() {
        ArenaBook b = new ArenaBook(file);
        b.load();
        return b;
    }

    private static Entry want(String id, String name, String town, boolean full, List<String> games) {
        return new Entry(id, name, town, full, BOX, null, games, true);
    }

    @Test
    void everythingComesBackFromTheFile() throws Exception {
        Entry full = book.save(W, new Entry(null, "Hilltown", "Hilltown", true, List.of(SampleCities.hilltown()),
                List.of(SampleCities.underhillStreets(), SampleCities.underhillUnderground()), null, true));
        Entry small = book.save(W, new Entry(null, "Caf\u00e9 \"Noir\"", "hilltown", false, List.of(SampleCities.underhillUnderground()), null, List.of("b_game", "a_game", "b_game"), false));
        assertEquals("hilltown", full.id());
        assertEquals("cafe_noir", small.id());
        assertEquals("Hilltown", small.town(), "one spelling per town");
        assertEquals(List.of("a_game", "b_game"), small.games());
        ArenaBook b = again();
        assertNull(b.trouble());
        assertEquals(full, b.get(W, "hilltown"));
        assertEquals(small, b.get(W, "cafe_noir"));
        assertEquals(List.of("Hilltown"), b.towns(W));
        assertTrue(b.in("another world").isEmpty());
        String text = Files.readString(file);
        assertEquals(1, text.split("\"games\"", -1).length - 1, "no list of games means every game");
    }

    @Test
    void theIdStaysAndIsNeverUsedAgain() throws Exception {
        Entry a = book.save(W, want(null, "The Harbour", null, false, null));
        Entry b = book.save(W, want(a.id(), "The Docks", null, false, null));
        assertEquals("the_harbour", b.id());
        assertEquals("the_harbour_2", book.save(W, want(null, "The Harbour", null, false, null)).id());
        assertEquals("the_harbour_3", book.save("other", want(null, "The Harbour", null, false, null)).id(), "ids are for the whole server");
        book.delete(W, "the_harbour", 1);
        for (int i = 0; i < 60; i++) { // push it out of the deleted list too
            Entry e = book.save(W, want(null, "Filler " + i, null, false, null));
            book.delete(W, e.id(), i);
        }
        assertThrows(Refused.class, () -> book.restore(W, "the_harbour"));
        book = again();
        book.delete(W, "the_harbour_2", 1);
        assertEquals("the_harbour_4", book.save(W, want(null, "The Harbour", null, false, null)).id());
    }

    @Test
    void keepsShapeWhenOnlyTheRestIsSent() throws Exception {
        Entry a = book.save(W, new Entry(null, "A", null, false, List.of(SampleCities.hilltown()), BOX, null, true));
        Entry b = book.save(W, new Entry(a.id(), "B", null, false, null, null, List.of(), true));
        assertEquals(a.parts(), b.parts());
        assertEquals(a.cuts(), b.cuts());
        assertEquals(List.of(), b.games());
        assertEquals(List.of(), again().get(W, a.id()).games(), "nothing ticked is not the same as every game");
        Entry c = book.save(W, new Entry(a.id(), "B", null, false, BOX, null, null, true));
        assertNull(c.cuts());
        assertThrows(Refused.class, () -> book.save(W, new Entry(null, "New", null, false, null, null, null, true)));
    }

    @Test
    void refusesWhatIsWrongAndChangesNothing() throws Exception {
        book.save(W, want(null, "Hilltown", "Hilltown", true, null));
        String before = Files.readString(file);
        assertThrows(Refused.class, () -> book.save(W, want(null, " ", null, false, null)));
        assertThrows(Refused.class, () -> book.save(W, want(null, "HILLTOWN", null, false, null)), "same name");
        assertThrows(Refused.class, () -> book.save(W, want(null, "Other", "hilltown", true, null)), "one full area per town");
        assertThrows(Refused.class, () -> book.save(W, want("nope", "Other", null, false, null)));
        assertThrows(Refused.class, () -> book.save(W, want("../../x", "Other", null, false, null)));
        assertThrows(Refused.class, () -> book.save(W, want(null, "Other", null, false, List.of("Bad Id!"))));
        assertThrows(Refused.class, () -> book.save(W, new Entry(null, "Other", null, false, List.of(Shape.cuboid(0, 0, 0, 90_000, 1, 1)), null, null, true)));
        assertThrows(Refused.class, () -> book.delete(W, "nope", 1));
        assertThrows(Refused.class, () -> book.delete("other", "hilltown", 1));
        assertThrows(Refused.class, () -> book.enable(W, null, true));
        assertEquals(before, Files.readString(file));
    }

    @Test
    void copyDeleteRestoreAndSwitch() throws Exception {
        Entry a = book.save(W, want(null, "Hilltown", "Hilltown", true, List.of("a_game")));
        Entry c = book.duplicate(W, a.id());
        assertEquals("Hilltown copy", c.name());
        assertFalse(c.isFull());
        assertEquals(a.parts(), c.parts());
        assertEquals(a.games(), c.games());
        assertEquals("Hilltown copy 2", book.duplicate(W, a.id()).name());
        assertFalse(book.enable(W, a.id(), false).enabled());
        assertFalse(again().get(W, a.id()).enabled());
        book.delete(W, a.id(), 5);
        assertEquals(List.of(a.id()), again().deletedIn(W).stream().map(Entry::id).toList());
        assertTrue(book.deletedIn("other").isEmpty());
        book.save(W, want(null, "Hilltown", "Hilltown", true, null)); // its name and place were taken meanwhile
        Entry back = book.restore(W, a.id());
        assertEquals("hilltown", back.id());
        assertEquals("Hilltown 2", back.name());
        assertFalse(back.isFull());
        assertTrue(book.deletedIn(W).isEmpty());
        String longName = "L".repeat(40);
        Entry l = book.save(W, want(null, longName, null, false, null));
        String n1 = book.duplicate(W, l.id()).name(), n2 = book.duplicate(W, l.id()).name();
        assertTrue(n1.length() <= 40 && n2.length() <= 40 && !n1.equals(n2) && !n1.equals(longName));
    }

    @Test
    void aBrokenFileIsNeverWrittenOver() throws Exception {
        book.save(W, want(null, "One", null, false, null));
        book.save(W, want(null, "Two", null, false, null));
        assertTrue(Files.readString(dir.resolve("arenas.json.bak")).contains("\"One\""));
        assertFalse(Files.exists(dir.resolve("arenas.json.tmp")));
        String good = Files.readString(file);
        for (String bad : List.of("", "{", "[]", "null", "{\"format\":2,\"worlds\":{}}", good.replace("\"id\": \"one\"", "\"id\": \"ONE!\""), good.replace("\"id\": \"one\"", "\"id\": \"two\""))) {
            Files.writeString(file, bad);
            ArenaBook b = again();
            assertNotNull(b.trouble(), bad);
            assertThrows(Refused.class, () -> b.save(W, want(null, "Three", null, false, null)));
            assertEquals(bad, Files.readString(file));
        }
        Files.writeString(file, good.replace("\"id\": \"one\"", "\"id\": \"ONE!\""));
        assertEquals(1, again().in(W).size(), "the good ones still work");
        Files.writeString(file, good);
        assertNull(again().trouble());
    }

    @Test
    void whenTheDiskSaysNoNothingChanges() throws Exception {
        book.save(W, want(null, "One", null, false, null));
        Files.createDirectory(dir.resolve("arenas.json.tmp")); // the write fails
        assertThrows(Refused.class, () -> book.save(W, want(null, "Two", null, false, null)));
        assertEquals(1, book.in(W).size());
        assertEquals(1, again().in(W).size());
    }
}
