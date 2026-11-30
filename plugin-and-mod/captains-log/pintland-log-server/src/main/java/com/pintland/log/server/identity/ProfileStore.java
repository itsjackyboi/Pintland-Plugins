package com.pintland.log.server.identity;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.yaml.snakeyaml.Yaml;

/**
 * The Liquor Kings a player can say they are, and the journal pages each one starts with.
 *
 * <p>Plain data from {@code plugins/PintlandLog/profiles/}:
 * <ul>
 *   <li>{@code kings/<id>.yml}: name, who plays them, their Walk of Shame pages and log entries</li>
 *   <li>{@code events.yml}: every Concept, Mini Concept and canon event, with a shared summary and
 *       each King's own after-action report summary</li>
 * </ul>
 * Editing these files and running /log reload changes what new claims receive. Journals already
 * seeded are never rewritten (they belong to the player now).
 */
public final class ProfileStore {

    public static final String NEW_SAILOR = "new";

    /** One page or entry to add to a journal when a King is claimed. */
    public record Seed(String key, String tab, String type, String section, String region, String text, JsonObject meta) {}

    public record Profile(String id, String name, String playedBy, String blurb, int order, List<Seed> seeds,
                          List<String> seenRegions) {}

    public record Event(String id, String kind, String title, String summary, Map<String, String> reports) {}

    private final Map<String, Profile> profiles;

    private ProfileStore(Map<String, Profile> profiles) {
        this.profiles = profiles;
    }

    public static ProfileStore empty() {
        return new ProfileStore(Map.of());
    }

    public static ProfileStore load(Path folder) throws IOException {
        Map<String, Object> events = Files.exists(folder.resolve("events.yml")) ? yaml(folder.resolve("events.yml")) : Map.of();
        List<Map<String, Object>> kings = new ArrayList<>();
        Path dir = folder.resolve("kings");
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                    kings.add(yaml(f));
                }
            }
        }
        return fromYaml(kings, events);
    }

    /** Build from parsed YAML (used directly by the tests). */
    public static ProfileStore fromYaml(List<Map<String, Object>> kings, Map<String, Object> eventsYaml) {
        List<Event> events = parseEvents(eventsYaml);
        int blankPages = intOf(eventsYaml.get("blank-pages-per-event"), 2);
        Map<String, String> sectionNames = new LinkedHashMap<>(Map.of(
                "concept", "The Concepts", "mini", "Mini Concepts", "canon", "Canon Events"));
        if (eventsYaml.get("sections") instanceof Map<?, ?> m) {
            m.forEach((k, v) -> sectionNames.put(String.valueOf(k), String.valueOf(v)));
        }
        Map<String, Profile> out = new LinkedHashMap<>();
        for (Map<String, Object> k : kings) {
            String id = str(k.get("id"));
            if (id == null || id.isBlank() || NEW_SAILOR.equals(id)) {
                continue;
            }
            List<Seed> seeds = new ArrayList<>();
            for (Map<String, Object> page : maps(k.get("pages"))) {
                JsonObject meta = meta(id, str(page.get("title")), true, bool(page.get("fill"), true));
                seeds.add(new Seed(str(page.get("key")), "journal", "journal-page", str(page.get("section")),
                        null, nz(str(page.get("text"))).strip(), meta));
            }
            for (Map<String, Object> entry : maps(k.get("log"))) {
                JsonObject meta = new JsonObject();
                meta.addProperty("seed", id);
                seeds.add(new Seed(str(entry.get("key")), "log", nz(str(entry.get("type"))), str(entry.get("section")),
                        str(entry.get("region")), nz(str(entry.get("text"))).strip(), meta));
            }
            for (Event e : events) {
                StringBuilder text = new StringBuilder(nz(e.summary()).strip());
                String report = e.reports().get(id);
                if (report != null && !report.isBlank()) {
                    text.append("\n\nMy report:\n").append(report.strip());
                }
                String section = sectionNames.getOrDefault(e.kind(), e.kind());
                JsonObject meta = meta(id, e.title(), true, true);
                meta.addProperty("event", e.id());
                seeds.add(new Seed("event:" + e.id(), "journal", "journal-page", section, null, text.toString(), meta));
                for (int i = 1; i <= blankPages; i++) {
                    JsonObject blank = meta(id, e.title() + ", notes", true, true);
                    blank.addProperty("event", e.id());
                    blank.addProperty("blank", true);
                    seeds.add(new Seed("event:" + e.id() + ":blank" + i, "journal", "journal-page", section, null, "", blank));
                }
            }
            List<String> seen = new ArrayList<>();
            seeds.stream().filter(s -> s.region() != null).forEach(s -> seen.add(s.region()));
            out.put(id, new Profile(id, nz(str(k.get("name"))), nz(str(k.get("played-by"))), nz(str(k.get("blurb"))),
                    intOf(k.get("order"), 99), List.copyOf(seeds), List.copyOf(seen)));
        }
        return new ProfileStore(out);
    }

    public Optional<Profile> get(String id) {
        return Optional.ofNullable(profiles.get(id));
    }

    public List<Profile> all() {
        return profiles.values().stream().sorted(Comparator.comparingInt(Profile::order).thenComparing(Profile::name)).toList();
    }

    public boolean isChoice(String id) {
        return NEW_SAILOR.equals(id) || profiles.containsKey(id);
    }

    // ---- parsing helpers --------------------------------------------------------------------

    private static List<Event> parseEvents(Map<String, Object> yaml) {
        List<Event> out = new ArrayList<>();
        for (Map<String, Object> e : maps(yaml.get("events"))) {
            Map<String, String> reports = new LinkedHashMap<>();
            if (e.get("reports") instanceof Map<?, ?> r) {
                r.forEach((k, v) -> reports.put(String.valueOf(k), v == null ? "" : String.valueOf(v)));
            }
            out.add(new Event(str(e.get("id")), nz(str(e.get("kind"))), nz(str(e.get("title"))), str(e.get("summary")), reports));
        }
        return out;
    }

    private static JsonObject meta(String seed, String title, boolean pageBreak, boolean fill) {
        JsonObject m = new JsonObject();
        m.addProperty("seed", seed);
        if (title != null) {
            m.addProperty("title", title);
        }
        m.addProperty("pageBreak", pageBreak);
        m.addProperty("fill", fill);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object o) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> list) {
            for (Object x : list) {
                if (x instanceof Map<?, ?> m) {
                    out.add((Map<String, Object>) m);
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> yaml(Path f) throws IOException {
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            Object o = new Yaml().load(r);
            return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static int intOf(Object o, int def) {
        return o instanceof Number n ? n.intValue() : def;
    }

    private static boolean bool(Object o, boolean def) {
        return o instanceof Boolean b ? b : def;
    }
}
