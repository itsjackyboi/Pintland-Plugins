package com.pintland.titles.server.place;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * places.json, the file the title card editor's "Download server file" button makes.
 *
 * <p>Loading never half-succeeds: {@link #load} either returns a complete registry or throws, so
 * the caller can keep the set that is already live when a new file is broken.
 */
public final class PlaceRegistry {

    public static final String FORMAT = "pintland-titles-places";
    public static final int MAX_VERSION = 3;
    private static final Pattern DASH = Pattern.compile("[–—]");

    private final Map<String, Place> places;
    private final Map<String, String> byRegion;
    private final Place.PoiTemplate poiTemplate;
    private final Place.DaySettings day;
    private final Place.TavernTemplate tavernTemplate;
    private final List<String> notes;

    private PlaceRegistry(Map<String, Place> places, Place.PoiTemplate poiTemplate, Place.DaySettings day,
                          Place.TavernTemplate tavernTemplate, List<String> notes) {
        this.places = Collections.unmodifiableMap(places);
        this.poiTemplate = poiTemplate;
        this.day = day;
        this.tavernTemplate = tavernTemplate;
        this.notes = Collections.unmodifiableList(notes);
        Map<String, String> r = new LinkedHashMap<>();
        places.values().forEach(p -> r.putIfAbsent(p.region().toLowerCase(Locale.ROOT), p.id()));
        this.byRegion = Collections.unmodifiableMap(r);
    }

    public static PlaceRegistry empty() {
        return new PlaceRegistry(new LinkedHashMap<>(), new Place.PoiTemplate("plain", "fellsc", new JsonObject()), Place.DaySettings.DEFAULT,
                Place.TavernTemplate.DEFAULT, List.of());
    }

    public Map<String, Place> places() { return places; }
    public Place.PoiTemplate poiTemplate() { return poiTemplate; }
    public Place.DaySettings day() { return day; }
    public Place.TavernTemplate tavernTemplate() { return tavernTemplate; }
    /** Things worth fixing that did not stop the file loading (placeholders, missing words). */
    public List<String> notes() { return notes; }

    /** The place whose WorldGuard region this is (region ids are matched ignoring case, as WorldGuard does). */
    public Optional<Place> byRegion(String regionId) {
        String id = byRegion.get(regionId.toLowerCase(Locale.ROOT));
        return id == null ? Optional.empty() : Optional.of(places.get(id));
    }

    public static PlaceRegistry load(Path file) throws IOException, InvalidPlacesException {
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement root;
            try {
                root = JsonParser.parseReader(r);
            } catch (RuntimeException e) {
                throw new InvalidPlacesException(file.getFileName() + " is not valid JSON: " + e.getMessage());
            }
            return parse(root);
        }
    }

    public static PlaceRegistry parse(JsonElement rootEl) throws InvalidPlacesException {
        if (rootEl == null || !rootEl.isJsonObject()) {
            throw new InvalidPlacesException("places.json must be a JSON object");
        }
        JsonObject root = rootEl.getAsJsonObject();
        if (!FORMAT.equals(str(root, "format"))) {
            throw new InvalidPlacesException("this is not a title card places file (format should be \"" + FORMAT + "\")");
        }
        int version = root.has("version") ? root.get("version").getAsInt() : 0;
        if (version > MAX_VERSION) {
            throw new InvalidPlacesException("places.json is version " + version + " but this plugin reads up to " + MAX_VERSION
                    + ". Update the plugin.");
        }
        if (!root.has("places") || !root.get("places").isJsonObject()) {
            throw new InvalidPlacesException("places.json has no \"places\" section");
        }
        List<String> notes = new ArrayList<>();
        Map<String, Place> places = new LinkedHashMap<>();
        Map<String, String> regions = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("places").entrySet()) {
            String id = e.getKey();
            if (!e.getValue().isJsonObject()) {
                throw new InvalidPlacesException(id + " is not an object");
            }
            JsonObject o = e.getValue().getAsJsonObject();
            String name = str(o, "name"), region = str(o, "region"), kind = str(o, "kind");
            if (name == null || name.isBlank()) throw new InvalidPlacesException(id + " has no name");
            if (region == null || region.isBlank()) throw new InvalidPlacesException(name + " has no region");
            if (!"town".equals(kind) && !"poi".equals(kind) && !"tavern".equals(kind)) {
                throw new InvalidPlacesException(name + " has kind \"" + kind + "\" (town, tavern or poi)");
            }
            String other = regions.putIfAbsent(region.toLowerCase(Locale.ROOT), name);
            if (other != null) {
                notes.add(name + " uses region \"" + region + "\" which " + other + " already uses. Only " + other + " will show.");
            }
            if (o.has("regionIsPlaceholder") && o.get("regionIsPlaceholder").getAsBoolean()) {
                notes.add(name + ": region \"" + region + "\" is still a placeholder");
            }
            JsonObject show = o.has("show") && o.get("show").isJsonObject() ? o.getAsJsonObject("show") : new JsonObject();
            Place p = new Place(id, kind, name.strip(), region.strip(), clean(str(o, "tagline")), list(o, "rumors"),
                    !show.has("date") || show.get("date").getAsBoolean(), !show.has("rumor") || show.get("rumor").getAsBoolean(),
                    list(o, "returnLines"), str(o, "look"), str(o, "lettering"), str(o, "font"),
                    o.has("palette") && o.get("palette").isJsonObject() ? o.getAsJsonObject("palette") : new JsonObject(),
                    "tavern".equals(kind) ? new Place.Tavern(orElse(str(o, "emblem"), "tankard"), orElse(str(o, "field"), "gules"),
                            orElse(str(o, "tone"), "gilded"), art(str(o, "emblemArt"))) : null);
            if (p.tagline().isEmpty()) notes.add(p.name() + ": no tagline yet");
            if (p.returnLines().isEmpty()) notes.add(p.name() + (p.town() ? ": no return-visit lines yet" : ": no re-entry line yet"));
            List<String> all = new ArrayList<>(List.of(p.name(), p.tagline()));
            all.addAll(p.rumors());
            all.addAll(p.returnLines());
            if (all.stream().anyMatch(s -> DASH.matcher(s).find())) notes.add(p.name() + ": has an em dash");
            places.put(id, p);
        }
        JsonObject t = root.has("poiTemplate") && root.get("poiTemplate").isJsonObject() ? root.getAsJsonObject("poiTemplate") : new JsonObject();
        Place.PoiTemplate tpl = new Place.PoiTemplate(orElse(str(t, "backing"), "plain"), orElse(str(t, "font"), "fellsc"),
                t.has("palette") && t.get("palette").isJsonObject() ? t.getAsJsonObject("palette") : new JsonObject());
        Place.DaySettings day = Place.DaySettings.DEFAULT;
        if (root.has("dayCard") && root.get("dayCard").isJsonObject()) {
            JsonObject d = root.getAsJsonObject("dayCard");
            Place.DaySettings f = Place.DaySettings.DEFAULT;
            day = new Place.DaySettings(orElse(str(d, "style"), f.style()), orElse(str(d, "shape"), f.shape()), orElse(str(d, "font"), f.font()),
                    d.has("showYear") ? d.get("showYear").getAsBoolean() : f.showYear(),
                    d.has("showDaysLeft") && d.get("showDaysLeft").getAsBoolean());
        }
        Place.TavernTemplate tavern = Place.TavernTemplate.DEFAULT;
        if (root.has("tavernTemplate") && root.get("tavernTemplate").isJsonObject()) {
            JsonObject t2 = root.getAsJsonObject("tavernTemplate");
            tavern = new Place.TavernTemplate(orElse(str(t2, "style"), "sign"), orElse(str(t2, "font"), "fellsc"),
                    t2.has("palette") && t2.get("palette").isJsonObject() ? t2.getAsJsonObject("palette") : new JsonObject());
        }
        return new PlaceRegistry(places, tpl, day, tavern, notes);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    /** A painted emblem, or null when it is missing or not 256 pixels of "." and hex digits. */
    private static String art(String s) {
        return s != null && s.matches("[0-9a-f.]{256}") ? s : null;
    }

    private static String clean(String s) {
        return s == null ? "" : s.strip();
    }

    private static String orElse(String s, String d) {
        return s == null || s.isBlank() ? d : s;
    }

    private static List<String> list(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        if (o.has(k) && o.get(k).isJsonArray()) {
            JsonArray a = o.getAsJsonArray(k);
            for (JsonElement e : a) {
                String s = e.isJsonPrimitive() ? e.getAsString().strip() : "";
                if (!s.isEmpty()) out.add(s);
            }
        }
        return List.copyOf(out);
    }

    /** places.json could not be used. The message says why, in words for the server owner. */
    public static final class InvalidPlacesException extends Exception {
        public InvalidPlacesException(String message) {
            super(message);
        }
    }
}
