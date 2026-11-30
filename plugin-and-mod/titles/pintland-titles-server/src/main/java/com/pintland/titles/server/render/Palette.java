package com.pintland.titles.server.render;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A colour set: fill (one colour, or top and bottom), shadow, tag, line, ink and any extras a look
 * uses (outline, rule, drip, edge, hi...). Missing colours read as null.
 */
public final class Palette {

    private final Map<String, String> colours = new LinkedHashMap<>();
    private final String[] gradient;

    public Palette(JsonObject o) {
        String[] g = null;
        if (o != null) {
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                JsonElement v = e.getValue();
                if (e.getKey().equals("fill") && v.isJsonArray() && v.getAsJsonArray().size() >= 2) {
                    g = new String[] {v.getAsJsonArray().get(0).getAsString(), v.getAsJsonArray().get(1).getAsString()};
                    colours.put("fill", g[0]);
                } else if (v.isJsonPrimitive() && v.getAsString().startsWith("#")) {
                    colours.put(e.getKey(), v.getAsString());
                }
            }
        }
        colours.putIfAbsent("fill", "#FFFFFF");
        colours.putIfAbsent("tag", "#EEEEEE");
        colours.putIfAbsent("line", "#CCCCCC");
        colours.putIfAbsent("ink", "#2A2A2A");
        gradient = g;
    }

    public String get(String k) {
        return colours.get(k);
    }

    /** The fill's top colour (or the fill itself). */
    public String fill0() {
        return colours.get("fill");
    }

    /** [top, bottom] when the fill is a gradient, else null. */
    public String[] gradient() {
        return gradient;
    }

    /** The first of these colours that is set, else {@code fallback}. */
    public String first(String a, String b, String fallback) {
        return colours.get(a) != null ? colours.get(a) : colours.get(b) != null ? colours.get(b) : fallback;
    }

    public Map<String, String> asMap() {
        return Collections.unmodifiableMap(colours);
    }

    /** Puts this palette's fill on a text style (as a gradient when it is one). */
    TextDraw.Style fillStyle(TextDraw.Style s) {
        if (gradient != null) {
            s.gradient = gradient;
        } else {
            s.fill = fill0();
        }
        s.pal = asMap();
        return s;
    }
}
