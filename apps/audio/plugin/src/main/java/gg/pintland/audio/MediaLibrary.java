package gg.pintland.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The music library: {@code plugins/PintlandAudio/music/&lt;region&gt;/}.
 *
 * <p><b>The folder name is the region id.</b> There is no registration step and
 * no config edit -- dropping files into a folder is the whole workflow, and
 * creating a folder is how a region gains music. regions.yml exists only to
 * override volume/fade/shuffle, never to declare that a region exists.
 *
 * <p>Deliberately free of Bukkit so it is unit-testable against a temp
 * directory.
 */
final class MediaLibrary {

    /** What Chromium can decode. Kept in sync with renderer/sources/self-hosted.js. */
    private static final Set<String> PLAYABLE = Set.of("mp3", "ogg", "opus", "flac", "wav", "m4a", "aac");

    /** A file must hold the same size across two scans before it is served. */
    private static final int SETTLE_SCANS = 1;

    private static final long MAX_CREDITS_BYTES = 8 * 1024;

    /**
     * @param durationMs length in ms, or 0 if unknown. Read from the file itself
     *                   at scan time; the plugin may substitute a client-learned
     *                   value via {@link #withDuration}.
     */
    record Track(String path, long bytes, String etag, long durationMs) {
        Track(String path, long bytes, String etag) {
            this(path, bytes, etag, 0);
        }

        Track withDuration(long ms) {
            return ms == durationMs ? this : new Track(path, bytes, etag, ms);
        }

        /** The size half of the etag. Stable across a re-upload; mtime is not. */
        long size() {
            return bytes;
        }
    }

    record Reject(String path, String reason) {}

    /**
     * @param tracks   region id (lowercase) -> playable tracks
     * @param credits  region id -> CREDITS.md contents, if present
     * @param rejects  every skipped file with a human reason
     * @param pending  true when some file is still settling, so the caller
     *                 should scan again shortly
     * @param files    served path -> the Path object the directory walk returned
     */
    record Snapshot(Map<String, List<Track>> tracks,
                    Map<String, String> credits,
                    List<Reject> rejects,
                    boolean pending,
                    Map<String, Path> files) {

        Snapshot(Map<String, List<Track>> tracks, Map<String, String> credits,
                 List<Reject> rejects, boolean pending) {
            this(tracks, credits, rejects, pending, Map.of());
        }

        List<Track> forRegion(String region) {
            return tracks.getOrDefault(region == null ? "" : region.toLowerCase(Locale.ROOT),
                                       Collections.emptyList());
        }

        String creditsFor(String region) {
            return credits.get(region == null ? "" : region.toLowerCase(Locale.ROOT));
        }

        int trackCount() {
            return tracks.values().stream().mapToInt(List::size).sum();
        }

        long byteCount() {
            return tracks.values().stream().flatMap(List::stream).mapToLong(Track::bytes).sum();
        }
    }

    private final Path root;
    /** path -> size seen last scan, for the settle check. */
    private final Map<String, Long> lastSizes = new HashMap<>();
    /** "path|etag" -> parsed duration (ms, -1 = unknown). Each file is read once per etag. */
    private final Map<String, Long> parsedDurations = new HashMap<>();
    private volatile Snapshot snapshot =
        new Snapshot(Map.of(), Map.of(), List.of(), false, Map.of());

    /** Also index files sitting directly in the root, under region "" (sounds/). */
    private final boolean includeRootFiles;

    MediaLibrary(Path root) {
        this(root, false);
    }

    MediaLibrary(Path root, boolean includeRootFiles) {
        this.root = root;
        this.includeRootFiles = includeRootFiles;
    }

    Path root() {
        return root;
    }

    Snapshot snapshot() {
        return snapshot;
    }

