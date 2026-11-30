package com.pintland.log.server.template;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fills entry templates from templates.yml.
 *
 * <p>Picks a random variant for each event, never the same one twice in a row for the same
 * player, so the log does not read like a machine wrote it. Unknown {variables} are left as
 * written, so a typo in config shows up in game instead of silently vanishing.
 */
public final class TemplateEngine {

    private static final Pattern VAR = Pattern.compile("\\{([a-z_]+)}");

    private final Map<String, List<String>> templates;
    private final Map<String, Map<String, List<String>>> phrases;
    private final Random random;
    private final Map<String, Integer> lastPick = new HashMap<>();

    /**
     * @param templates event type to its variants (e.g. "first-visit")
     * @param phrases   phrase tables (e.g. "death-causes" to cause to phrases)
     */
    public TemplateEngine(Map<String, List<String>> templates, Map<String, Map<String, List<String>>> phrases, Random random) {
        this.templates = templates;
        this.phrases = phrases;
        this.random = random;
    }

    /** Build from the raw YAML map: lists become templates, nested maps of lists become phrase tables. */
    @SuppressWarnings("unchecked")
    public static TemplateEngine fromYaml(Map<String, Object> yaml, Random random) {
        Map<String, List<String>> templates = new HashMap<>();
        Map<String, Map<String, List<String>>> phrases = new HashMap<>();
        for (Map.Entry<String, Object> e : yaml.entrySet()) {
            if (e.getValue() instanceof List<?> list) {
                templates.put(e.getKey(), list.stream().map(String::valueOf).toList());
            } else if (e.getValue() instanceof Map<?, ?> map) {
                Map<String, List<String>> table = new HashMap<>();
                for (Map.Entry<?, ?> p : map.entrySet()) {
                    if (p.getValue() instanceof List<?> l) {
                        table.put(String.valueOf(p.getKey()), l.stream().map(String::valueOf).toList());
                    }
                }
                phrases.put(e.getKey(), table);
            }
        }
        return new TemplateEngine(templates, phrases, random);
    }

    public boolean has(String type) {
        List<String> list = templates.get(type);
        return list != null && !list.isEmpty();
    }

    /** Render one entry. {@code who} keys the no-repeat memory (usually the player's UUID). */
    public String render(String type, String who, Map<String, String> vars) {
        List<String> variants = templates.get(type);
        if (variants == null || variants.isEmpty()) {
            return fill("{" + type + "}", vars);
        }
        return fill(variants.get(pickIndex(type + "|" + who, variants.size())), vars);
    }

    /**
     * Render from a given list of lines (a player's own wording, a custom event's lines), with the
     * same never-twice-in-a-row memory as built-in events.
     */
    public String renderFrom(List<String> lines, String memoryKey, Map<String, String> vars) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        return fill(lines.get(pickIndex(memoryKey, lines.size())), vars);
    }

    /** True if the table has its own row for this key (not just a "default"). */
    public boolean hasPhrase(String table, String key) {
        Map<String, List<String>> t = phrases.get(table);
        return t != null && t.get(key) != null && !t.get(key).isEmpty();
    }

    /** A phrase from a table such as death-causes, falling back to its "default" row. */
    public String phrase(String table, String key, String who, Map<String, String> vars) {
        Map<String, List<String>> t = phrases.get(table);
        if (t == null) {
            return key;
        }
        List<String> list = t.getOrDefault(key, t.get("default"));
        if (list == null || list.isEmpty()) {
            return key;
        }
        return fill(list.get(pickIndex(table + "|" + key + "|" + who, list.size())), vars);
    }

    private synchronized int pickIndex(String memoryKey, int size) {
        if (size == 1) {
            return 0;
        }
        Integer last = lastPick.get(memoryKey);
        int pick = random.nextInt(last == null ? size : size - 1);
        if (last != null && pick >= last) {
            pick++; // skip the previous pick
        }
        lastPick.put(memoryKey, pick);
        return pick;
    }

    static String fill(String template, Map<String, String> vars) {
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
