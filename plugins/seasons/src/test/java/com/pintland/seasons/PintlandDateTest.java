package com.pintland.seasons;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The calendar is the one part of this plugin that can be wrong silently — a drifting keg or an
 * off-by-one at a season boundary would look plausible in game for months. So it gets real tests.
 */
class PintlandDateTest {

    private static final LocalDate ANCHOR_REAL = LocalDate.of(2026, 8, 5);
    private static final long ANCHOR_ABS = PintlandDate.toAbsoluteDay(466, 217);

    /** Resolves the Pintland date for a real-world date, the way the plugin does at runtime. */
    private static PintlandDate onRealDate(String iso) {
        long delta = ChronoUnit.DAYS.between(ANCHOR_REAL, LocalDate.parse(iso));
        return PintlandDate.ofAbsoluteDay(ANCHOR_ABS + delta);
    }

    private static PintlandDate dayOfYear(int year, int dayOfYear) {
        return PintlandDate.ofAbsoluteDay(PintlandDate.toAbsoluteDay(year, dayOfYear));
    }

    @Nested
    @DisplayName("calendar structure")
    class Structure {

        @Test
        @DisplayName("13 kegs of 9 days make a 117-day season")
        void seasonLength() {
            assertEquals(117, PintlandDate.DAYS_PER_SEASON);
            assertEquals(117, PintlandDate.DAYS_PER_KEG * PintlandDate.KEGS_PER_SEASON);
        }

        @Test
        @DisplayName("3 seasons plus a 9-day Holiday Keg make a 360-day year")
        void yearLength() {
            assertEquals(351, PintlandDate.DAYS_PER_SEASON * PintlandDate.SEASONS_PER_YEAR);
            assertEquals(360, 351 + PintlandDate.DAYS_PER_KEG);
            assertEquals(360, PintlandDate.DAYS_PER_YEAR);
        }

        @Test
        @DisplayName("the Holiday Keg starts on day 352, leaving Veilfrost day 351")
        void holidayKegStart() {
            assertEquals(352, PintlandDate.HOLIDAY_KEG_FIRST_DAY);
            assertEquals(Season.VEILFROST, dayOfYear(466, 351).season());
            assertEquals(Season.HOLIDAY_KEG, dayOfYear(466, 352).season());
            assertEquals(9, dayOfYear(466, 360).dayOfSeason());
        }

        @Test
        @DisplayName("there are nine named days in a keg")
        void kegDays() {
            assertEquals(9, PintlandDate.KEG_DAYS.length);
            assertEquals("Mooringday", PintlandDate.KEG_DAYS[0]);
            assertEquals("Hangover", PintlandDate.KEG_DAYS[8]);
        }
    }

    @Nested
    @DisplayName("the anchor date")
    class Anchor {

        @Test
        @DisplayName("2026-08-05 is Mooringday in the 12th Keg of Goldsun, Cycle 94, Year 466")
        void anchorResolves() {
            PintlandDate date = onRealDate("2026-08-05");
            assertEquals("Mooringday in the 12th Keg of Goldsun, Cycle 94, Year 466", date.format());
        }

        @Test
        @DisplayName("the anchor's components are internally consistent")
        void anchorComponents() {
            PintlandDate date = onRealDate("2026-08-05");
            assertEquals(217, date.dayOfYear());
            assertEquals(466, date.year());
            assertEquals(Season.GOLDSUN, date.season());
            assertEquals(12, date.kegOfSeason());
            assertEquals("Mooringday", date.kegDayName());
            assertEquals(94, date.cycle());
            assertEquals(1, date.yearOfCycle());
        }

        @Test
        @DisplayName("day 217 is reachable two independent ways")
        void dayOfYearDerivation() {
            // Goldsun starts on 118; keg 12 begins 11 kegs into the season.
            assertEquals(217, 117 + (11 * 9) + 1);
            // And day 217 is independently a Mooringday, because (217-1) is divisible by 9.
            assertEquals(0, (217 - 1) % 9);
        }
    }

    @Nested
    @DisplayName("the nine days of the keg")
    class KegDays {

        @ParameterizedTest(name = "anchor +{0} days is {1}")
        @CsvSource({
                "0, Mooringday", "1, Brewsday", "2, Tidecall", "3, Grogsnap", "4, Beastwatch",
                "5, Lagerhorn", "6, Bloodwake", "7, Keeldrift", "8, Hangover", "9, Mooringday"
        })
        void namesRunInOrderAndWrap(int offset, String expected) {
            assertEquals(expected, onRealDate(ANCHOR_REAL.plusDays(offset).toString()).kegDayName());
        }