    /**
     * Rescan the tree and publish a new snapshot.
     *
     * <p>Returns the snapshot so callers can diff it against the previous one to
     * decide who needs a library_update.
     */
    Snapshot scan() throws IOException {
        Files.createDirectories(root);

        Map<String, List<Track>> tracks = new LinkedHashMap<>();
        Map<String, String> credits = new LinkedHashMap<>();
        List<Reject> rejects = new ArrayList<>();
        Map<String, Long> sizesNow = new HashMap<>();
        Map<String, Path> files = new HashMap<>();
        Map<String, Long> durationsNow = new HashMap<>();
        boolean pending = false;

        List<Path> regionDirs;
        List<Path> rootFiles;
        try (Stream<Path> s = Files.list(root)) {
            List<Path> top = s.sorted().toList();
            regionDirs = top.stream().filter(Files::isDirectory).toList();
            rootFiles = includeRootFiles ? top.stream().filter(Files::isRegularFile).toList() : List.of();
        }
        Map<Long, String> realNames = realNames();

        // Root-level files (sounds/) are one more group, region "".
        List<Map.Entry<String, List<Path>>> groups = new ArrayList<>();
        if (!rootFiles.isEmpty()) groups.add(Map.entry("", rootFiles));
        for (Path dir : regionDirs) {
            List<Path> walked;
            try (Stream<Path> s = Files.walk(dir)) {
                walked = s.filter(Files::isRegularFile).sorted().toList();
            }
            groups.add(Map.entry(dir.getFileName().toString().toLowerCase(Locale.ROOT), walked));
            Path creditsFile = dir.resolve("CREDITS.md");
            if (Files.isRegularFile(creditsFile) && Files.size(creditsFile) <= MAX_CREDITS_BYTES) {
                credits.put(groups.get(groups.size() - 1).getKey(),
                    Files.readString(creditsFile, StandardCharsets.UTF_8).trim());
            }
        }

        for (Map.Entry<String, List<Path>> group : groups) {
            String region = group.getKey();
            List<Track> found = new ArrayList<>();

            for (Path f : group.getValue()) {
                String rel = realNameOf(f, realNames);
                if (rel == null) rel = root.relativize(f).toString().replace('\\', '/');
                // Two names that differ only in characters this JVM cannot decode
                // (see warnIfFilenamesMayGarble) collapse to the same string. Keep
                // them distinct so each is still servable through the index.
                if (files.containsKey(rel)) rel = disambiguate(rel, files);
                String name = f.getFileName().toString();
                if (name.equalsIgnoreCase("CREDITS.md")) continue;
                // Editor swap files and half-written downloads.
                if (name.startsWith(".") || name.startsWith("~") || name.endsWith(".part")
                        || name.endsWith(".crdownload") || name.endsWith(".tmp")) {
                    rejects.add(new Reject(rel, "temporary file"));
                    continue;
                }

                String ext = extensionOf(name);
                if (!PLAYABLE.contains(ext)) {
                    rejects.add(new Reject(rel, ext.isEmpty()
                        ? "no file extension" : "unsupported format ." + ext));
                    continue;
                }

                long size = Files.size(f);
                sizesNow.put(rel, size);
                if (size == 0) {
                    rejects.add(new Reject(rel, "empty file"));
                    continue;
                }

                // Settle check. A file copied over a slow link grows between
                // scans; serving it then produces a truncated track, and the
                // symptom looks like corruption rather than a race. Requiring
                // the size to hold still across a scan costs one extra pass and
                // removes the whole class.
                Long before = lastSizes.get(rel);
                if (before == null || before != size) {
                    rejects.add(new Reject(rel, "still being written"));
                    pending = true;
                    continue;
                }

                long mtime = Files.getLastModifiedTime(f).toMillis();
                String etag = size + "-" + Long.toHexString(mtime);
                String cacheKey = rel + "|" + etag;
                Long ms = parsedDurations.get(cacheKey);
                if (ms == null) ms = AudioDuration.millisOf(f);
                durationsNow.put(cacheKey, ms);
                files.put(rel, f);
                found.add(new Track(rel, size, etag, Math.max(0, ms)));
            }

            tracks.put(region, List.copyOf(found));
        }

        lastSizes.clear();
        lastSizes.putAll(sizesNow);
        // Replace rather than accumulate, so deleted/replaced files do not leak.
        parsedDurations.clear();
        parsedDurations.putAll(durationsNow);

        Snapshot next = new Snapshot(
            Map.copyOf(tracks), Map.copyOf(credits), List.copyOf(rejects), pending, Map.copyOf(files));
        this.snapshot = next;
        return next;
    }

