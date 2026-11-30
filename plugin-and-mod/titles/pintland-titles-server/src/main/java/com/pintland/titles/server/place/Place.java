package com.pintland.titles.server.place;

import com.google.gson.JsonObject;
import java.util.List;

/**
 * One place from places.json, exactly as the title card editor wrote it.
 *
 * @param kind      "town" (full card in its own look), "tavern" (the shared tavern look) or "poi" (the shared
 *                  point-of-interest template). Taverns and points of interest have one first-entry line (tagline)
 *                  and one re-entry line (the first of returnLines).
 * @param look      towns: which town look its decorations and motion come from
 * @param lettering towns: classic, carved, atlas, wordmark or plaque
 * @param font      towns: a key from looks/fonts.json
 * @param palette   towns: the colours, already resolved by the editor
 * @param sign      taverns: the emblem, shield colour and emblem colouring (null for other places)
 */
public record Place(String id, String kind, String name, String region, String tagline, List<String> rumors,
                    boolean showDate, boolean showRumor, List<String> returnLines,
                    String look, String lettering, String font, JsonObject palette, Tavern sign) {

    public boolean town() {
        return "town".equals(kind);
    }

    public boolean tavern() {
        return "tavern".equals(kind);
    }

    /** The shared look for every point of interest. */
    public record PoiTemplate(String backing, String font, JsonObject palette) {}

    /**
     * One tavern's own sign details.
     *
     * @param emblem a library emblem (tankard, lion, kraken...) or "custom" for one painted in the editor
     * @param field  the shield's colour (gules, azure, vert...)
     * @param tone   natural, gilded or silvered
     * @param art    the painted emblem: 256 characters, "." or a hex digit into the paint palette
     */
    public record Tavern(String emblem, String field, String tone, String art) {
        public static final Tavern DEFAULT = new Tavern("tankard", "gules", "gilded", null);
    }

    /** The shared look for every tavern, bar and inn. */
    public record TavernTemplate(String style, String font, JsonObject palette) {
        public static final TavernTemplate DEFAULT = new TavernTemplate("sign", "fellsc", new JsonObject());
    }

    /** How the day card looks (the editor's "Day card" entry). The words come from the calendar. */
    public record DaySettings(String style, String shape, String font, boolean showYear, boolean showDaysLeft) {
        public static final DaySettings DEFAULT = new DaySettings("dial", "swallowtail", "fellsc", true, true);
    }
}
