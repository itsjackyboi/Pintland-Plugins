package com.pintland.log.server.date;

/**
 * Where the Pintland date comes from. The plugin never does its own calendar maths.
 * Every entry also stores the real-world timestamp, so a date can always be re-derived later.
 */
public interface DateProvider {

    /** @param absoluteDay Pintland day number, or null if unknown. @param text display form. */
    record PintlandStamp(Long absoluteDay, String text) {}

    PintlandStamp now();

    /** Short name for logs and /log status. */
    String name();
}
