package com.pintland.log.common;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Players can rewrite the wording of their own automatic entries. This keeps that safe: only the
 * placeholders an event really fills are kept, formatting codes and control characters are
 * stripped, and lines are capped. The client uses it to show what will happen; the server uses
 * it again before it trusts anything.
 */
public final class Wording {
    private Wording() {}

    private static final Pattern VAR = Pattern.compile("\\{([a-z_\\-]+)}");
    /** Every event fills these. */
    public static final Set<String> BASE = Set.of("player", "location", "date");
    private static final Map<String, Set<String>> EXTRA = Map.ofEntries(
            Map.entry("death", Set.of("cause", "killer")),
            Map.entry("notable-item", Set.of("item")),
            Map.entry("duckets-in", Set.of("amount")),
            Map.entry("duckets-out", Set.of("amount")),
            Map.entry("npc-met", Set.of("npc")),
            Map.entry("gm", Set.of("text", "from")),
            Map.entry("received-note", Set.of("from")),
            Map.entry("specimen-fauna", Set.of("name", "latin")),
            Map.entry("specimen-flora", Set.of("name", "latin")),
            Map.entry("photo-note", Set.of("animal", "tree", "plant", "biome", "time", "weather")));
    /** What a custom event's trigger adds, by trigger type. */
    private static final Map<String, String> TRIGGER_VAR = Map.of("advancement", "advancement", "biome", "biome",
            "kill", "mob", "craft", "item", "fish", "item", "region", "location", "command", "text");

    public static final int MAX_LINES = 12;
    private static final char SECTION = (char) 0xA7, EM_DASH = (char) 0x2014, EN_DASH = (char) 0x2013;

    /** The placeholders an event type fills. {@code customTrigger} is null for built-in types. */
    public static Set<String> allowed(String type, String customTrigger) {
        Set<String> out = new LinkedHashSet<>(BASE);
        out.addAll(EXTRA.getOrDefault(type, Set.of()));
        if (customTrigger != null && TRIGGER_VAR.containsKey(customTrigger)) {
            out.add(TRIGGER_VAR.get(customTrigger));
        }
        return out;
    }

    /**
     * One line made safe: no section-sign formatting codes, no control characters, single spaces,
     * at most {@code maxLen} characters, and any placeholder this event doesn't fill turned into
     * plain words (its braces dropped) so nothing odd shows up in the book.
     */
    public static String clean(String line, Set<String> allowed, int maxLen) {
        if (line == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == SECTION || Character.isISOControl(ch) || ch == EM_DASH || ch == EN_DASH) {
                sb.append(ch == EM_DASH || ch == EN_DASH ? ", " : " ");
            } else {
                sb.append(ch);
            }
        }
        String s = sb.toString().replaceAll("\\s+", " ").replace(" ,", ",").strip();
        Matcher m = VAR.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            m.appendReplacement(out, Matcher.quoteReplacement(allowed.contains(name) ? m.group(0) : name));
        }
        m.appendTail(out);
        String r = out.toString();
        return r.length() > maxLen ? r.substring(0, maxLen).strip() : r;
    }

    /** A player's lines for one event, cleaned, blanks dropped, at most {@link #MAX_LINES}. */
    public static List<String> cleanAll(List<String> lines, Set<String> allowed, int maxLen) {
        List<String> out = new ArrayList<>();
        if (lines == null) {
            return out;
        }
        for (String l : lines) {
            String c = clean(l, allowed, maxLen);
            if (!c.isBlank()) {
                out.add(c);
            }
            if (out.size() == MAX_LINES) {
                break;
            }
        }
        return out;
    }

    /** Fill placeholders; unknown ones stay as written. */
    public static String fill(String template, Map<String, String> vars) {
        Matcher m = VAR.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = vars.get(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(value != null ? value : m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
