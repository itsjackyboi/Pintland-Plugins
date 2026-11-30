package com.pintland.log.server.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.common.Json;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

/**
 * layout.yml, turned into the JSON the mod receives on join. The server only reads a few keys
 * itself (which tab an entry type lands in); everything else is passed through untouched, so new
 * layout keys reach updated mods without a plugin change.
 */
public final class LayoutConfig {

    private final JsonObject json;

    private LayoutConfig(JsonObject json) {
        this.json = json;
    }

    public static LayoutConfig load(Path file) throws IOException {
        return load(file, null);
    }

    /**
     * Load the server's layout.yml, then add any top-level section it lacks from the plugin's
     * own copy ({@code defaults}). An admin's file is never rewritten, yet a plugin update that
     * brings new sections (styles, page templates, presets) reaches everyone at once.
     */
    public static LayoutConfig load(Path file, java.io.InputStream defaults) throws IOException {
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Object data = new Yaml().load(r);
            if (!(data instanceof Map<?, ?>)) {
                throw new IOException(file + " is not a YAML map");
            }
            JsonObject json = Json.GSON.toJsonTree(data).getAsJsonObject();
            if (defaults != null) {
                Object def = new Yaml().load(new java.io.InputStreamReader(defaults, StandardCharsets.UTF_8));
                if (def instanceof Map<?, ?>) {
                    JsonObject d = Json.GSON.toJsonTree(def).getAsJsonObject();
                    for (Map.Entry<String, JsonElement> e : d.entrySet()) {
                        if (!json.has(e.getKey())) {
                            json.add(e.getKey(), e.getValue());
                        }
                    }
                    // New entry types and tabs from an update are added too; the admin's own
                    // entries are never changed, and a tab they removed stays removed if they
                    // set it to enabled: false rather than deleting the line.
                    if (json.get("entry-types") instanceof JsonObject mine && d.get("entry-types") instanceof JsonObject theirs) {
                        theirs.entrySet().forEach(t -> {
                            if (!mine.has(t.getKey())) {
                                mine.add(t.getKey(), t.getValue());
                            }
                        });
                    }
                    fillTabDefaults(json, d);
                    mergeStyles(json, d);
                    // New handwriting fonts from an update join the admin's list (matched by id).
                    if (json.get("fonts") instanceof JsonObject mf && d.get("fonts") instanceof JsonObject df
                            && mf.get("hands") instanceof com.google.gson.JsonArray mh && df.get("hands") instanceof com.google.gson.JsonArray dh) {
                        java.util.Set<String> ids = new java.util.HashSet<>();
                        mh.forEach(h -> {
                            if (h.isJsonObject() && str(h.getAsJsonObject(), "id") != null) {
                                ids.add(str(h.getAsJsonObject(), "id"));
                            }
                        });
                        dh.forEach(h -> {
                            if (h.isJsonObject() && !ids.contains(str(h.getAsJsonObject(), "id"))) {
                                mh.add(h);
                            }
                        });
                    }
                    if (json.get("tabs") instanceof com.google.gson.JsonArray mine && d.get("tabs") instanceof com.google.gson.JsonArray theirs) {
                        java.util.Set<String> have = new java.util.HashSet<>();
                        mine.forEach(t -> {
                            if (t.isJsonObject() && str(t.getAsJsonObject(), "id") != null) {
                                have.add(str(t.getAsJsonObject(), "id"));
                            }
                        });
                        theirs.forEach(t -> {
                            if (t.isJsonObject() && !have.contains(str(t.getAsJsonObject(), "id"))) {
                                mine.add(t);
                            }
                        });
                    }
                }
            }
            if (defaults != null) {
                upgrade(json);
            }
            return new LayoutConfig(json);
        }
    }

    /** Old defaults (0.3.0 and before) that 0.4.0 changes. Only untouched defaults are upgraded. */
    private static final Map<String, String> OLD_TYPE_TABS = Map.of("first-visit", "log", "death", "log", "notable-item", "log",
            "duckets-in", "log", "duckets-out", "log", "npc-met", "log", "sketch", "sketches", "relic", "fieldguide");

    /**
     * Bring a layout.yml written for an older version up to date, in memory only (the admin's file
     * is never rewritten): the default Quotes, Photographs and Sketches tabs become Scratch Pad,
     * Gallery and (retired), tabs get their intro notes, Scratch Pad moves next to the Trash, and
     * entry types still on their old default tab follow the new defaults. Anything an admin
     * changed by hand is left exactly as they wrote it.
     */
    static void upgrade(JsonObject json) {
        if (json.get("tabs") instanceof com.google.gson.JsonArray tabs) {
            com.google.gson.JsonArray out = new com.google.gson.JsonArray();
            JsonElement quotes = null, trash = null;
            for (JsonElement t : tabs) {
                if (!t.isJsonObject()) {
                    continue;
                }
                JsonObject o = t.getAsJsonObject();
                String id = str(o, "id"), title = str(o, "title");
                if ("sketches".equals(id) && "Sketches".equals(title)) {
                    continue; // sketches now live in the Gallery
                }
                if ("quotes".equals(id) && "Quotes".equals(title)) {
                    o.addProperty("title", "Scratch Pad");
                }
                if ("photos".equals(id) && "Photographs".equals(title)) {
                    o.addProperty("title", "Gallery");
                    if (!o.has("order")) {
                        o.addProperty("order", "oldest");
                    }
                }
                if ("fieldguide".equals(id) && "entries".equals(str(o, "kind"))) {
                    o.addProperty("kind", "fieldguide");
                }
                if ("quotes".equals(id)) {
                    quotes = o;
                } else if ("trash".equals(id)) {
                    trash = o;
                } else {
                    out.add(o);
                }
            }
            if (quotes != null) {
                out.add(quotes);
            }
            if (trash != null) {
                out.add(trash);
            }
            json.add("tabs", out);
        }
        if (json.get("entry-types") instanceof JsonObject types) {
            for (Map.Entry<String, String> old : OLD_TYPE_TABS.entrySet()) {
                if (types.get(old.getKey()) instanceof JsonObject t && old.getValue().equals(str(t, "tab"))) {
                    String now = switch (old.getKey()) {
                        case "first-visit" -> "places";
                        case "death" -> "journal";
                        case "notable-item", "relic" -> "artifacts";
                        case "duckets-in", "duckets-out" -> "ledger";
                        case "npc-met" -> "people";
                        default -> "photos";
                    };
                    t.addProperty("tab", now);
                    if (now.equals(str(t, "also"))) {
                        t.remove("also");
                    }
                }
            }
        }
    }

    /** Copy intro notes (and other missing keys) from the plugin's own tab entries onto the admin's. */
    /**
     * New style choices from an update (covers, corners, papers, picture holders, cover frames, tab
     * markers, stain variants) reach servers whose layout.yml predates them:
     * <ul>
     *   <li>missing lists and missing ids are added;</li>
     *   <li>fields an entry lacks (a frame's kind, a corner's metal) are filled in;</li>
     *   <li>an entry still pointing at the art it shipped with gets the new default art.</li>
     * </ul>
     * Anything the admin changed is left alone.
     */
    static void mergeStyles(JsonObject json, JsonObject defaults) {
        if (defaults.get("styles") instanceof JsonObject ds) {
            if (!(json.get("styles") instanceof JsonObject)) {
                json.add("styles", new JsonObject());
            }
            JsonObject ms = json.getAsJsonObject("styles");
            for (Map.Entry<String, JsonElement> e : ds.entrySet()) {
                if (!(e.getValue() instanceof com.google.gson.JsonArray theirs)) {
                    continue;
                }
                if (!(ms.get(e.getKey()) instanceof com.google.gson.JsonArray mine)) {
                    ms.add(e.getKey(), theirs.deepCopy());
                    continue;
                }
                String prefix = switch (e.getKey()) {
                    case "covers" -> "pintland_log:gui/style/cover_";
                    case "papers" -> "pintland_log:gui/style/paper_";
                    default -> null;
                };
                for (JsonElement t : theirs) {
                    if (!t.isJsonObject() || str(t.getAsJsonObject(), "id") == null) {
                        continue;
                    }
                    JsonObject def = t.getAsJsonObject();
                    String id = str(def, "id");
                    JsonObject own = null;
                    for (JsonElement m : mine) {
                        if (m.isJsonObject() && id.equals(str(m.getAsJsonObject(), "id"))) {
                            own = m.getAsJsonObject();
                        }
                    }
                    if (own == null) {
                        mine.add(def.deepCopy());
                        continue;
                    }
                    for (Map.Entry<String, JsonElement> f : def.entrySet()) {
                        if (!own.has(f.getKey())) {
                            own.add(f.getKey(), f.getValue().deepCopy());
                        }
                    }
                    // untouched shipped art -> the new default art
                    if (prefix != null && (prefix + id).equals(str(own, "texture")) && !(prefix + id).equals(str(def, "texture"))) {
                        own.add("texture", def.get("texture").deepCopy());
                    }
                }
            }
        }
        if (defaults.get("effects") instanceof JsonObject de && json.get("effects") instanceof JsonObject me) {
            for (Map.Entry<String, JsonElement> e : de.entrySet()) {
                if (me.get(e.getKey()) instanceof JsonObject own && e.getValue() instanceof JsonObject def) {
                    for (Map.Entry<String, JsonElement> f : def.entrySet()) {
                        if (!own.has(f.getKey())) {
                            own.add(f.getKey(), f.getValue().deepCopy());
                        }
                    }
                }
            }
        }
        if (defaults.get("book") instanceof JsonObject db && json.get("book") instanceof JsonObject mb
                && "pintland_log:gui/ribbon".equals(str(mb, "ribbon-texture")) && db.has("ribbon-texture")) {
            mb.add("ribbon-texture", db.get("ribbon-texture").deepCopy());
        }
    }

    static void fillTabDefaults(JsonObject json, JsonObject defaults) {
        if (!(json.get("tabs") instanceof com.google.gson.JsonArray mine) || !(defaults.get("tabs") instanceof com.google.gson.JsonArray theirs)) {
            return;
        }
        for (JsonElement t : mine) {
            if (!t.isJsonObject()) {
                continue;
            }
            JsonObject o = t.getAsJsonObject();
            for (JsonElement d : theirs) {
                if (d.isJsonObject() && str(o, "id") != null && str(o, "id").equals(str(d.getAsJsonObject(), "id"))) {
                    for (String key : new String[] {"intro", "kind"}) {
                        if (!o.has(key) && d.getAsJsonObject().has(key)) {
                            o.add(key, d.getAsJsonObject().get(key));
                        }
                    }
                }
            }
        }
    }

    /** True if this is one of the server's tab ids in layout.yml. */
    public boolean isServerTab(String tab) {
        JsonElement tabs = json.get("tabs");
        if (tabs != null && tabs.isJsonArray()) {
            for (JsonElement t : tabs.getAsJsonArray()) {
                if (t.isJsonObject() && tab.equals(str(t.getAsJsonObject(), "id"))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Server tab ids in layout order. */
    public java.util.List<String> serverTabs() {
        java.util.List<String> out = new java.util.ArrayList<>();
        JsonElement tabs = json.get("tabs");
        if (tabs != null && tabs.isJsonArray()) {
            for (JsonElement t : tabs.getAsJsonArray()) {
                if (t.isJsonObject() && str(t.getAsJsonObject(), "id") != null) {
                    out.add(str(t.getAsJsonObject(), "id"));
                }
            }
        }
        return out;
    }

    public JsonObject json() {
        return json;
    }

    /** Tabs read front to back (newest last) unless layout.yml gives the tab {@code order: newest}. */
    public boolean oldestFirst(String tab) {
        JsonElement tabs = json.get("tabs");
        if (tabs != null && tabs.isJsonArray()) {
            for (JsonElement t : tabs.getAsJsonArray()) {
                if (t.isJsonObject() && tab.equals(str(t.getAsJsonObject(), "id"))) {
                    return !"newest".equalsIgnoreCase(str(t.getAsJsonObject(), "order"));
                }
            }
        }
        return true;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    /** The tab that gets a companion card for this type ({@code also:} in layout.yml), or null. */
    public String alsoTabForType(String type) {
        JsonElement types = json.get("entry-types");
        if (types != null && types.isJsonObject()) {
            JsonElement t = types.getAsJsonObject().get(type);
            if (t != null && t.isJsonObject()) {
                return str(t.getAsJsonObject(), "also");
            }
        }
        return null;
    }

    /** Tab an automatic entry type is filed under ("log" unless layout.yml says otherwise). */
    public String tabForType(String type) {
        JsonElement types = json.get("entry-types");
        if (types != null && types.isJsonObject()) {
            JsonElement t = types.getAsJsonObject().get(type);
            if (t != null && t.isJsonObject() && t.getAsJsonObject().has("tab")) {
                return t.getAsJsonObject().get("tab").getAsString();
            }
        }
        return "log";
    }
}