    /**
     * inode -> the file's TRUE relative path, recovered when this JVM cannot
     * decode filenames (see {@link #filenameCharsetProblem}). Empty otherwise.
     *
     * <p>On such a host every non-ASCII byte of a name comes back as U+FFFD, so
     * "Nanfoulé" reached players as "Nanfoul??" -- it played (the index serves the
     * walked Path, which keeps the raw bytes), but displayed garbled, and there is
     * no Java API that returns the raw bytes. GNU find prints them unmodified, so
     * the names are decoded here as UTF-8 and matched back to the walked Paths by
     * inode, which the "unix" attribute view does expose. Best effort: any failure
     * (no find, busybox find without -printf) simply leaves the garbled names.
     */
    private Map<Long, String> realNames() {
        if (filenameCharsetProblem() == null) return Map.of();
        try {
            Process p = new ProcessBuilder("find", ".", "-type", "f", "-printf", "%i/%P\\0")
                .directory(root.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
            byte[] out;
            try (var in = p.getInputStream()) {
                out = in.readAllBytes();
            }
            if (!p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return Map.of();
            }
            Map<Long, String> map = new HashMap<>();
            int start = 0;
            for (int i = 0; i < out.length; i++) {
                if (out[i] != 0) continue;
                String entry = new String(out, start, i - start, StandardCharsets.UTF_8);
                start = i + 1;
                int slash = entry.indexOf('/');
                if (slash <= 0) continue;
                try {
                    map.put(Long.parseLong(entry.substring(0, slash)), entry.substring(slash + 1));
                } catch (NumberFormatException ignored) {
                    // Not find's output format: give up on this entry only.
                }
            }
            return map;
        } catch (IOException | RuntimeException e) {
            return Map.of();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Map.of();
        }
    }

    /** The recovered real relative path for {@code f}, or null to use the JVM's own. */
    private static String realNameOf(Path f, Map<Long, String> realNames) {
        if (realNames.isEmpty()) return null;
        try {
            Object ino = Files.getAttribute(f, "unix:ino");
            return ino instanceof Long l ? realNames.get(l) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String disambiguate(String rel, Map<String, Path> taken) {
        int dot = rel.lastIndexOf('.');
        String stem = dot < 0 ? rel : rel.substring(0, dot);
        String ext = dot < 0 ? "" : rel.substring(dot);
        for (int n = 2; ; n++) {
            String candidate = stem + " (" + n + ")" + ext;
            if (!taken.containsKey(candidate)) return candidate;
        }
    }

    /**
     * Resolve a request path to a real file inside the library, or null.
     *
     * <p><b>Looked up in the index, never rebuilt from the string.</b> v1.1/1.2
     * did {@code root.resolve(relPath)}, which round-trips the name through the
     * JVM's filename charset. On a Linux host started with a non-UTF-8 locale
     * (LANG=C / POSIX -- common in game-host containers) that round trip is lossy:
     * the scan hands clients a name with replacement characters, and resolving
     * that name back finds nothing. Every accented and CJK filename on Pintland
     * was in exactly that state -- 15 of 15 never played, never learned a
     * duration, and so held their whole region off the shared timeline.
     *
     * <p>The Path objects the directory walk returned carry the raw bytes, so
     * serving those works whatever the locale. It is also strictly tighter
     * security: only files the scan indexed and settled can be served.
     */
    Path resolve(String relPath) {
        if (relPath == null || relPath.isEmpty()) return null;
        if (relPath.contains("..") || relPath.startsWith("/") || relPath.startsWith("\\")) return null;
        Path p = snapshot.files().get(relPath);
        if (p == null) return null;
        // Containment is guaranteed by construction (the walk started at root),
        // but kept as a guard against a future change to how the index is built.
        if (!p.normalize().startsWith(root.normalize())) return null;
        return Files.isRegularFile(p) ? p : null;
    }

    /**
     * True when this JVM decodes filenames with something other than UTF-8, in
     * which case non-ASCII names will DISPLAY garbled (they still play, via the
     * index above). Fix on the host with LC_ALL=C.UTF-8 in the start environment.
     */
    static String filenameCharsetProblem() {
        String jnu = System.getProperty("sun.jnu.encoding");
        if (jnu == null) return null;
        String n = jnu.toUpperCase(Locale.ROOT).replace("-", "");
        return n.equals("UTF8") ? null : jnu;
    }

    static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isPlayableExtension(String name) {
        return PLAYABLE.contains(extensionOf(name));
    }
}
