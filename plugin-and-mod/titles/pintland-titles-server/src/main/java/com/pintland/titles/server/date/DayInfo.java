package com.pintland.titles.server.date;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Today on the Pintland calendar, in parts, for the day card.
 *
 * @param day       the day's name, e.g. "Brewsday"
 * @param keg       the rest of the date as the Seasons plugin words it, e.g. "in the 10th Keg of Veilfrost"
 * @param season    the Seasons plugin's key for the season in force: stormtide, goldsun, veilfrost, holiday-keg
 * @param seasonName how the season is written, e.g. "Veilfrost"
 * @param dayOfKeg  1 to 9
 * @param daysLeft  days left in the season, today included
 */
public record DayInfo(String day, String keg, String season, String seasonName, int year, int cycle,
                      int dayOfKeg, int daysLeft) {

    /** Reads today from PintlandSeasons by reflection. Empty if it is missing or has changed shape. */
    public static Optional<DayInfo> fromSeasons(Object seasonsPlugin, Logger log) {
        if (seasonsPlugin == null) {
            return Optional.empty();
        }
        try {
            Object date = call(seasonsPlugin, "currentDate");
            Object season = call(seasonsPlugin, "currentSeason"); // differs from the date's own only under an admin override
            Method kegPhrase = null;
            for (Method m : date.getClass().getMethods()) {
                if (m.getName().equals("kegPhrase") && m.getParameterCount() == 1) kegPhrase = m;
            }
            if (kegPhrase == null) throw new NoSuchMethodException("PintlandDate.kegPhrase(Season)");
            return Optional.of(new DayInfo(
                    String.valueOf(call(date, "kegDayName")),
                    String.valueOf(kegPhrase.invoke(date, season)),
                    String.valueOf(call(season, "configKey")),
                    String.valueOf(call(season, "displayName")),
                    ((Number) call(date, "year")).intValue(),
                    ((Number) call(date, "cycle")).intValue(),
                    ((Number) call(date, "dayOfKeg")).intValue(),
                    ((Number) call(date, "daysLeftInSeason")).intValue()));
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warning("Could not read today's date from PintlandSeasons for the day card (" + e + ")");
            return Optional.empty();
        }
    }

    private static Object call(Object o, String method) throws ReflectiveOperationException {
        return o.getClass().getMethod(method).invoke(o);
    }
}
