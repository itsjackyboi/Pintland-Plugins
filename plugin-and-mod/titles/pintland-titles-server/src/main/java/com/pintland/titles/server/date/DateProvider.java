package com.pintland.titles.server.date;

/**
 * Where the Pintland date comes from. The plugin never does its own calendar maths.
 * The date line on a card is read live at show time.
 */
public interface DateProvider {

    /** @param absoluteDay Pintland day number, or null if unknown. @param text display form. */
    record PintlandStamp(Long absoluteDay, String text) {}

    PintlandStamp now();

    /** Short name for logs and /titles status. */
    String name();
}
