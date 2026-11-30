package com.pintland.seasons;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagePoolTest {

    @Test
    @DisplayName("an empty pool picks nothing, so the vanilla message is left alone")
    void emptyPicksNull() {
        MessagePool pool = new MessagePool(List.of());
        assertTrue(pool.isEmpty());
        assertNull(pool.pick(new Random(1)));
    }

    @Test
    @DisplayName("blank lines are dropped rather than sent as empty chat messages")
    void blankLinesDropped() {
        MessagePool pool = new MessagePool(Arrays.asList("", "   ", null, "only"));
        assertEquals(1, pool.size());
        assertEquals("only", pool.pick(new Random(1)));
    }

    @Test
    @DisplayName("a single line is always picked, even though that repeats it")
    void singleLineRepeats() {
        MessagePool pool = new MessagePool(List.of("only"));
        Random random = new Random(1);
        for (int i = 0; i < 10; i++) {
            assertEquals("only", pool.pick(random));
        }
    }

    @Test
    @DisplayName("the same line never comes up twice in a row")
    void neverRepeatsBackToBack() {
        MessagePool pool = new MessagePool(List.of("a", "b", "c"));
        Random random = new Random(42);
        String previous = pool.pick(random);
        for (int i = 0; i < 10_000; i++) {
            String next = pool.pick(random);
            assertNotEquals(previous, next);
            previous = next;
        }
    }

    @Test
    @DisplayName("with two lines it alternates")
    void twoLinesAlternate() {
        MessagePool pool = new MessagePool(List.of("a", "b"));
        Random random = new Random(7);
        String first = pool.pick(random);
        for (int i = 0; i < 20; i++) {
            String next = pool.pick(random);
            assertNotEquals(first, next);
            first = next;
        }
    }

    @Test
    @DisplayName("every line gets used")
    void everyLineReachable() {
        List<String> lines = List.of("a", "b", "c", "d", "e");
        MessagePool pool = new MessagePool(lines);
        Random random = new Random(3);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            seen.add(pool.pick(random));
        }
        assertEquals(new HashSet<>(lines), seen);
    }
}
