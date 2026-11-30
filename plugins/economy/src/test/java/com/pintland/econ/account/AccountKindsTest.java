package com.pintland.econ.account;

import com.pintland.econ.time.CalendarClock;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountKindsTest {

    @Test
    void kindsByPrefix() {
        assertEquals(Kind.TOWN, AccountKinds.of("aleforge"));
        assertEquals(Kind.RESERVE, AccountKinds.of("reserve"));
        assertEquals(Kind.TILL, AccountKinds.of("till:aleforge_lane"));
        assertEquals(Kind.FX, AccountKinds.of("fx:roto_black"));
        assertEquals(Kind.BANK, AccountKinds.of("bank:goldcoral"));
        assertFalse(AccountKinds.isDbOnly("providence"));
        assertTrue(AccountKinds.isDbOnly("fx:shanty_booth"));
        assertEquals("fx:shanty_booth", AccountKinds.id(Kind.FX, "Shanty_Booth"));
        assertEquals("shanty_booth", AccountKinds.name("fx:shanty_booth"));
    }

    @Test
    void clockIsTwelveHourAndDaysFollowTheZone() {
        // 2026-10-07 22:30 UTC
        long ts = 1_791_412_200_000L;
        CalendarClock utc = new CalendarClock.RealTimeClock(ZoneId.of("UTC"), () -> ts);
        assertEquals("Oct 7, 10:30 PM", utc.format(ts));
        CalendarClock ny = new CalendarClock.RealTimeClock(ZoneId.of("America/New_York"), () -> ts);
        assertEquals("Oct 7, 6:30 PM", ny.format(ts));
        assertEquals(utc.dayIndex(ts), utc.today());
        long day = utc.dayIndex(ts);
        assertTrue(utc.startOfDay(day) <= ts && ts < utc.startOfDay(day + 1));
    }
}
