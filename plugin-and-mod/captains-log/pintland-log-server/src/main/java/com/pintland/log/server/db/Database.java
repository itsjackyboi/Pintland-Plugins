package com.pintland.log.server.db;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The SQLite file and the single thread that touches it.
 *
 * <p>Every read and write runs on one executor thread, so there are no write races and the
 * server's main thread never waits on disk. WAL mode with {@code synchronous=FULL} means a
 * committed write survives a crash or power cut.
 */
public final class Database implements AutoCloseable {

    public static final int SCHEMA_VERSION = 5;

    private final Path file;
    private final Connection connection;
    private final ExecutorService executor;
    private final Logger log;

    private Database(Path file, Connection connection, Logger log) {
        this.file = file;
        this.connection = connection;
        this.log = log;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PintlandLog-DB");
            t.setDaemon(true);
            return t;
        });
    }

    public static Database open(Path file, Logger log) throws SQLException {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Class.forName("org.sqlite.JDBC");
        } catch (Exception e) {
            throw new SQLException("cannot prepare database at " + file + ": " + e.getMessage(), e);
        }
        Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try (Statement s = c.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA synchronous=FULL");
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=5000");
        }
        Database db = new Database(file, c, log);
        db.migrate();
        c.setAutoCommit(false);
        return db;
    }

    public Path file() {
        return file;
    }

    /** Only for code already running on the DB thread (and tests). */
    public Connection connection() {
        return connection;
    }

    /** Run work on the DB thread. Failures are logged and passed to the future. */
    public <T> CompletableFuture<T> submit(SqlWork<T> work) {
        return CompletableFuture.supplyAsync(wrap(work), executor);
    }

    private <T> Supplier<T> wrap(SqlWork<T> work) {
        return () -> {
            try {
                return work.run();
            } catch (SQLException e) {
                log.log(Level.SEVERE, "Database error", e);
                throw new RuntimeException(e);
            }
        };
    }

    @FunctionalInterface
    public interface SqlWork<T> {
        T run() throws SQLException;
    }

    private void migrate() throws SQLException {
        try (Statement s = connection.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS schema_version (v INTEGER NOT NULL)");
            int current = 0;
            try (ResultSet rs = s.executeQuery("SELECT MAX(v) FROM schema_version")) {
                if (rs.next()) {
                    current = rs.getInt(1);
                }
            }
            if (current < 1) {
                for (String sql : Schema.V1) {
                    s.execute(sql);
                }
                s.execute("INSERT INTO schema_version (v) VALUES (1)");
            }
            if (current < 2) {
                for (String sql : Schema.V2) {
                    s.execute(sql);
                }
                s.execute("INSERT INTO schema_version (v) VALUES (2)");
            }
            if (current < 3) {
                for (String sql : Schema.V3) {
                    s.execute(sql);
                }
                s.execute("INSERT INTO schema_version (v) VALUES (3)");
            }
            if (current < 4) {
                for (String sql : Schema.V4) {
                    s.execute(sql);
                }
                s.execute("INSERT INTO schema_version (v) VALUES (4)");
            }
            if (current < 5) {
                for (String sql : Schema.V5) {
                    s.execute(sql);
                }
                s.execute("INSERT INTO schema_version (v) VALUES (5)");
            }
            if (current > SCHEMA_VERSION) {
                log.warning("Database schema v" + current + " is newer than this plugin (v" + SCHEMA_VERSION
                        + "). Running anyway; nothing will be removed.");
            }
        }
    }

    /** Consistent snapshot to another file while writes continue (used by backups). */
    public void backupTo(Path target) throws SQLException {
        // VACUUM can't run inside a transaction, and with auto-commit off the driver always has
        // one open. Finish it, back up with auto-commit on, then go back (we're on the DB thread).
        boolean autoCommit = connection.getAutoCommit();
        if (!autoCommit) {
            connection.commit();
            connection.setAutoCommit(true);
        }
        try (Statement s = connection.createStatement()) {
            s.execute("VACUUM INTO '" + target.toAbsolutePath().toString().replace("'", "''") + "'");
        } finally {
            if (!autoCommit) {
                connection.setAutoCommit(false);
            }
        }
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                log.warning("Database writes still running after 10s at shutdown");
            }
            connection.commit();
            connection.close();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SQLException e) {
            log.log(Level.WARNING, "Closing database", e);
        }
    }
}
