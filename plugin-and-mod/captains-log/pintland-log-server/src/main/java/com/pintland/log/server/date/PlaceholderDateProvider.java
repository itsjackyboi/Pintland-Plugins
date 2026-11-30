package com.pintland.log.server.date;

/** Used when PintlandSeasons is not installed. */
public final class PlaceholderDateProvider implements DateProvider {

    static final PintlandStamp UNKNOWN = new PintlandStamp(null, "Unknown date");

    @Override
    public PintlandStamp now() {
        return UNKNOWN;
    }

    @Override
    public String name() {
        return "placeholder (PintlandSeasons not found)";
    }
}
