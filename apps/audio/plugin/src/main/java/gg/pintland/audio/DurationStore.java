package gg.pintland.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client-measured track lengths, persisted in {@code durations.tsv}.
 *
 * <p>File format is unchanged from v1.2 ({@code path TAB etag TAB ms}), so an
 * existing file is read as-is and every row in it is kept -- this class only
 * ever appends.
 *
 * <p><b>The one behavioural change: lookups match on path + SIZE, not the full
 * etag.</b> The etag is {@code size-mtimeHex}. v1.2 required both halves, so
 * re-uploading the library (new mtime, identical bytes) orphaned every learned
 * duration at once -- 71 of them on 2026-10-31. The size alone is a strong
 * enough identity for "same file": two different recordings with the same
 * name and the exact same byte count do not happen in practice, and if one
 * ever did, a learned length more than 5 s off the file's own length is
 * ignored (see {@link PintlandAudioPlugin#chooseDuration}).
 *
 * <p>Main thread only; synchronised anyway because it is cheap.
 */
final class DurationStore {

    private static final String HEADER =
        "# Track durations in ms, learned from clients. Safe to delete;\n"
        + "# it refills itself as tracks are played.\n";

    record Row(String path, String etag, long ms) { }

    private final Path file;
    /** Every row, in file order. Written back verbatim plus additions. */
    private final List<Row> rows = new ArrayList<>();
    private final Map<String, Long> byEtag = new HashMap<>();
    private final Map<String, Long> bySize = new HashMap<>();
    private boolean dirty;

    DurationStore(Path file) {
        this.file = file;
    }

    Path path() {
        return file;
    }

    synchronized void load() throws IOException {
        rows.clear();
        byEtag.clear();
        bySize.clear();
        if (!Files.isRegularFile(file)) return;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t");
            if (p.length < 3) continue;
            try {
                long ms = Long.parseLong(p[2].trim());
                if (ms > 0) index(new Row(p[0], p[1], ms));
            } catch (NumberFormatException ignored) {
                // A hand-edited or truncated line. Skip it, keep the rest.
            }
        }
        dirty = false;
    }

    private void index(Row r) {
        rows.add(r);
        byEtag.put(r.path() + '\t' + r.etag(), r.ms());
        long size = sizeOf(r.etag());
        // Later rows win: a re-measurement is at least as good as an older one.
        if (size >= 0) bySize.put(r.path() + '\t' + size, r.ms());
    }

    /** @return the learned duration for this exact file, or null if never measured. */
    synchronized Long learned(String path, String etag, long size) {
        Long exact = byEtag.get(path + '\t' + etag);
        return exact != null ? exact : bySize.get(path + '\t' + size);
    }

    /**
     * Record a client measurement. Ignored when this file (path + size) already
     * has a value: one measurement is enough, and churning the stored number on
     * every report would re-issue region commands for no audible gain.
     *
     * @return true if something new was stored
     */
    synchronized boolean record(String path, String etag, long ms) {
        if (path == null || etag == null || ms <= 0) return false;
        long size = sizeOf(etag);
        if (byEtag.containsKey(path + '\t' + etag)) return false;
        if (size >= 0 && bySize.containsKey(path + '\t' + size)) return false;
        index(new Row(path, etag, ms));
        dirty = true;
        return true;
    }

    synchronized int size() {
        return rows.size();
    }

    /** Write if anything changed. Atomic: a crash mid-write cannot lose the file. */
    synchronized void saveIfDirty() throws IOException {
        if (!dirty) return;
        StringBuilder sb = new StringBuilder(HEADER);
        for (Row r : rows) {
            sb.append(r.path()).append('\t').append(r.etag()).append('\t').append(r.ms()).append('\n');
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, sb, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        dirty = false;
    }

    /** "4553521-1a19020b4e3" -> 4553521, or -1 if malformed. */
    static long sizeOf(String etag) {
        if (etag == null) return -1;
        int dash = etag.indexOf('-');
        try {
            return Long.parseLong(dash < 0 ? etag : etag.substring(0, dash));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
