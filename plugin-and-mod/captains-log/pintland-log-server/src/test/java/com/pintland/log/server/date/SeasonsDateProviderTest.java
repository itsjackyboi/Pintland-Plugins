package com.pintland.log.server.date;

import static org.junit.jupiter.api.Assertions.*;

import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

/** Uses stand-ins shaped like PintlandSeasons' real classes, so no Bukkit is needed. */
class SeasonsDateProviderTest {

    public record PintlandDate(long absoluteDay, int year) {
        public String format() {
            return "Mooringday in the 12th Keg of Goldsun, Cycle 94, Year " + year;
        }
    }

    public static class FakeSeasons {
        public PintlandDate currentDate() {
            return new PintlandDate(167_977L, 466);
        }
    }

    public static class BrokenSeasons {
        public PintlandDate currentDate() {
            throw new IllegalStateException("calendar not ready");
        }
    }

    @Test
    void readsDayAndTextByReflection() {
        DateProvider p = SeasonsDateProvider.tryCreate(new FakeSeasons(), Logger.getLogger("t"));
        assertNotNull(p);
        DateProvider.PintlandStamp s = p.now();
        assertEquals(167_977L, s.absoluteDay());
        assertEquals("Mooringday in the 12th Keg of Goldsun, Cycle 94, Year 466", s.text());
    }

    @Test
    void somethingElseIsNotMistakenForSeasons() {
        assertNull(SeasonsDateProvider.tryCreate(new Object(), Logger.getLogger("t")));
        assertNull(SeasonsDateProvider.tryCreate(null, Logger.getLogger("t")));
    }

    @Test
    void aFailingCalendarNeverStopsEntries() {
        DateProvider p = SeasonsDateProvider.tryCreate(new BrokenSeasons(), Logger.getLogger("t"));
        assertEquals("Unknown date", p.now().text());
        assertNull(p.now().absoluteDay());
    }
}