        @Test
        @DisplayName("the keg advances when the day names wrap")
        void kegRollsOver() {
            assertEquals(12, onRealDate("2026-08-13").kegOfSeason());   // Hangover, keg 12
            assertEquals(13, onRealDate("2026-08-14").kegOfSeason());   // Mooringday, keg 13
        }

        @Test
        @DisplayName("day-of-keg never drifts across a whole year, including season boundaries")
        void noDriftAcrossTheYear() {
            for (int doy = 1; doy <= PintlandDate.DAYS_PER_YEAR; doy++) {
                PintlandDate date = dayOfYear(466, doy);
                assertEquals(((doy - 1) % 9) + 1, date.dayOfKeg(),
                        "day-of-keg drifted at day-of-year " + doy);
                assertEquals(PintlandDate.KEG_DAYS[((doy - 1) % 9)], date.kegDayName());
            }
        }

        @Test
        @DisplayName("day-of-keg does not drift across a year boundary either")
        void noDriftAcrossYears() {
            PintlandDate lastDay = dayOfYear(466, 360);
            PintlandDate firstDay = dayOfYear(467, 1);
            assertEquals("Hangover", lastDay.kegDayName());
            assertEquals("Mooringday", firstDay.kegDayName());
            assertEquals(lastDay.absoluteDay() + 1, firstDay.absoluteDay());
        }
    }

    @Nested
    @DisplayName("season boundaries")
    class Boundaries {

        @ParameterizedTest(name = "day {0} falls in {1}")
        @CsvSource({
                "1, STORMTIDE", "117, STORMTIDE",
                "118, GOLDSUN", "234, GOLDSUN",
                "235, VEILFROST", "351, VEILFROST",
                "352, HOLIDAY_KEG", "360, HOLIDAY_KEG"
        })
        void seasonForDayOfYear(int doy, Season expected) {
            assertEquals(expected, dayOfYear(466, doy).season());
        }

        @Test
        @DisplayName("every day of the year produces a well-formed date")
        void allDaysWellFormed() {
            for (int doy = 1; doy <= PintlandDate.DAYS_PER_YEAR; doy++) {
                PintlandDate date = dayOfYear(466, doy);
                int seasonLength = date.season() == Season.HOLIDAY_KEG
                        ? PintlandDate.DAYS_PER_KEG
                        : PintlandDate.DAYS_PER_SEASON;

                assertTrue(date.dayOfSeason() >= 1 && date.dayOfSeason() <= seasonLength,
                        "dayOfSeason out of range at day " + doy);
                assertTrue(date.daysLeftInSeason() >= 1 && date.daysLeftInSeason() <= seasonLength,
                        "daysLeftInSeason out of range at day " + doy);
                if (date.season() != Season.HOLIDAY_KEG) {
                    assertTrue(date.kegOfSeason() >= 1 && date.kegOfSeason() <= PintlandDate.KEGS_PER_SEASON,
                            "kegOfSeason out of range at day " + doy);
                }
            }
        }

        @Test
        @DisplayName("days remaining counts down to 1 on the last day of a season")
        void daysLeft() {
            assertEquals(117, dayOfYear(466, 1).daysLeftInSeason());
            assertEquals(1, dayOfYear(466, 117).daysLeftInSeason());
            assertEquals(1, dayOfYear(466, 351).daysLeftInSeason());
            assertEquals(9, dayOfYear(466, 352).daysLeftInSeason());
            assertEquals(1, dayOfYear(466, 360).daysLeftInSeason());
        }
    }

    @Nested
    @DisplayName("cycles of five years")
    class Cycles {

        @ParameterizedTest(name = "year {0} is year {2} of cycle {1}")
        @CsvSource({
                "465, 93, 5",
                "466, 94, 1",
                "467, 94, 2",
                "470, 94, 5",
                "471, 95, 1"
        })
        void cycleForYear(int year, int expectedCycle, int expectedYearOfCycle) {
            PintlandDate date = dayOfYear(year, 1);
            assertEquals(expectedCycle, date.cycle());
            assertEquals(expectedYearOfCycle, date.yearOfCycle());
        }

