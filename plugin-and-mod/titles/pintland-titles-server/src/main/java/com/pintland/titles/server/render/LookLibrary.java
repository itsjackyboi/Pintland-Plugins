package com.pintland.titles.server.render;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Everything a card is drawn from, apart from the words: fonts, colour sets, decorations, card art.
 *
 * <p>Built-in copies ship inside the plugin jar ({@code looks/}, {@code fonts/}, {@code textures/},
 * copied from shared/looks and the art folders at build time). A file with the same name in the
 * plugin's folder ({@code plugins/PintlandTitles/looks/} and so on) replaces the built-in one, and a
 * new file adds to the set. So a new font or decoration needs a file drop and /titles reload, and
 * never reaches players' mods at all: the server draws the card and sends pictures.
 */
public final class LookLibrary {

    /** One font: its file, and the sizes a card uses it at. step is set for pixel fonts only. */
    public record FontDef(String key, String file, String family, Double step, double name, double corner,
                          double tag, double line, Double poiName, Double poiTag, Double poiLine, String tagFont) {
        public boolean pixel() {
            return step != null;
        }
    }

    private final Map<String, FontDef> fonts = new LinkedHashMap<>();
    private final Map<String, Font> awtFonts = new TreeMap<>();
    private final Map<String, JsonObject> towns = new TreeMap<>();
    private final Map<String, BufferedImage> textures = new TreeMap<>();
    private JsonObject poi = new JsonObject();
    private JsonObject scroll = new JsonObject();
    private JsonObject day = new JsonObject();
    private JsonObject tavern = new JsonObject();
    private final List<String> problems = new ArrayList<>();

    public Map<String, FontDef> fonts() { return Collections.unmodifiableMap(fonts); }
    public Map<String, JsonObject> towns() { return Collections.unmodifiableMap(towns); }
    public JsonObject poi() { return poi; }
    public JsonObject scroll() { return scroll; }
    public JsonObject day() { return day; }
    public JsonObject tavern() { return tavern; }
    public BufferedImage texture(String name) { return textures.get(name); }
    public List<String> problems() { return Collections.unmodifiableList(problems); }

    /** The AWT font for a font key, or null when its file is missing or broken. */
    public Font awt(FontDef def) {
        return def == null ? null : awtFonts.get(def.file());
    }

    /** Reads the built-in set from {@code jar} (null to skip), then the overrides in {@code folder}. */
    public static LookLibrary load(Path jar, Path folder) throws IOException {
        LookLibrary lib = new LookLibrary();
        Map<String, byte[]> files = new TreeMap<>();
        if (jar != null) {
            if (Files.isDirectory(jar)) {
                readFolder(jar, files);
            } else {
                try (JarFile jf = new JarFile(jar.toFile())) {
                    for (JarEntry e : Collections.list(jf.entries())) {
                        String n = e.getName();
                        if (!e.isDirectory() && (n.startsWith("looks/") || n.startsWith("fonts/") || n.startsWith("textures/"))) {
                            try (InputStream in = jf.getInputStream(e)) {
                                files.put(n, in.readAllBytes());
                            }
                        }
                    }
                }
            }
        }
        if (folder != null) {
            readFolder(folder, files); // later puts win: the server owner's files replace built-in ones
        }
        lib.build(files);
        return lib;
    }

    private static void readFolder(Path root, Map<String, byte[]> into) throws IOException {
        for (String dir : new String[] {"looks", "fonts", "textures"}) {
            Path d = root.resolve(dir);
            if (!Files.isDirectory(d)) {
                continue;
            }
            try (Stream<Path> s = Files.list(d)) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (Files.isRegularFile(p)) {
                        into.put(dir + "/" + p.getFileName(), Files.readAllBytes(p));
                    }
                }
            }
        }
    }

    private void build(Map<String, byte[]> files) {
        files.forEach((name, bytes) -> {
            try {
                if (name.startsWith("fonts/") && name.toLowerCase().endsWith(".ttf")) {
                    awtFonts.put(name.substring(6), Font.createFont(Font.TRUETYPE_FONT, new java.io.ByteArrayInputStream(bytes)));
                } else if (name.startsWith("textures/") && name.endsWith(".png")) {
                    BufferedImage raw = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                    BufferedImage img = Pix.mk(raw.getWidth(), raw.getHeight());
                    img.getGraphics().drawImage(raw, 0, 0, null);
                    textures.put(name.substring(9, name.length() - 4), img);
                }
            } catch (IOException | FontFormatException | RuntimeException e) {
                problems.add(name + " could not be read: " + e.getMessage());
            }
        });
        JsonObject fontsJson = json(files, "looks/fonts.json", problems::add);
        if (fontsJson != null && fontsJson.has("fonts")) {
            for (Map.Entry<String, JsonElement> e : fontsJson.getAsJsonObject("fonts").entrySet()) {
                JsonObject f = e.getValue().getAsJsonObject();
                FontDef def = new FontDef(e.getKey(), str(f, "file"), str(f, "family"), num(f, "step"),
                        num(f, "name", 48), num(f, "corner", 24), num(f, "tag", 22), num(f, "line", 16),
                        num(f, "poiName"), num(f, "poiTag"), num(f, "poiLine"), str(f, "tagFont"));
                fonts.put(def.key(), def);
            }
        }
        for (String name : files.keySet()) {
            if (!name.startsWith("looks/") || !name.endsWith(".json")) {
                continue;
            }
            String id = name.substring(6, name.length() - 5);
            JsonObject o = json(files, name, problems::add);
            if (o == null) {
                continue;
            }
            switch (id) {
                case "fonts", "chapter" -> { }
                case "poi" -> poi = o;
                case "scroll" -> scroll = o;
                case "day" -> day = o;
                case "tavern" -> tavern = o;
                default -> {
                    if (o.has("palettes") && o.has("look")) {
                        towns.put(id, o);
                    }
                }
            }
        }
    }

    private static JsonObject json(Map<String, byte[]> files, String name, Consumer<String> problems) {
        byte[] b = files.get(name);
        if (b == null) {
            problems.accept(name + " is missing");
            return null;
        }
        try {
            return JsonParser.parseReader(new InputStreamReader(new java.io.ByteArrayInputStream(b), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            problems.accept(name + " is not valid JSON: " + e.getMessage());
            return null;
        }
    }

    static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    static Double num(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsDouble() : null;
    }

    static double num(JsonObject o, String k, double fallback) {
        Double d = num(o, k);
        return d == null ? fallback : d;
    }
}
