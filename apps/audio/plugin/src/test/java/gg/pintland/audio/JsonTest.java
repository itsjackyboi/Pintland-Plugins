package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * This parser reads frames from anyone who can reach the control port, so the
 * cases that matter most are the malformed ones. Every test here asserts the
 * same contract: bad input yields null, and nothing escapes as an exception.
 */
class JsonTest {

    // ---- the two v1.0 defects ----------------------------------------------

    @Test
    @DisplayName("bad \\u escape returns null instead of throwing (v1.0 crashed the decoder thread)")
    void badUnicodeEscapeDoesNotThrow() {
        assertNull(Json.parse("{\"type\":\"\\uZZZZ\"}"));
        assertNull(Json.parse("{\"type\":\"\\u00\"}"));
        assertNull(Json.parse("{\"type\":\"\\u\"}"));
        assertNull(Json.parse("{\"type\":\"tail\\u"));
    }

    @Test
    @DisplayName("a key inside a string value is not mistaken for a real key")
    void keyInsideAStringValueIsNotReadable() {
        // v1.0's indexOf("\"connected\"") matched this and returned true.
        Map<String, Object> o = Json.parse("{\"name\":\"x\\\"connected\\\":true\",\"connected\":false}");
        assertNotNull(o);
        assertFalse(Json.bool(o, "connected", true));
        assertEquals("x\"connected\":true", Json.str(o, "name"));
    }

    // ---- bounds -------------------------------------------------------------

    @Test
    void oversizedInputIsRejected() {
        StringBuilder sb = new StringBuilder("{\"a\":\"");
        sb.append("x".repeat(Json.MAX_INPUT + 10));
        sb.append("\"}");
        assertNull(Json.parse(sb.toString()));
    }

    @Test
    @DisplayName("deep nesting is refused rather than exhausting the stack")
    void deeplyNestedInputIsRejected() {
        assertNull(Json.parse("{\"a\":" + "[".repeat(200) + "]".repeat(200) + "}"));
    }

    // ---- malformed ----------------------------------------------------------

    @Test
    void malformedInputReturnsNull() {
        assertNull(Json.parse(null));
        assertNull(Json.parse(""));
        assertNull(Json.parse("{"));
        assertNull(Json.parse("}"));
        assertNull(Json.parse("[1,2,3]"));            // not an object at top level
        assertNull(Json.parse("{\"a\":}"));
        assertNull(Json.parse("{\"a\" \"b\"}"));
        assertNull(Json.parse("{\"a\":1,}"));
        assertNull(Json.parse("{\"a\":tru}"));
        assertNull(Json.parse("{\"unterminated\":\"x}"));
        assertNull(Json.parse("not json at all"));
    }

    @Test
    @DisplayName("trailing content invalidates the whole frame, not just the tail")
    void trailingGarbageIsRejected() {
        assertNull(Json.parse("{\"a\":1} then some junk"));
    }

    // ---- round trips --------------------------------------------------------

    @Test
    void readsFlatValues() {
        Map<String, Object> o = Json.parse(
            "{\"s\":\"hi\",\"n\":42,\"f\":1.5,\"b\":true,\"z\":null}");
        assertNotNull(o);
        assertEquals("hi", Json.str(o, "s"));
        assertEquals(42, Json.intOf(o, "n", -1));
        assertEquals(1.5, Json.num(o, "f", -1), 1e-9);
        assertTrue(Json.bool(o, "b", false));
        assertNull(Json.str(o, "z"));
        assertEquals("fallback", Json.str(o, "missing") == null ? "fallback" : "?");
    }

    @Test
    void readsNestedObjectsAndArrays() {
        Map<String, Object> o = Json.parse(
            "{\"source\":{\"kind\":\"self-hosted\",\"tracks\":["
            + "{\"path\":\"a/one.mp3\",\"bytes\":10},{\"path\":\"a/two.mp3\",\"bytes\":20}]}}");
        assertNotNull(o);
        Map<String, Object> src = Json.obj(o, "source");
        assertEquals("self-hosted", Json.str(src, "kind"));
        List<Object> tracks = Json.arr(src, "tracks");
        assertEquals(2, tracks.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> t0 = (Map<String, Object>) tracks.get(0);
        assertEquals("a/one.mp3", Json.str(t0, "path"));
        assertEquals(10, Json.intOf(t0, "bytes", -1));
    }

    @Test
    void escapesRoundTrip() {
        String nasty = "quote\" back\\ nl\n tab\t ctrl\u0001 unicode\u00e9";
        Map<String, Object> o = Json.parse(Json.object("k", nasty));
        assertNotNull(o);
        assertEquals(nasty, Json.str(o, "k"));
    }

    @Test
    @DisplayName("writer emits nested structures, which v1.0's could not")
    void writesNestedStructures() {
        String s = Json.object(
            "type", "play_region",
            "seq", 42,
            "source", Map.of("kind", "self-hosted"),
            "list", List.of(1, 2, 3));
        Map<String, Object> o = Json.parse(s);
        assertNotNull(o);
        assertEquals("play_region", Json.str(o, "type"));
        assertEquals(42, Json.intOf(o, "seq", -1));
        assertEquals("self-hosted", Json.str(Json.obj(o, "source"), "kind"));
        assertEquals(3, Json.arr(o, "list").size());
    }

    @Test
    @DisplayName("whole numbers serialise without a trailing .0")
    void integersDoNotGainADecimalPoint() {
        assertTrue(Json.object("seq", 42).contains("\"seq\":42"));
        assertTrue(Json.object("v", 1.5).contains("\"v\":1.5"));
    }
}
