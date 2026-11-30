package com.pintland.log.server.scrap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.common.Sketch;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * A player's whole log as a zip: Obsidian-friendly markdown per tab (one file per day for the
 * Log, YAML front matter with the date and place) plus PNGs for every sketch and chart. Saved in
 * plugins/PintlandLog/exports/, and streamed to the player's .minecraft when they have the mod.
 */
public final class ExportService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm");
    private static final int PARCHMENT = 0xFFE8D6AC;

    private final PintlandLogPlugin plugin;

    public ExportService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public record Result(Path file, byte[] zip) {}

    /** Build the zip on the database thread and write it to the exports folder. */
    public CompletableFuture<Result> export(UUID player, String name) {
        LogRepository.Owner owner = LogRepository.Owner.player(player.toString());
        String folder = safe(name) + "-captains-log-" + LocalDateTime.now().format(STAMP);
        Path out = plugin.getDataFolder().toPath().resolve("exports").resolve(folder + ".zip");
        return plugin.database().submit(() -> {
            List<LogRepository.ItemView> items = new java.util.ArrayList<>(plugin.repository().everything(owner));
            items.removeIf(v -> com.pintland.log.common.Protocol.TAB_TOSSED.equals(v.tab()));
            Map<String, byte[]> blobs = new LinkedHashMap<>();
            for (LogRepository.ItemView v : items) {
                if (v.text() == null) {
                    plugin.repository().body(v.id(), 0).ifPresent(r -> blobs.put(v.id() + "|" + r.format(), r.body()));
                }
            }
            try {
                byte[] zip = build(folder, name, items, blobs);
                Files.createDirectories(out.getParent());
                Files.write(out, zip);
                return new Result(out, zip);
            } catch (IOException e) {
                throw new java.sql.SQLException("export failed: " + e.getMessage(), e);
            }
        });
    }

    static byte[] build(String folder, String player, List<LogRepository.ItemView> items, Map<String, byte[]> blobs) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            Map<String, StringBuilder> logDays = new TreeMap<>();
            Map<String, StringBuilder> tabs = new LinkedHashMap<>();
            int journalNo = 0;
            for (LogRepository.ItemView v : items) {
                JsonObject meta = meta(v.meta());
                String title = meta.has("title") ? meta.get("title").getAsString() : null;
                String when = Instant.ofEpochMilli(v.createdAt()).atZone(ZoneId.systemDefault()).toLocalDateTime()
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
                String place = v.region() != null ? v.region() : v.world() != null && v.x() != null
                        ? v.world() + " " + Math.round(v.x()) + ", " + Math.round(v.z()) : "";
                String hidden = v.hidden() ? " (in the Trash)" : "";
                String image = null;
                for (Map.Entry<String, byte[]> b : blobs.entrySet()) {
                    if (b.getKey().startsWith(v.id() + "|")) {
                        image = (title == null ? v.type() : title) + "-" + v.id().substring(0, Math.min(6, v.id().length())) + ".png";
                        String fmt = b.getKey().substring(b.getKey().indexOf('|') + 1);
                        byte[] png = Sketch.FORMAT.equals(fmt) || Sketch.FORMAT2.equals(fmt) ? sketchPng(b.getValue()) : b.getValue();
                        if (png != null) {
                            put(zip, folder + "/Images/" + safe(image), png);
                        }
                    }
                }
                switch (v.tab()) {
                    case "log" -> {
                        String day = LocalDate.ofInstant(Instant.ofEpochMilli(v.createdAt()), ZoneId.systemDefault()).format(DAY);
                        StringBuilder sb = logDays.computeIfAbsent(day, d -> new StringBuilder(frontMatter(d, v.pintlandText(), place)));
                        sb.append("## ").append(when.substring(11)).append(" ").append(v.type()).append(hidden).append("\n\n")
                                .append(body(v, image)).append("\n\n");
                    }
                    case "journal", "crew" -> {
                        journalNo++;
                        String file = folder + "/Journal/" + String.format("%03d", journalNo) + " " + safe(title == null ? v.type() : title) + ".md";
                        String md = frontMatter(when.substring(0, 10), v.pintlandText(), place)
                                + "# " + (title == null ? "Journal page" : title) + hidden + "\n\n" + body(v, image) + "\n";
                        if ("letter".equals(v.type())) {
                            md = frontMatter(when.substring(0, 10), v.pintlandText(), place) + "# Letter from "
                                    + (meta.has("from") ? meta.get("from").getAsString() : "someone") + "\n\n" + body(v, image) + "\n";
                        }
                        put(zip, file, md.getBytes(StandardCharsets.UTF_8));
                    }
                    default -> {
                        String tab = Character.toUpperCase(v.tab().charAt(0)) + v.tab().substring(1);
                        StringBuilder sb = tabs.computeIfAbsent(tab, t -> new StringBuilder("# " + t + "\n\n"));
                        sb.append("## ").append(title == null ? when : title).append(hidden).append("\n")
                                .append("*").append(v.pintlandText() == null ? when : v.pintlandText()).append(place.isEmpty() ? "" : ", " + place).append("*\n\n");
                        if (meta.has("who")) {
                            sb.append("> ").append(v.text()).append("\n>\n> said by ").append(meta.get("who").getAsString()).append("\n\n");
                        } else {
                            sb.append(body(v, image)).append("\n\n");
                        }
                    }
                }
            }
            for (Map.Entry<String, StringBuilder> d : logDays.entrySet()) {
                put(zip, folder + "/Log/" + d.getKey() + ".md", d.getValue().toString().getBytes(StandardCharsets.UTF_8));
            }
            for (Map.Entry<String, StringBuilder> t : tabs.entrySet()) {
                put(zip, folder + "/" + t.getKey() + ".md", t.getValue().toString().getBytes(StandardCharsets.UTF_8));
            }
            put(zip, folder + "/README.md", ("# Captain's Log of " + player + "\n\nExported "
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    + ". Open this folder as an Obsidian vault, or read the files in any text editor.\n").getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static String frontMatter(String date, String pintland, String place) {
        return "---\ndate: " + date + "\npintland_date: \"" + (pintland == null ? "" : pintland.replace("\"", "'"))
                + "\"\nlocation: \"" + place.replace("\"", "'") + "\"\n---\n\n";
    }

    private static String body(LogRepository.ItemView v, String image) {
        if (image != null) {
            return "![[" + safe(image) + "]]" + (v.text() == null ? "" : "\n\n" + com.pintland.log.common.RichText.markdown(v.text()));
        }
        return v.text() == null || v.text().isBlank() ? "*(a blank page)*" : com.pintland.log.common.RichText.markdown(v.text());
    }

    static byte[] sketchPng(byte[] sketchBytes) {
        try {
            Sketch sk = Sketch.decode(sketchBytes);
            int[] px = sk.raster();
            BufferedImage img = new BufferedImage(sk.w, sk.h, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < px.length; i++) {
                int a = px[i] >>> 24;
                img.setRGB(i % sk.w, i / sk.w, a == 0 ? PARCHMENT : blend(PARCHMENT, px[i]));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static int blend(int under, int over) {
        int a = over >>> 24;
        int r = (((over >> 16) & 255) * a + ((under >> 16) & 255) * (255 - a)) / 255;
        int g = (((over >> 8) & 255) * a + ((under >> 8) & 255) * (255 - a)) / 255;
        int b = ((over & 255) * a + (under & 255) * (255 - a)) / 255;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private static JsonObject meta(String raw) {
        try {
            return raw == null ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    static String safe(String s) {
        String t = s == null ? "untitled" : s.replaceAll("[\\\\/:*?\"<>|]", "").strip();
        return t.isEmpty() ? "untitled" : t.length() > 60 ? t.substring(0, 60) : t;
    }

    /** For tests: the list of entry names in a zip. */
    static List<String> names(byte[] zip) throws IOException {
        List<String> out = new ArrayList<>();
        try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                out.add(e.getName());
            }
        }
        return out;
    }
}
