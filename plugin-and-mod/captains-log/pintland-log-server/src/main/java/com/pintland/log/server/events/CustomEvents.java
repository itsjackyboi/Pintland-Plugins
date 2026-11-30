package com.pintland.log.server.events;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Events the server's owner added themselves ({@code custom-events:} in templates.yml, usually
 * written by the Defaults Editor). Each one names a real trigger so it fires in game:
 * advancement, biome, kill, craft, fish, region or command ({@code /log trigger}).
 */
public final class CustomEvents {

    /**
     * @param value the advancement / biome / mob / item / region id; blank matches anything
     *              (only sensible for fish and command)
     * @param once  written once per player (else every time it happens)
     */
    public record Event(String key, String title, String trigger, String value, String tab, String icon, boolean once,
                        List<String> lines) {
        public boolean matches(String trigger, String id) {
            if (!this.trigger.equals(trigger)) {
                return false;
            }
            if (value == null || value.isBlank()) {
                return true;
            }
            return norm(value).equals(norm(id));
        }
    }

    private final Map<String, Event> events;

    public CustomEvents(Map<String, Event> events) {
        this.events = events;
    }

    @SuppressWarnings("unchecked")
    public static CustomEvents fromYaml(Map<String, Object> yaml) {
        Map<String, Event> out = new LinkedHashMap<>();
        if (yaml.get("custom-events") instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> v)) {
                    continue;
                }
                Map<String, Object> vm = (Map<String, Object>) v;
                List<String> lines = new ArrayList<>();
                if (vm.get("lines") instanceof List<?> l) {
                    l.forEach(x -> lines.add(String.valueOf(x)));
                }
                String key = "custom:" + e.getKey();
                String trigger = String.valueOf(vm.getOrDefault("trigger", "command")).toLowerCase(Locale.ROOT);
                out.put(key, new Event(key, String.valueOf(vm.getOrDefault("title", e.getKey())), trigger,
                        vm.get("value") == null ? "" : String.valueOf(vm.get("value")),
                        String.valueOf(vm.getOrDefault("tab", "log")),
                        String.valueOf(vm.getOrDefault("icon", "pintland_log:gui/icon_star")),
                        !"false".equalsIgnoreCase(String.valueOf(vm.getOrDefault("once", "true"))), lines));
            }
        }
        return new CustomEvents(out);
    }

    public List<Event> forTrigger(String trigger, String id) {
        List<Event> out = new ArrayList<>();
        for (Event e : events.values()) {
            if (e.matches(trigger, id)) {
                out.add(e);
            }
        }
        return out;
    }

    public Event get(String key) {
        Event e = events.get(key);
        return e != null ? e : events.get("custom:" + key);
    }

    public java.util.Collection<Event> all() {
        return events.values();
    }

    public boolean has(String trigger) {
        return events.values().stream().anyMatch(e -> e.trigger().equals(trigger));
    }

    /** "minecraft:warden" and "warden" are the same; case is ignored. */
    static String norm(String id) {
        String s = id.toLowerCase(Locale.ROOT).strip();
        return s.startsWith("minecraft:") ? s.substring(10) : s;
    }
}
