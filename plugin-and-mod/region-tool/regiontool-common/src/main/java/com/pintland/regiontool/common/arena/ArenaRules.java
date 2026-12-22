package com.pintland.regiontool.common.arena;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.Shape;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** What a play area may be called and look like. The mod uses it for its hints, the plugin to check what it is sent. */
public final class ArenaRules {
    private ArenaRules() {}

    public static final int MAX_NAME = 40, MAX_ID = 40, MAX_PARTS = 64, MAX_CUTS = 256, MAX_GAMES = 200;
    /** Across, in blocks. Far beyond any town; it keeps a broken message from asking for an endless one. */
    public static final int MAX_ACROSS = 10_000;
    private static final int WORLD_EDGE = 30_000_000;

    /** A name as players may see it: one line, no colour codes or tags. Null when nothing is left. */
    public static String cleanName(String s) {
        if (s == null) return null;
        String t = s.replaceAll("\u00a7.?", "").replaceAll("[<>\\\\]", "").replaceAll("[\\p{C}\\s]+", " ").strip();
        if (t.codePointCount(0, t.length()) > MAX_NAME) t = t.substring(0, t.offsetByCodePoints(0, MAX_NAME)).strip();
        return t.isEmpty() ? null : t;
    }

    /** The start of an id made from a name: a-z, 0-9 and _ only. */
    public static String slug(String name) {
        String t = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replaceAll("['\u2019]", "").replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (t.length() > MAX_ID - 6) t = t.substring(0, MAX_ID - 6).replaceAll("_+$", "");
        return t.isEmpty() ? "arena" : t;
    }

    public static boolean isId(String id) {
        return id != null && id.matches("[a-z0-9_-]{1," + MAX_ID + "}");
    }

    public static boolean isGameId(String id) {
        return id != null && id.matches("[a-z0-9_-]{1,64}");
    }

    /** "harbour_town" becomes "Harbour Town". */
    public static String nameFromRegion(String regionId) {
        StringBuilder out = new StringBuilder();
        for (String w : regionId.split("[^\\p{L}\\p{N}']+")) {
            if (w.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        String name = cleanName(out.toString());
        return name == null ? "Play area" : name;
    }

    /** Why these shapes can't be kept, in plain words, or null when they can. */
    public static String problem(List<Shape> parts, List<Shape> cuts) {
        if (parts == null || parts.isEmpty()) return "it has no shape yet";
        if (parts.size() > MAX_PARTS) return "it has too many parts (the most is " + MAX_PARTS + ")";
        if (cuts != null && cuts.size() > MAX_CUTS) return "too much is cut out of it (the most is " + MAX_CUTS + " pieces)";
        for (List<Shape> list : List.of(parts, cuts == null ? List.<Shape>of() : cuts)) {
            for (Shape s : list) {
                if (s == null) return "one of its parts is missing";
                String p = s.problem();
                if (p != null) return p;
                if (s.minX() < -WORLD_EDGE || s.minZ() < -WORLD_EDGE || s.maxX() > WORLD_EDGE || s.maxZ() > WORLD_EDGE) return "it is outside the world";
            }
        }
        if (across(parts, true) > MAX_ACROSS || across(parts, false) > MAX_ACROSS) return "it is too big (the most is " + MAX_ACROSS + " blocks across)";
        return null;
    }

    /** Blocks from one end to the other, every part together. */
    public static int across(List<Shape> parts, boolean x) {
        return parts.stream().mapToInt(s -> x ? s.maxX() : s.maxZ()).max().orElse(-1) - parts.stream().mapToInt(s -> x ? s.minX() : s.minZ()).min().orElse(0) + 1;
    }

    public static boolean crosses(List<Shape> parts) {
        return parts.stream().anyMatch(s -> s.isPolygon() && PolygonMath.edgesCross(s.points()));
    }

    /** Too small for any game to do much with. */
    public static boolean tiny(List<Shape> parts) {
        return Math.min(across(parts, true), across(parts, false)) < 8 || parts.stream().mapToInt(Shape::height).max().orElse(0) < 3;
    }

    /** Whether every corner of {@code parts} lies within {@code of}, seen from above. */
    public static boolean inside(List<Shape> parts, List<Shape> of) {
        if (parts.isEmpty()) return false;
        for (Shape p : parts) {
            for (Col c : p.toPolygon().points()) {
                if (of.stream().noneMatch(o -> o.containsColumn(c.x(), c.z()))) return false;
            }
        }
        return true;
    }
}
