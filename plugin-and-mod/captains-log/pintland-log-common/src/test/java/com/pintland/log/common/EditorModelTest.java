package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The page editor's pure parts: rich text and boxes that make room for each other. */
class EditorModelTest {

    @Test
    void richTextRoundTripsAndKeepsPlainWords() {
        RichText r = RichText.of("Hello stormy sea");
        r.apply(6, 12, s -> s.withBold(true).withColor(0xFFB02E26));
        r.apply(13, 16, s -> s.withItalic(true).withSize(1.5f).withFont("kalam"));
        String json = r.toJson();
        assertTrue(RichText.isRich(json));
        RichText back = RichText.parse(json);
        assertEquals("Hello stormy sea", back.text());
        assertTrue(back.styleAt(7).bold());
        assertEquals(0xFFB02E26, back.styleAt(7).color());
        assertEquals(1.5f, back.styleAt(14).size());
        assertEquals("kalam", back.styleAt(14).font());
        assertFalse(back.styleAt(0).bold());
        assertEquals("Hello stormy sea", RichText.plain(json));
        assertEquals("Hello **stormy** *sea*", RichText.markdown(json));
        assertEquals("just text", RichText.plain("just text"), "plain bodies stay plain");
    }

    @Test
    void editingKeepsStylesWithTheirCharacters() {
        RichText r = RichText.of("abc");
        r.apply(1, 2, s -> s.withBold(true));
        r.insert(0, "XY", RichText.Style.PLAIN);
        assertTrue(r.styleAt(3).bold(), "the b moved along with its style");
        r.delete(0, 2);
        assertEquals("abc", r.text());
        assertTrue(r.all(1, 2, RichText.Style::bold));
        assertFalse(r.all(0, 3, RichText.Style::bold));
        assertEquals(3, r.runs().size());
    }

    @Test
    void brokenRichBodyStillShowsItsWords() {
        String broken = "{\"rich\":1,\"runs\":[{\"t\":";
        assertEquals(broken, RichText.parse(broken).text());
    }

    @Test
    void droppedBoxPushesOthersDownWithoutOverlap() {
        List<BoxLayout.Box> boxes = new ArrayList<>();
        boxes.add(new BoxLayout.Box(0, 0, 100, 30));
        boxes.add(new BoxLayout.Box(0, 34, 100, 30));
        boxes.add(new BoxLayout.Box(0, 68, 100, 30));
        boxes.add(new BoxLayout.Box(10, 20, 80, 40)); // dropped on top of the first two
        List<Integer> over = BoxLayout.resolve(boxes, 3, 138, 140, 2);
        for (int i = 0; i < boxes.size(); i++) {
            for (int j = i + 1; j < boxes.size(); j++) {
                assertFalse(boxes.get(i).overlaps(boxes.get(j), 0), boxes.get(i) + " overlaps " + boxes.get(j));
            }
        }
        assertEquals(20, boxes.get(3).y, "the dropped box stays where it was put");
        assertTrue(over.contains(2), "the last box was pushed past the bottom");
    }

    @Test
    void boxesStayInsideThePageWidthAndFreeSpotsAreFound() {
        List<BoxLayout.Box> boxes = new ArrayList<>();
        boxes.add(new BoxLayout.Box(120, 0, 60, 20));
        BoxLayout.resolve(boxes, 0, 138, 172, 2);
        assertEquals(78, boxes.get(0).x);
        assertEquals(22, BoxLayout.freeY(boxes, 0, 138, 30, 172, 2));
        assertEquals(-1, BoxLayout.freeY(boxes, 0, 138, 200, 172, 2));
    }
}
