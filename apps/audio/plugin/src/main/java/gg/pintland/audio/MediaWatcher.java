package gg.pintland.audio;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Watches the music folder so dropping a file in is the entire workflow -- no
 * command, no restart.
 *
 * <p>Three details make this reliable rather than nominally supported:
 *
 * <ul>
 *   <li><b>Debounce.</b> Dragging thirty files in fires hundreds of events;
 *       rescanning per event would thrash the disk.</li>
 *   <li><b>Settling.</b> {@link MediaLibrary} refuses a file whose size changed
 *       since the previous scan, so a half-copied file is never served. When it
 *       reports anything pending, this schedules another pass rather than
 *       waiting for the next filesystem event -- a finished copy produces no
 *       further events, so without that the file would sit unindexed.</li>
 *   <li><b>Poll fallback.</b> WatchService misses events on SMB/NFS and fires
 *       spurious ones under sync clients, and managed game hosts commonly use
 *       network storage. {@code media.poll-seconds} rescans on a timer
 *       regardless.</li>
 * </ul>
 *
 * <p>Runs on its own daemon thread because WatchService blocks. The callback
 * therefore fires off the main thread and its implementation must hop back.
 */
final class MediaWatcher {

    private final MediaLibrary library;
    private final long debounceMs;
    private final long pollMs;
    private final long settleMs;
    private final Consumer<Set<String>> onRegionsChanged;
    private final Consumer<String> log;
    private final Consumer<String> warn;

    private volatile boolean running;
    private Thread thread;
    private WatchService watcher;

    MediaWatcher(MediaLibrary library, long debounceMs, long pollSeconds,
                 Consumer<Set<String>> onRegionsChanged,
                 Consumer<String> log, Consumer<String> warn) {
        this.library = library;
        this.debounceMs = debounceMs;
        this.pollMs = pollSeconds <= 0 ? 0 : pollSeconds * 1000L;
        this.settleMs = Math.max(1000L, debounceMs);
        this.onRegionsChanged = onRegionsChanged;
        this.log = log;
        this.warn = warn;
    }

    void start() {
        running = true;
        thread = new Thread(this::run, "pintland-media-watch");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        if (watcher != null) {
            try { watcher.close(); } catch (IOException ignored) { }
        }
        if (thread != null) thread.interrupt();
    }

    private void run() {
        Map<String, List<MediaLibrary.Track>> previous;
        try {
            previous = library.scan().tracks();
        } catch (IOException e) {
            warn.accept("could not scan the music folder: " + e.getMessage());
            previous = Map.of();
        }

        try {
            watcher = FileSystems.getDefault().newWatchService();
            registerAll(library.root());
        } catch (IOException | RuntimeException e) {
            watcher = null;
            warn.accept("filesystem watching unavailable (" + e.getMessage()
                + "); falling back to polling every "
                + (pollMs > 0 ? (pollMs / 1000) + "s" : "never -- set media.poll-seconds"));
        }

        long lastPoll = System.currentTimeMillis();
        long rescanAt = 0;

        while (running) {
            try {
                boolean sawEvent = false;

                if (watcher != null) {
                    WatchKey key = watcher.poll(500, TimeUnit.MILLISECONDS);
                    while (key != null) {
                        for (var ev : key.pollEvents()) {
                            sawEvent = true;
                            if (ev.kind() == StandardWatchEventKinds.ENTRY_CREATE) {
                                // A brand-new region folder must itself be watched.
                                Path dir = (Path) key.watchable();
                                Path created = dir.resolve((Path) ev.context());
                                if (Files.isDirectory(created)) registerAll(created);
                            }
                        }
                        key.reset();
                        key = watcher.poll();
                    }
                } else {
                    Thread.sleep(500);
                }

                long now = System.currentTimeMillis();
                if (sawEvent) rescanAt = now + debounceMs;
                if (pollMs > 0 && now - lastPoll >= pollMs) {
                    lastPoll = now;
                    if (rescanAt == 0) rescanAt = now;
                }
                if (rescanAt == 0 || now < rescanAt) continue;
                rescanAt = 0;

                MediaLibrary.Snapshot snap = library.scan();
                Set<String> changed = diff(previous, snap.tracks());
                previous = snap.tracks();

                if (!changed.isEmpty()) {
                    for (String r : changed) {
                        log.accept("library: " + r + " -> "
                            + snap.forRegion(r).size() + " tracks");
                    }
                    onRegionsChanged.accept(changed);
                }
                // A file still settling produces no further events once its copy
                // finishes, so schedule the follow-up pass ourselves.
                if (snap.pending()) rescanAt = System.currentTimeMillis() + settleMs;

            } catch (ClosedWatchServiceException | InterruptedException e) {
                return;
            } catch (IOException e) {
                warn.accept("media rescan failed: " + e.getMessage());
            } catch (RuntimeException e) {
                warn.accept("media watcher error: " + e);
            }
        }
    }

    private void registerAll(Path start) throws IOException {
        if (watcher == null || !Files.isDirectory(start)) return;
        try (Stream<Path> s = Files.walk(start)) {
            for (Path dir : s.filter(Files::isDirectory).toList()) {
                dir.register(watcher,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_DELETE,
                    StandardWatchEventKinds.ENTRY_MODIFY);
            }
        }
    }

    /** Region ids whose track list differs between two scans. */
    static Set<String> diff(Map<String, List<MediaLibrary.Track>> before,
                            Map<String, List<MediaLibrary.Track>> after) {
        Set<String> changed = new LinkedHashSet<>();
        Set<String> all = new HashSet<>(before.keySet());
        all.addAll(after.keySet());
        for (String region : all) {
            List<MediaLibrary.Track> a = before.getOrDefault(region, List.of());
            List<MediaLibrary.Track> b = after.getOrDefault(region, List.of());
            if (!a.equals(b)) changed.add(region);
        }
        return changed;
    }
}
