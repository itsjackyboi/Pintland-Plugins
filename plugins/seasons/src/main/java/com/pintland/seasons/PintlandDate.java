package com.pintland.seasons;

/**
 * A single resolved day on the Pintland calendar.
 *
 * <p>Calendar structure:
 * <pre>
 *   1 keg    = 9 days
 *   1 season = 13 kegs = 117 days
 *   1 year   = 3 seasons (351 days) + a 9-day Holiday Keg = 360 days
 *   1 cycle  = 5 years
 * </pre>
 *
 * <p>Because 360, 117 and 9 all divide evenly, the day-of-keg never drifts: day-of-year 1
 * is always Mooringday, and so is every ninth day after it, forever.
 */
public record PintlandDate(
        long absoluteDay,
        int year,
        int dayOfYear,
        int cycle,
        int yearOfCycle,
        Season season,
        int dayOfSeason,
        int kegOfSeason,
        int dayOfKeg,
        String kegDayName) {

    public static final int DAYS_PER_KEG = 9;
    public static final int KEGS_PER_SEASON = 13;
    public static final int DAYS_PER_SEASON = DAYS_PER_KEG * KEGS_PER_SEASON;   // 117
    public static final int SEASONS_PER_YEAR = 3;
    public static final int DAYS_PER_YEAR = 360;
    public static final int YEARS_PER_CYCLE = 5;

    /** Day-of-year on which the Holiday Keg begins: 3 x 117 = 351 season days, so it starts on 352. */
    public static final int HOLIDAY_KEG_FIRST_DAY = DAYS_PER_SEASON * SEASONS_PER_YEAR + 1;   // 352

    public static final String[] KEG_DAYS = {
            "Mooringday", "Brewsday", "Tidecall", "Grogsnap", "Beastwatch",
            "Lagerhorn", "Bloodwake", "Keeldrift", "Hangover"
    };

    /** Converts a (year, day-of-year) pair into a single zero-based day count from Year 1, Day 1. */
    public static long toAbsoluteDay(int year, int dayOfYear) {
        return (long) (year - 1) * DAYS_PER_YEAR + (dayOfYear - 1);
    }

    /** Expands a zero-based absolute day count into a full calendar date. */
    public static PintlandDate ofAbsoluteDay(long absoluteDay) {
        long year = Math.floorDiv(absoluteDay, DAYS_PER_YEAR) + 1;
        int dayOfYear = (int) Math.floorMod(absoluteDay, (long) DAYS_PER_YEAR) + 1;

        int cycle = (int) Math.floorDiv(year - 1, (long) YEARS_PER_CYCLE) + 1;
        int yearOfCycle = (int) Math.floorMod(year - 1, (long) YEARS_PER_CYCLE) + 1;

        // The day-of-keg is global: it never resets at a season boundary, because 117 % 9 == 0.
        int dayOfKeg = (dayOfYear - 1) % DAYS_PER_KEG + 1;
        String kegDayName = KEG_DAYS[dayOfKeg - 1];

        Season season;
        int dayOfSeason;
        if (dayOfYear < HOLIDAY_KEG_FIRST_DAY) {
            int seasonIndex = (dayOfYear - 1) / DAYS_PER_SEASON;      // 0, 1 or 2
            season = switch (seasonIndex) {
                case 0 -> Season.STORMTIDE;
                case 1 -> Season.GOLDSUN;
                default -> Season.VEILFROST;
            };
            dayOfSeason = dayOfYear - seasonIndex * DAYS_PER_SEASON;
        } else {
            season = Season.HOLIDAY_KEG;
            dayOfSeason = dayOfYear - HOLIDAY_KEG_FIRST_DAY + 1;      // 1..9
        }

        int kegOfSeason = (dayOfSeason - 1) / DAYS_PER_KEG + 1;

        return new PintlandDate(absoluteDay, (int) year, dayOfYear, cycle, yearOfCycle,
                season, dayOfSeason, kegOfSeason, dayOfKeg, kegDayName);
    }

    /** How many days remain in the current season (including today). */
    public int daysLeftInSeason() {
        int length = season == Season.HOLIDAY_KEG ? DAYS_PER_KEG : DAYS_PER_SEASON;
        return length - dayOfSeason + 1;
    }

    /**
     * The part of the date that follows the day name, e.g. {@code "in the 12th Keg of Goldsun"}.
     * Used as the subtitle on the join card, where the day name is the title above it.
     *
     * @param effective the season actually in force, which differs from this date's own season
     *                  only while an admin override is active
     */
    public String kegPhrase(Season effective) {
        if (effective == Season.HOLIDAY_KEG) {
            return "of the Holiday Keg";
        }
        return "in the " + ordinal(kegOfSeason) + " Keg of " + effective.displayName();
    }

    /** e.g. {@code "Mooringday in the 12th Keg of Goldsun, Cycle 94, Year 466"}. */
    public String format() {
        if (season == Season.HOLIDAY_KEG) {
            return kegDayName + " of the Holiday Keg, Cycle " + cycle + ", Year " + year;
        }
        return kegDayName + " in the " + ordinal(kegOfSeason) + " Keg of " + season.displayName()
                + ", Cycle " + cycle + ", Year " + year;
    }

    public static String ordinal(int n) {
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13) {
            return n + "th";
        }
        return switch (n % 10) {
            case 1 -> n + "st";
            case 2 -> n + "nd";
            case 3 -> n + "rd";
            default -> n + "th";
        };
    }
}
