package com.pintland.econ.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Time as the economy sees it. Every NEW scheduler and daily limit (Tier 3b onward) asks this
 * instead of the system clock, so the Pintland calendar can replace real days later without
 * touching feature code. Existing wage/toll timers are left as they are.
 *
 * Times shown to players and staff are 12-hour with AM/PM.
 */
public interface CalendarClock {

    /** Epoch millis now. */
    long now();

    /** The "day" a timestamp falls in - the unit for daily limits and quotas. */
    long dayIndex(long ts);

    /** Epoch millis when that day starts. */
    long startOfDay(long dayIndex);

    /** e.g. "Oct 7, 10:30 PM". */
    String format(long ts);

    default long today() {
        return dayIndex(now());
    }

    /** Real-world time in the given zone (the server's zone by default). */
    static CalendarClock realTime(ZoneId zone) {
        return new RealTimeClock(zone, System::currentTimeMillis);
    }

    /** Real-world calendar, but with a controllable "now" (tests, simulations). */
    final class RealTimeClock implements CalendarClock {
        private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH);
        private final ZoneId zone;
        private final java.util.function.LongSupplier source;

        public RealTimeClock(ZoneId zone, java.util.function.LongSupplier source) {
            this.zone = zone;
            this.source = source;
        }

        @Override
        public long now() {
            return source.getAsLong();
        }

        @Override
        public long dayIndex(long ts) {
            return Instant.ofEpochMilli(ts).atZone(zone).toLocalDate().toEpochDay();
        }

        @Override
        public long startOfDay(long dayIndex) {
            return LocalDate.ofEpochDay(dayIndex).atStartOfDay(zone).toInstant().toEpochMilli();
        }

        @Override
        public String format(long ts) {
            return FMT.format(Instant.ofEpochMilli(ts).atZone(zone));
        }
    }
}
