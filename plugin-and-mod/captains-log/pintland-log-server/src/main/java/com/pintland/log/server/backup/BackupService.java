package com.pintland.log.server.backup;

import com.pintland.log.server.PintlandLogPlugin;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.stream.Stream;

/**
 * Daily copies of log.db in plugins/PintlandLog/backups/. Uses SQLite's VACUUM INTO, which makes
 * a consistent snapshot while the server keeps writing. Keeps the newest N copies.
 *
 * <p>Restoring is a manual step on purpose (see README): stop the server, copy a backup over
 * log.db, start again.
 */
public final class BackupService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm");
    private static final long DAY_TICKS = 20L * 60 * 60 * 24;

    private final PintlandLogPlugin plugin;
    private final Path dir;

    public BackupService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
        this.dir = plugin.getDataFolder().toPath().resolve("backups");
    }

    /** First backup five minutes after start (if none today), then every 24 hours. */
    public void schedule() {
        if (!plugin.logConfig().backupsEnabled()) {
            return;
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!hasBackupToday()) {
                backupNow();
            }
        }, 20L * 60 * 5, DAY_TICKS);
    }

    public CompletableFuture<Path> backupNow() {
        Path target = dir.resolve("log-" + LocalDateTime.now().format(STAMP) + ".db");
        return plugin.database().submit(() -> {
            try {
                Files.createDirectories(dir);
                Files.deleteIfExists(target); // same minute twice: replace that copy only
            } catch (IOException e) {
                throw new java.sql.SQLException("cannot prepare backups folder: " + e.getMessage(), e);
            }
            plugin.database().backupTo(target);
            return target;
        }).whenComplete((path, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.SEVERE, "Backup failed", err);
            } else {
                plugin.getLogger().info("Backed up the Captain's Log to " + path.getFileName());
                rotate();
            }
        });
    }

    private boolean hasBackupToday() {
        String today = "log-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        try (Stream<Path> files = Files.exists(dir) ? Files.list(dir) : Stream.empty()) {
            return files.anyMatch(p -> p.getFileName().toString().startsWith(today));
        } catch (IOException e) {
            return false;
        }
    }

    /** Delete backup copies beyond the newest N. Only ever touches log-*.db files in backups/. */
    private void rotate() {
        int keep = Math.max(1, plugin.logConfig().backupKeep());
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> copies = files.filter(p -> p.getFileName().toString().matches("log-\\d{4}-\\d{2}-\\d{2}_\\d{4}\\.db"))
                    .sorted((a, b) -> b.getFileName().toString().compareTo(a.getFileName().toString())).toList();
            for (int i = keep; i < copies.size(); i++) {
                Files.deleteIfExists(copies.get(i));
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not tidy old backups", e);
        }
    }
}
