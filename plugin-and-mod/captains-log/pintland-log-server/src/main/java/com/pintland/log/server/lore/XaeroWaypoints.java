package com.pintland.log.server.lore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns a lore event's route into Xaero's Minimap waypoint shares, so players can retrace a
 * Concept on their own map.
 *
 * <p>Xaero's Minimap reads any chat line, system messages from the server included, that contains
 * {@code xaero-waypoint:} and replaces it with its own "shared a waypoint [Add]" prompt. The
 * layout below was read from Xaero's {@code WaypointSharingHandler} (Minimap 26.6.2 for 1.21.11):
 * <pre>xaero-waypoint:name:initials:x:y:z:color:rotate:yaw:destination</pre>
 * <ul>
 *   <li>{@code name}: a colon is written {@code ^col^}. Xaero also rewrites {@code -}, {@code _}
 *       and {@code *} in some versions, so names are kept to letters, digits, spaces and a few
 *       safe marks.</li>
 *   <li>{@code y}: {@code ~} means "no height". Routes are sampled in x and z only.</li>
 *   <li>{@code color}: 0 to 15, Minecraft's chat colours in order.</li>
 *   <li>{@code destination}: {@code Internal-<dimension>-waypoints}, with the dimension's
 *       directory name ({@code overworld}, {@code the_nether}, {@code the_end}). Xaero files a
 *       share for a dimension it doesn't know as "external", which still works.</li>
 * </ul>
 * Pure Java, no Bukkit, so the format is unit tested.
 */
public final class XaeroWaypoints {
    private XaeroWaypoints() {}

    public static final String PREFIX = "xaero-waypoint:";

    /** Chat colour indexes Xaero accepts. */
    public static final int DARK_GREEN = 2, DARK_RED = 4, GOLD = 6, DARK_GRAY = 8;

    /** Longest name we send. Xaero has no hard limit, but the prompt gets silly. */
    static final int MAX_NAME = 40;

    /** One waypoint to offer. {@code world} is the dimension key, e.g. {@code minecraft:overworld}. */
    public record Waypoint(String name, String initials, int x, int z, String dimension, int color) {}

    /** The share line Xaero recognises. */
    public static String share(Waypoint w) {
        return PREFIX + safeName(w.name()) + ":" + safeInitials(w.initials(), w.name()) + ":" + w.x() + ":~:" + w.z()
                + ":" + Math.floorMod(w.color(), 16) + ":false:0:Internal-" + dimension(w.dimension()) + "-waypoints";
    }

    /** Letters, digits, spaces and a few safe marks; colons become Xaero's {@code ^col^}. */
    static String safeName(String name) {
        String n = name == null ? "" : name.strip();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n.length() && out.length() < MAX_NAME; i++) {
            char c = n.charAt(i);
            if (c == ':') {
                out.append("^col^");
            } else if (Character.isLetterOrDigit(c) || c == ' ' || c == '\'' || c == ',' || c == '.' || c == '!' || c == '?') {
                out.append(c);
            } else if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                out.append(' '); // "Rum-Ridge" reads as "Rum Ridge"
            }
        }
        String s = out.toString().strip();
        return s.isEmpty() ? "Waypoint" : s;
    }

    /** One or two characters shown on the map marker. A stop number fits nicely. */
    static String safeInitials(String initials, String name) {
        String src = initials == null || initials.isBlank() ? safeName(name) : initials.strip();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < src.length() && out.length() < 2; i++) {
            char c = src.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                out.append(Character.toUpperCase(c));
            }
        }
        return out.length() == 0 ? "W" : out.toString();
    }

    /** {@code minecraft:the_nether} becomes {@code the_nether}; other namespaces keep a readable form. */
    static String dimension(String key) {
        if (key == null || key.isBlank()) {
            return "overworld";
        }
        String k = key.toLowerCase(Locale.ROOT);
        if (k.startsWith("minecraft:")) {
            k = k.substring("minecraft:".length());
        }
        return k.replaceAll("[^a-z0-9_$]", "\\$");
    }

    /**
     * The waypoints for one player: the event's named stops in order (numbered), then where the
     * player's own track started and ended, then where they fell. At most {@code limit}.
     */
    public static List<Waypoint> forPlayer(String eventTitle, List<NamedStop> stops, Track track, List<NamedStop> deaths, int limit) {
        List<Waypoint> out = new ArrayList<>();
        String title = eventTitle == null || eventTitle.isBlank() ? "Voyage" : eventTitle.strip();
        int n = 0;
        for (NamedStop s : stops) {
            n++;
            out.add(new Waypoint(title + ", " + s.label(), String.valueOf(n), s.x(), s.z(), s.dimension(), GOLD));
        }
        if (track != null) {
            out.add(new Waypoint(title + ", set out", "S", track.startX(), track.startZ(), track.startDimension(), DARK_GREEN));
            out.add(new Waypoint(title + ", journey's end", "E", track.endX(), track.endZ(), track.endDimension(), DARK_RED));
        }
        for (NamedStop d : deaths) {
            out.add(new Waypoint(title + ", " + d.label(), "X", d.x(), d.z(), d.dimension(), DARK_GRAY));
        }
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    public record NamedStop(String label, int x, int z, String dimension) {}

    public record Track(int startX, int startZ, String startDimension, int endX, int endZ, String endDimension) {}
}
