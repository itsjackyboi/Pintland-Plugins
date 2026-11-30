package com.pintland.log.server.template;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Field notes written beside a photo or sketch, from {@code subject-notes:} in templates.yml.
 * Each key is either a specific mob or tree id ("fox", "birch") with a kind, or a generic kind
 * ("animal", "hostile", "tree", "plant", "biome") used when nothing specific is written.
 */
public final class SubjectNotes {

    public record Entry(String kind, String label, List<String> lines) {}

    private final Map<String, Entry> entries;
    private final String npcBoxHint;

    public SubjectNotes(Map<String, Entry> entries, String npcBoxHint) {
        this.entries = entries;
        this.npcBoxHint = npcBoxHint;
    }

    @SuppressWarnings("unchecked")
    public static SubjectNotes fromYaml(Map<String, Object> yaml) {
        Map<String, Entry> out = new HashMap<>();
        if (yaml.get("subject-notes") instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getValue() instanceof Map<?, ?> v) {
                    Map<String, Object> vm = (Map<String, Object>) v;
                    List<String> lines = new ArrayList<>();
                    if (vm.get("lines") instanceof List<?> l) {
                        l.forEach(x -> lines.add(String.valueOf(x)));
                    }
                    String key = String.valueOf(e.getKey());
                    out.put(key, new Entry(String.valueOf(vm.getOrDefault("kind", "generic")),
                            String.valueOf(vm.getOrDefault("label", key)), lines));
                }
            }
        }
        Object hint = yaml.get("npc-box-hint");
        return new SubjectNotes(out, hint == null ? "Describe {npc} in your own words..." : String.valueOf(hint));
    }

    /**
     * Lines for a subject: its own if written, else the generic lines for its kind. {@code key}
     * is a mob or tree id without namespace; {@code kind} one of animal, hostile, tree, plant.
     */
    public List<String> linesFor(String key, String kind) {
        Entry own = key == null ? null : entries.get(key);
        if (own != null && !own.lines().isEmpty()) {
            return own.lines();
        }
        Entry generic = entries.get(kind);
        return generic == null ? List.of() : generic.lines();
    }

    public String npcBoxHint() {
        return npcBoxHint;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }
}
