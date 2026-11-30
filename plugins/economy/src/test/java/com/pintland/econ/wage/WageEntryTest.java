package com.pintland.econ.wage;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WageEntryTest {

    private static final long HOUR = 3_600_000L;
    private final WageEntry hourly = new WageEntry(12, Payer.town("providence"), "aleforge", 1000, 60);

    @Test
    void dueExactlyAtInterval() {
        assertFalse(hourly.isDue(0, HOUR - 1));
        assertTrue(hourly.isDue(0, HOUR));
    }

    @Test
    void longDowntimeIsStillJustOnePayout() {
        // 10 hours offline: due once; the scheduler then sets lastSettled = now, so it's not due again.
        long now = 10 * HOUR;
        assertTrue(hourly.isDue(0, now));
        assertFalse(hourly.isDue(now, now + 1));
    }

    @Test
    void payerParsing() {
        assertTrue(Payer.parse("town:Aleforge", null).isTown());
        assertEquals("aleforge", Payer.parse("town:Aleforge", null).townId());
        UUID id = UUID.fromString("3f2a7e0e-0000-0000-0000-000000000001");
        Payer alice = Payer.parse("player:" + id, "Alice");
        assertFalse(alice.isTown());
        assertEquals(id, alice.playerId());
        assertEquals("player:" + id, alice.serialize());
        assertNull(Payer.parse("player:not-a-uuid", "Alice"));
        assertNull(Payer.parse("garbage", null));
    }
}
