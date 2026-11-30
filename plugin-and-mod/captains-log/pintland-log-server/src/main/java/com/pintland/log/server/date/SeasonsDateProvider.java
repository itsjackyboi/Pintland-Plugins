package com.pintland.log.server.date;

import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Reads the live date from the PintlandSeasons plugin by reflection, so this plugin has no
 * compile-time dependency on it. Calls {@code PintlandSeasonsPlugin#currentDate()}, which returns a
 * {@code PintlandDate} record, then reads {@code absoluteDay()} and {@code format()} from it.
 *
 * <p>If PintlandSeasons changes shape, this falls back to "Unknown date" and warns once,
 * instead of breaking entry writing.
 */
public final class SeasonsDateProvider implements DateProvider {

    private final Object seasonsPlugin;
    private final Method currentDate;
    private final Logger log;
    private boolean warned;

    private SeasonsDateProvider(Object seasonsPlugin, Method currentDate, Logger log) {
        this.seasonsPlugin = seasonsPlugin;
        this.currentDate = currentDate;
        this.log = log;
    }

    /** Returns null if the object does not look like PintlandSeasons. */
    public static SeasonsDateProvider tryCreate(Object seasonsPlugin, Logger log) {
        if (seasonsPlugin == null) {
            return null;
        }
        try {
            Method m = seasonsPlugin.getClass().getMethod("currentDate");
            return new SeasonsDateProvider(seasonsPlugin, m, log);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    @Override
    public PintlandStamp now() {
        try {
            Object date = currentDate.invoke(seasonsPlugin);
            Long day = null;
            try {
                Object d = date.getClass().getMethod("absoluteDay").invoke(date);
                if (d instanceof Number n) {
                    day = n.longValue();
                }
            } catch (NoSuchMethodException ignored) {
                // older or newer PintlandSeasons: the text is still useful
            }
            Object text = date.getClass().getMethod("format").invoke(date);
            return new PintlandStamp(day, String.valueOf(text));
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warned) {
                warned = true;
                log.warning("Could not read the date from PintlandSeasons (" + e + "). Entries will say \"Unknown date\".");
            }
            return PlaceholderDateProvider.UNKNOWN;
        }
    }

    @Override
    public String name() {
        return "PintlandSeasons";
    }
}