        @Test
        @DisplayName("cycle 94 spans years 466-470, matching the anchor")
        void cycle94Span() {
            assertEquals(466, (94 - 1) * 5 + 1);
            assertEquals(94, dayOfYear(466, 1).cycle());
            assertEquals(94, dayOfYear(470, 360).cycle());
            assertEquals(95, dayOfYear(471, 1).cycle());
        }
    }

    @Nested
    @DisplayName("dates before the anchor")
    class BeforeAnchor {

        @Test
        @DisplayName("the day before the anchor is Hangover of keg 11")
        void dayBefore() {
            PintlandDate date = onRealDate("2026-08-04");
            assertEquals("Hangover", date.kegDayName());
            assertEquals(11, date.kegOfSeason());
            assertEquals(216, date.dayOfYear());
        }

        @Test
        @DisplayName("360 days earlier is the same Pintland date one year back")
        void oneYearBack() {
            assertEquals("Mooringday in the 12th Keg of Goldsun, Cycle 93, Year 465",
                    onRealDate(ANCHOR_REAL.minusDays(360).toString()).format());
        }

        @Test
        @DisplayName("negative absolute days still resolve without wrapping wrong")
        void negativeAbsoluteDays() {
            PintlandDate date = PintlandDate.ofAbsoluteDay(-1);
            assertEquals(0, date.year());
            assertEquals(360, date.dayOfYear());
            assertEquals(Season.HOLIDAY_KEG, date.season());
        }
    }

    @Nested
    @DisplayName("formatting")
    class Formatting {

        @Test
        @DisplayName("ordinals handle the 11/12/13 exceptions")
        void ordinals() {
            assertEquals("1st", PintlandDate.ordinal(1));
            assertEquals("2nd", PintlandDate.ordinal(2));
            assertEquals("3rd", PintlandDate.ordinal(3));
            assertEquals("4th", PintlandDate.ordinal(4));
            assertEquals("11th", PintlandDate.ordinal(11));
            assertEquals("12th", PintlandDate.ordinal(12));
            assertEquals("13th", PintlandDate.ordinal(13));
            assertEquals("21st", PintlandDate.ordinal(21));
        }

        @Test
        @DisplayName("the Holiday Keg has no keg number, since it is the keg")
        void holidayKegFormat() {
            assertEquals("Mooringday of the Holiday Keg, Cycle 94, Year 466",
                    dayOfYear(466, 352).format());
        }
    }

    @Nested
    @DisplayName("join title text")
    class JoinTitle {

        @Test
        @DisplayName("title and subtitle together read as the spoken date")
        void readsNaturally() {
            PintlandDate date = onRealDate("2026-08-05");
            assertEquals("Mooringday", date.kegDayName());
            assertEquals("in the 12th Keg of Goldsun", date.kegPhrase(Season.GOLDSUN));
            assertTrue(date.format().startsWith(date.kegDayName() + " " + date.kegPhrase(Season.GOLDSUN)));
        }

        @Test
        @DisplayName("the Holiday Keg reads 'of the Holiday Keg', with no keg number")
        void holidayKegPhrase() {
            assertEquals("of the Holiday Keg", dayOfYear(466, 352).kegPhrase(Season.HOLIDAY_KEG));
        }

        @ParameterizedTest(name = "keg {0} of Stormtide reads \"{1}\"")
        @CsvSource({
                "1,  in the 1st Keg of Stormtide",
                "2,  in the 2nd Keg of Stormtide",
                "3,  in the 3rd Keg of Stormtide",
                "11, in the 11th Keg of Stormtide",
                "13, in the 13th Keg of Stormtide"
        })
        void ordinalsInPhrase(int keg, String expected) {
            PintlandDate date = dayOfYear(466, (keg - 1) * 9 + 1);
            assertEquals(expected, date.kegPhrase(Season.STORMTIDE));
        }

        @Test
        @DisplayName("every day of the year produces a non-empty title and subtitle")
        void neverBlank() {
            for (int doy = 1; doy <= PintlandDate.DAYS_PER_YEAR; doy++) {
                PintlandDate date = dayOfYear(466, doy);
                assertTrue(date.kegDayName() != null && !date.kegDayName().isBlank(),
                        "blank title at day " + doy);
                String phrase = date.kegPhrase(date.season());
                assertTrue(phrase != null && !phrase.isBlank(), "blank subtitle at day " + doy);
            }
        }
    }
}
