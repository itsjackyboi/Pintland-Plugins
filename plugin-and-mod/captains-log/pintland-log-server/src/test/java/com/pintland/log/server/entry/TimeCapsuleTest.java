package com.pintland.log.server.entry;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A sealed page keeps its words hidden until its day, real or Pintland. */
class TimeCapsuleTest {

    @AfterEach
    void resetToday() {
        EntryService.Dto.today = Long.MIN_VALUE;
    }

    private static JsonObject sealedUntil(String key, long value) {
        JsonObject m = new JsonObject();
        m.addProperty("sealed", true);
        m.addProperty(key, value);
        return m;
    }

    @Test
    void unsealedPagesAreOpen() {
        assertFalse(EntryService.Dto.sealed(null));
        assertFalse(EntryService.Dto.sealed(new JsonObject()));
    }

    @Test
    void realDateOpensOnTheDay() {
        assertTrue(EntryService.Dto.sealed(sealedUntil("sealedUntil", System.currentTimeMillis() + 60_000)));
        assertFalse(EntryService.Dto.sealed(sealedUntil("sealedUntil", System.currentTimeMillis() - 1)));
    }

    @Test
    void pintlandDayOpensOnTheDay() {
        JsonObject m = sealedUntil("sealedUntilDay", 300);
        assertTrue(EntryService.Dto.sealed(m), "stays sealed while the calendar is unknown");
        EntryService.Dto.today = 299;
        assertTrue(EntryService.Dto.sealed(m));
        EntryService.Dto.today = 300;
        assertFalse(EntryService.Dto.sealed(m));
    }
}
