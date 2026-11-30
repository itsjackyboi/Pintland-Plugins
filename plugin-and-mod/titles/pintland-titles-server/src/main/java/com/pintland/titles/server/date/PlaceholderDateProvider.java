package com.pintland.titles.server.date;

/** Used when PintlandSeasons is not installed: the fallback text from config.yml, or no date line. */
public final class PlaceholderDateProvider implements DateProvider {

    /** An empty date: cards leave the date line out. */
    static final PintlandStamp UNKNOWN = new PintlandStamp(null, "");

    private final PintlandStamp fallback;

    public PlaceholderDateProvider(String fallback) {
        this.fallback = new PintlandStamp(null, fallback == null ? "" : fallback.strip());
    }

    @Override
    public PintlandStamp now() {
        return fallback;
    }

    @Override
    public String name() {
        return "placeholder (PintlandSeasons not found)";
    }
}
