package com.pintland.econ.treasury;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.AlertLevel;
import com.pintland.econ.treasury.EconomyRecords.Flow;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import com.pintland.econ.treasury.EconomyRecords.OwnerType;
import com.pintland.econ.treasury.EconomyRecords.Status;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * SQLite-backed store. One connection, every public method synchronized, WAL journal.
 * Negative balances are impossible twice over: the guarded UPDATE refuses them, and
 * the CHECK constraint would reject them even if a future query forgot the guard.
 */
public final class SqliteTreasuryStore implements TreasuryStore, EconomyStateStore,
        com.pintland.econ.modifier.MarketStore, com.pintland.econ.exchange.ExchangeStore,
        com.pintland.econ.pshop.PlayerShopStore {

    private static final String[] SCHEMA = {
            """
            CREATE TABLE IF NOT EXISTS treasury (
                town          TEXT PRIMARY KEY,
                balance_cents INTEGER NOT NULL CHECK (balance_cents >= 0)
            )""",
            """
            CREATE TABLE IF NOT EXISTS ledger (
                id            INTEGER PRIMARY KEY AUTOINCREMENT,
                ts            INTEGER NOT NULL,
                town          TEXT    NOT NULL,
                delta_cents   INTEGER NOT NULL,
                balance_after INTEGER NOT NULL,
                type          TEXT    NOT NULL,
                reason        TEXT    NOT NULL,
                actor         TEXT    NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS ledger_town_ts ON ledger (town, ts)",
            """
            CREATE TABLE IF NOT EXISTS wage_state (
                npc_id       INTEGER PRIMARY KEY,
                last_settled INTEGER NOT NULL
            )""",
            """
            CREATE TABLE IF NOT EXISTS account_meta (
                id           TEXT PRIMARY KEY,
                kind         TEXT NOT NULL,
                town         TEXT,
                owner_type   TEXT NOT NULL,
                owner_id     TEXT,
                status       TEXT NOT NULL DEFAULT 'OK',
                status_since INTEGER NOT NULL DEFAULT 0,
                note         TEXT
            )""",
            "CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS metrics (ts INTEGER NOT NULL, k TEXT NOT NULL, v REAL NOT NULL)",
            "CREATE INDEX IF NOT EXISTS metrics_k_ts ON metrics (k, ts)",
            """
            CREATE TABLE IF NOT EXISTS flows (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, section TEXT NOT NULL,
                town TEXT NOT NULL, material TEXT NOT NULL, qty INTEGER NOT NULL,
                price_cents INTEGER NOT NULL, player TEXT
            )""",
            "CREATE INDEX IF NOT EXISTS flows_ts ON flows (ts)",
            """
            CREATE TABLE IF NOT EXISTS alerts (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, level TEXT NOT NULL,
                account TEXT, message TEXT NOT NULL
            )""",
            """
            CREATE TABLE IF NOT EXISTS price_factors (
                town TEXT NOT NULL, material TEXT NOT NULL, factor REAL NOT NULL, updated INTEGER NOT NULL,
                PRIMARY KEY (town, material)
            )""",
            "CREATE TABLE IF NOT EXISTS players_seen (uuid TEXT PRIMARY KEY, first_seen INTEGER NOT NULL)",
            // ---- Tier 3b ----
            "CREATE TABLE IF NOT EXISTS prosperity (town TEXT PRIMARY KEY, band TEXT NOT NULL, idx REAL NOT NULL, updated INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS flows_town_ts ON flows (town, ts)",
            """
            CREATE TABLE IF NOT EXISTS modifiers (
                id INTEGER PRIMARY KEY AUTOINCREMENT, town TEXT NOT NULL, scope TEXT NOT NULL, target TEXT NOT NULL,
                op TEXT NOT NULL, value REAL NOT NULL, source TEXT NOT NULL, reason TEXT NOT NULL,
                starts_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, created_by TEXT NOT NULL,
                removed_at INTEGER NOT NULL DEFAULT 0, removed_by TEXT
            )""",
            "CREATE TABLE IF NOT EXISTS price_history (ts INTEGER NOT NULL, town TEXT NOT NULL, material TEXT NOT NULL, factor REAL NOT NULL)",
            "CREATE INDEX IF NOT EXISTS price_history_tm ON price_history (town, material, ts)",
            // ---- Tier 3b Part 4: currency exchange ----
            """
            CREATE TABLE IF NOT EXISTS fx_rate_overrides (
                town TEXT NOT NULL, medium TEXT NOT NULL, mid_cents INTEGER NOT NULL, spread REAL NOT NULL,
                updated INTEGER NOT NULL, by_who TEXT NOT NULL, reason TEXT NOT NULL, PRIMARY KEY (town, medium)
            )""",
            """
            CREATE TABLE IF NOT EXISTS fx_rate_history (
                ts INTEGER NOT NULL, town TEXT NOT NULL, medium TEXT NOT NULL, mid_cents INTEGER NOT NULL,
                spread REAL NOT NULL, reason TEXT NOT NULL, by_who TEXT NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS fx_rate_history_tm ON fx_rate_history (town, medium, ts)",
            """
            CREATE TABLE IF NOT EXISTS fx_stock (
                booth TEXT NOT NULL, medium TEXT NOT NULL, qty INTEGER NOT NULL CHECK (qty >= 0),
                PRIMARY KEY (booth, medium)
            )""",
            """
            CREATE TABLE IF NOT EXISTS fx_daily (
                player TEXT NOT NULL, booth TEXT NOT NULL, day INTEGER NOT NULL, volume_cents INTEGER NOT NULL,
                PRIMARY KEY (player, booth, day)
            )""",
            """
            CREATE TABLE IF NOT EXISTS fx_trades (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, booth TEXT NOT NULL, town TEXT NOT NULL,
                player TEXT NOT NULL, medium TEXT NOT NULL, qty INTEGER NOT NULL, unit_cents INTEGER NOT NULL,
                total_cents INTEGER NOT NULL, spread_cents INTEGER NOT NULL, tax_cents INTEGER NOT NULL,
                confiscated INTEGER NOT NULL DEFAULT 0
            )""",
            "CREATE INDEX IF NOT EXISTS fx_trades_ts ON fx_trades (ts)",
            // ---- Tier 3b Part 5: player shops ----
            """
            CREATE TABLE IF NOT EXISTS lots (
                id TEXT PRIMARY KEY, town TEXT NOT NULL, world TEXT, region TEXT, managed INTEGER NOT NULL DEFAULT 0,
                price INTEGER NOT NULL, rent INTEGER NOT NULL, status TEXT NOT NULL, owner TEXT, shop TEXT,
                rent_paid_until INTEGER NOT NULL DEFAULT 0, lien TEXT
            )""",
            """
            CREATE TABLE IF NOT EXISTS pshops (
                id TEXT PRIMARY KEY, lot TEXT NOT NULL, town TEXT NOT NULL, owner TEXT NOT NULL, owner_name TEXT NOT NULL,
                name TEXT NOT NULL, status TEXT NOT NULL, npc_id INTEGER NOT NULL DEFAULT -1, created INTEGER NOT NULL,
                licence_paid_until INTEGER NOT NULL DEFAULT 0, ended INTEGER NOT NULL DEFAULT 0, end_reason TEXT
            )""",
            """
            CREATE TABLE IF NOT EXISTS pshop_containers (
                shop TEXT NOT NULL, world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                PRIMARY KEY (world, x, y, z)
            )""",
            """
            CREATE TABLE IF NOT EXISTS pshop_listings (
                id INTEGER PRIMARY KEY AUTOINCREMENT, shop TEXT NOT NULL, item BLOB NOT NULL, material TEXT NOT NULL,
                custom INTEGER NOT NULL, unit INTEGER NOT NULL, price INTEGER NOT NULL, created INTEGER NOT NULL
            )""",
            """
            CREATE TABLE IF NOT EXISTS pshop_escrow (
                id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, item BLOB NOT NULL, qty INTEGER NOT NULL,
                reason TEXT NOT NULL, ts INTEGER NOT NULL
            )""",
            """
            CREATE TABLE IF NOT EXISTS pshop_stats (
                shop TEXT NOT NULL, day INTEGER NOT NULL, sales INTEGER NOT NULL, revenue INTEGER NOT NULL, tax INTEGER NOT NULL,
                wages INTEGER NOT NULL, rent INTEGER NOT NULL, licence INTEGER NOT NULL, PRIMARY KEY (shop, day)
            )""",
            """
            CREATE TABLE IF NOT EXISTS pshop_wash (
                buyer TEXT NOT NULL, owner TEXT NOT NULL, day INTEGER NOT NULL, trades INTEGER NOT NULL, volume INTEGER NOT NULL,
                PRIMARY KEY (buyer, owner, day)
            )""",
    };

    public static final int SCHEMA_VERSION = 2;

    private final Path file;
    private Connection conn;

    public SqliteTreasuryStore(Path file) {
        this.file = file;
    }

    @Override
    public synchronized void open() throws StorageException {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new StorageException("SQLite JDBC driver (org.sqlite.JDBC) not found on the server classpath", e);
        }
        try {
            conn = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("PRAGMA synchronous=NORMAL");
                st.execute("PRAGMA foreign_keys=ON");
                for (String ddl : SCHEMA) {
                    st.execute(ddl);
                }
                // Version 2 = Tier 3b (new tables only, no destructive migration). Bump when a change needs one.
                st.execute("INSERT INTO kv (k, v) VALUES ('schema_version', " + SCHEMA_VERSION + ") "
                        + "ON CONFLICT(k) DO UPDATE SET v = MAX(v, excluded.v)");
            }
        } catch (SQLException e) {
            throw new StorageException("Could not open SQLite database " + file, e);
        }
    }

    @Override
    public synchronized void close() {
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException ignored) {
                // shutting down anyway
            }
            conn = null;
        }
    }

    @Override
    public synchronized boolean ensureTown(String town, long startingBalance, String actor) throws StorageException {
        return ensureAccount(town, startingBalance, actor);
    }

    @Override
    public synchronized boolean ensureAccount(String id, long startingBalance, String actor) throws StorageException {
        return inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO treasury (town, balance_cents) VALUES (?, ?)")) {
                ps.setString(1, id);
                ps.setLong(2, startingBalance);
                if (ps.executeUpdate() == 0) {
                    return false;
                }
            }
            insertLedger(id, startingBalance, startingBalance, LedgerType.SEED, "account created", actor);
            return true;
        });
    }

    @Override
    public synchronized OptionalLong balance(String town) throws StorageException {
        try {
            return selectBalance(town);
        } catch (SQLException e) {
            throw new StorageException("balance(" + town + ") failed", e);
        }
    }

    @Override
    public synchronized Map<String, Long> balances() throws StorageException {
        Map<String, Long> out = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT town, balance_cents FROM treasury ORDER BY town")) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getLong(2));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("balances() failed", e);
        }
    }

    @Override
    public synchronized OptionalLong apply(String town, long delta, LedgerType type, String reason, String actor)
            throws StorageException {
        return inTransaction(() -> {
            OptionalLong after = applyNoTx(town, delta, type, reason, actor);
            if (after.isEmpty()) {
                conn.rollback();
            }
            return after;
        });
    }

    @Override
    public synchronized OptionalLong transfer(String from, String to, long amount, LedgerType type,
                                              String reason, String actor) throws StorageException {
        return inTransaction(() -> {
            if (selectBalance(to).isEmpty()) {
                return OptionalLong.empty();
            }
            OptionalLong fromAfter = applyNoTx(from, -amount, type, reason + " -> " + to, actor);
            if (fromAfter.isEmpty()) {
                conn.rollback();
                return OptionalLong.empty();
            }
            applyNoTx(to, amount, type, reason + " <- " + from, actor);
            return fromAfter;
        });
    }

    @Override
    public synchronized List<LedgerEntry> recent(String town, int limit) throws StorageException {
        List<LedgerEntry> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, ts, town, delta_cents, balance_after, type, reason, actor FROM ledger "
                        + "WHERE town = ? ORDER BY id DESC LIMIT ?")) {
            ps.setString(1, town);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LedgerType type;
                    try {
                        type = LedgerType.valueOf(rs.getString(6));
                    } catch (IllegalArgumentException e) {
                        type = LedgerType.TRANSFER; // written by a newer version; still show the row
                    }
                    out.add(new LedgerEntry(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                            rs.getLong(5), type, rs.getString(7), rs.getString(8)));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("recent(" + town + ") failed", e);
        }
    }

    @Override
    public synchronized OptionalLong wageLastSettled(int npcId) throws StorageException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT last_settled FROM wage_state WHERE npc_id = ?")) {
            ps.setInt(1, npcId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? OptionalLong.of(rs.getLong(1)) : OptionalLong.empty();
            }
        } catch (SQLException e) {
            throw new StorageException("wageLastSettled(" + npcId + ") failed", e);
        }
    }

    @Override
    public synchronized void setWageLastSettled(int npcId, long epochMillis) throws StorageException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO wage_state (npc_id, last_settled) VALUES (?, ?) "
                        + "ON CONFLICT(npc_id) DO UPDATE SET last_settled = excluded.last_settled")) {
            ps.setInt(1, npcId);
            ps.setLong(2, epochMillis);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new StorageException("setWageLastSettled(" + npcId + ") failed", e);
        }
    }

    @Override
    public synchronized void clearWageState(int npcId) throws StorageException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM wage_state WHERE npc_id = ?")) {
            ps.setInt(1, npcId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new StorageException("clearWageState(" + npcId + ") failed", e);
        }
    }

    // ---- EconomyStateStore ----------------------------------------------------------

    @Override
    public synchronized void upsertMeta(AccountMeta m) throws StorageException {
        update("INSERT INTO account_meta (id, kind, town, owner_type, owner_id, status, status_since, note) "
                        + "VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET kind=excluded.kind, town=excluded.town, "
                        + "owner_type=excluded.owner_type, owner_id=excluded.owner_id, status=excluded.status, "
                        + "status_since=excluded.status_since, note=excluded.note",
                m.id(), m.kind().name(), m.town(), m.ownerType().name(), m.ownerId(), m.status().name(),
                m.statusSince(), m.note());
    }

    @Override
    public synchronized AccountMeta meta(String id) throws StorageException {
        List<AccountMeta> l = queryMeta("WHERE id = ?", id);
        return l.isEmpty() ? null : l.get(0);
    }

    @Override
    public synchronized List<AccountMeta> allMeta() throws StorageException {
        return queryMeta("ORDER BY kind, id");
    }

    private List<AccountMeta> queryMeta(String where, Object... args) throws StorageException {
        List<AccountMeta> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT id, kind, town, owner_type, owner_id, status, status_since, note "
                + "FROM account_meta " + where, args); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new AccountMeta(rs.getString(1), Kind.valueOf(rs.getString(2)), rs.getString(3),
                        OwnerType.valueOf(rs.getString(4)), rs.getString(5), Status.valueOf(rs.getString(6)),
                        rs.getLong(7), rs.getString(8)));
            }
            return out;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("account_meta query failed", e);
        }
    }

    @Override
    public synchronized OptionalLong getLong(String key) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT v FROM kv WHERE k = ?", key); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? OptionalLong.of(rs.getLong(1)) : OptionalLong.empty();
        } catch (SQLException e) {
            throw new StorageException("kv read failed", e);
        }
    }

    @Override
    public synchronized void putLong(String key, long value) throws StorageException {
        update("INSERT INTO kv (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v", key, value);
    }

    @Override
    public synchronized void addMetrics(long ts, Map<String, Double> values) throws StorageException {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO metrics (ts, k, v) VALUES (?,?,?)")) {
                for (Map.Entry<String, Double> e : values.entrySet()) {
                    ps.setLong(1, ts);
                    ps.setString(2, e.getKey());
                    ps.setDouble(3, e.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }

    @Override
    public synchronized List<double[]> metricSeries(String key, long sinceTs) throws StorageException {
        List<double[]> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT ts, v FROM metrics WHERE k = ? AND ts >= ? ORDER BY ts", key, sinceTs);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new double[]{rs.getLong(1), rs.getDouble(2)});
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("metrics read failed", e);
        }
    }

    @Override
    public synchronized void addFlow(Flow f) throws StorageException {
        update("INSERT INTO flows (ts, section, town, material, qty, price_cents, player) VALUES (?,?,?,?,?,?,?)",
                f.ts(), f.section(), f.town(), f.material(), f.qty(), f.priceCents(), f.player());
    }

    @Override
    public synchronized List<Flow> flowsSince(long ts) throws StorageException {
        List<Flow> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT ts, section, town, material, qty, price_cents, player FROM flows "
                + "WHERE ts >= ? ORDER BY ts", ts); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new Flow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5),
                        rs.getLong(6), rs.getString(7)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("flows read failed", e);
        }
    }

    @Override
    public synchronized void addAlert(Alert a) throws StorageException {
        update("INSERT INTO alerts (ts, level, account, message) VALUES (?,?,?,?)", a.ts(), a.level().name(),
                a.account(), a.message());
    }

    @Override
    public synchronized List<Alert> recentAlerts(int limit) throws StorageException {
        List<Alert> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT id, ts, level, account, message FROM alerts ORDER BY id DESC LIMIT ?",
                limit); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new Alert(rs.getLong(1), rs.getLong(2), AlertLevel.valueOf(rs.getString(3)), rs.getString(4),
                        rs.getString(5)));
            }
            return out;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("alerts read failed", e);
        }
    }

    @Override
    public synchronized Map<String, Map<String, Double>> priceFactors() throws StorageException {
        Map<String, Map<String, Double>> out = new TreeMap<>();
        try (PreparedStatement ps = prepare("SELECT town, material, factor FROM price_factors");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getDouble(3));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("price_factors read failed", e);
        }
    }

    @Override
    public synchronized void setPriceFactor(String town, String material, double factor) throws StorageException {
        update("INSERT INTO price_factors (town, material, factor, updated) VALUES (?,?,?,?) "
                        + "ON CONFLICT(town, material) DO UPDATE SET factor = excluded.factor, updated = excluded.updated",
                town, material, factor, System.currentTimeMillis());
    }

    @Override
    public synchronized boolean markSeen(UUID player, long ts) throws StorageException {
        try (PreparedStatement ps = prepare("INSERT OR IGNORE INTO players_seen (uuid, first_seen) VALUES (?, ?)",
                player.toString(), ts)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("players_seen write failed", e);
        }
    }

    @Override
    public synchronized void markAllSeen(Collection<UUID> players, long ts) throws StorageException {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO players_seen (uuid, first_seen) VALUES (?, ?)")) {
                for (UUID p : players) {
                    ps.setString(1, p.toString());
                    ps.setLong(2, ts);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }

    @Override
    public synchronized Map<String, ProsperityRow> prosperity() throws StorageException {
        Map<String, ProsperityRow> out = new LinkedHashMap<>();
        try (PreparedStatement ps = prepare("SELECT town, band, idx, updated FROM prosperity");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1), new ProsperityRow(rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getLong(4)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("prosperity read failed", e);
        }
    }

    @Override
    public synchronized void setProsperity(String town, String band, double index, long ts) throws StorageException {
        update("INSERT INTO prosperity (town, band, idx, updated) VALUES (?,?,?,?) ON CONFLICT(town) DO UPDATE SET "
                + "band = excluded.band, idx = excluded.idx, updated = excluded.updated", town, band, index, ts);
    }

    @Override
    public synchronized long netChangeSince(String account, long ts) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT COALESCE(SUM(delta_cents), 0) FROM ledger WHERE town = ? AND ts >= ? "
                + "AND type NOT IN ('SEED','MINT','BURN')", account, ts); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new StorageException("net change query failed", e);
        }
    }

    @Override
    public synchronized long tradeVolumeSince(String town, long ts) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT COALESCE(SUM(price_cents), 0) FROM flows WHERE town = ? AND ts >= ?",
                town, ts); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new StorageException("trade volume query failed", e);
        }
    }

    @Override
    public synchronized long volumeSince(long ts) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT COALESCE(SUM(delta_cents), 0) FROM ledger WHERE ts >= ? "
                + "AND delta_cents > 0 AND type NOT IN ('SEED','MINT','BURN','LEAK')", ts);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new StorageException("volume query failed", e);
        }
    }

    @Override
    public synchronized List<LedgerEntry> queryLedger(String account, String type, String text, long sinceTs,
                                                      int limit, int offset) throws StorageException {
        StringBuilder sql = new StringBuilder("SELECT id, ts, town, delta_cents, balance_after, type, reason, actor "
                + "FROM ledger WHERE ts >= ?");
        List<Object> args = new ArrayList<>(List.of(sinceTs));
        if (account != null && !account.isBlank()) {
            sql.append(" AND town = ?");
            args.add(account);
        }
        if (type != null && !type.isBlank()) {
            sql.append(" AND type = ?");
            args.add(type);
        }
        if (text != null && !text.isBlank()) {
            sql.append(" AND (reason LIKE ? OR actor LIKE ?)");
            args.add("%" + text + "%");
            args.add("%" + text + "%");
        }
        sql.append(" ORDER BY id DESC LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        List<LedgerEntry> out = new ArrayList<>();
        try (PreparedStatement ps = prepare(sql.toString(), args.toArray()); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                LedgerType t;
                try {
                    t = LedgerType.valueOf(rs.getString(6));
                } catch (IllegalArgumentException e) {
                    t = LedgerType.TRANSFER;
                }
                out.add(new LedgerEntry(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getLong(5),
                        t, rs.getString(7), rs.getString(8)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("ledger query failed", e);
        }
    }

    // ---- MarketStore (Tier 3b Part 3) -------------------------------------------------

    @Override
    public synchronized long addModifier(com.pintland.econ.modifier.Modifier m, String createdBy) throws StorageException {
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO modifiers (town, scope, target, op, value, source, "
                + "reason, starts_at, expires_at, created_by) VALUES (?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, m.town());
            ps.setString(2, m.scope().name());
            ps.setString(3, m.target());
            ps.setString(4, m.op().name());
            ps.setDouble(5, m.value());
            ps.setString(6, m.source());
            ps.setString(7, m.reason());
            ps.setLong(8, m.startsAt());
            ps.setLong(9, m.expiresAt());
            ps.setString(10, createdBy);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new StorageException("addModifier failed", e);
        }
    }

    @Override
    public synchronized boolean removeModifier(long id, String removedBy, long ts) throws StorageException {
        try (PreparedStatement ps = prepare("UPDATE modifiers SET removed_at = ?, removed_by = ? WHERE id = ? AND removed_at = 0",
                ts, removedBy, id)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("removeModifier failed", e);
        }
    }

    @Override
    public synchronized List<com.pintland.econ.modifier.Modifier> modifiers(boolean includeEnded, long now)
            throws StorageException {
        List<com.pintland.econ.modifier.Modifier> out = new ArrayList<>();
        String where = includeEnded ? "WHERE removed_at = 0" : "WHERE removed_at = 0 AND (expires_at = 0 OR expires_at > ?)";
        Object[] args = includeEnded ? new Object[0] : new Object[]{now};
        try (PreparedStatement ps = prepare("SELECT id, town, scope, target, op, value, source, reason, starts_at, "
                + "expires_at FROM modifiers " + where + " ORDER BY id", args); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new com.pintland.econ.modifier.Modifier(rs.getLong(1), rs.getString(2),
                        com.pintland.econ.modifier.Modifier.Scope.valueOf(rs.getString(3)), rs.getString(4),
                        com.pintland.econ.modifier.Modifier.Op.valueOf(rs.getString(5)), rs.getDouble(6),
                        rs.getString(7), rs.getString(8), rs.getLong(9), rs.getLong(10)));
            }
            return out;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("modifiers read failed", e);
        }
    }

    @Override
    public synchronized void addPriceHistory(long ts, Map<String, Double> factors) throws StorageException {
        if (factors.isEmpty()) {
            return;
        }
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO price_history (ts, town, material, factor) VALUES (?,?,?,?)")) {
                for (Map.Entry<String, Double> e : factors.entrySet()) {
                    int bar = e.getKey().indexOf('|');
                    ps.setLong(1, ts);
                    ps.setString(2, e.getKey().substring(0, bar));
                    ps.setString(3, e.getKey().substring(bar + 1));
                    ps.setDouble(4, e.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }

    @Override
    public synchronized List<double[]> priceHistory(String town, String material, long sinceTs) throws StorageException {
        List<double[]> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT ts, factor FROM price_history WHERE town = ? AND material = ? "
                + "AND ts >= ? ORDER BY ts", town, material, sinceTs); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new double[]{rs.getLong(1), rs.getDouble(2)});
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("price history read failed", e);
        }
    }

    @Override
    public synchronized Map<String, Double> latestPriceFactors() throws StorageException {
        Map<String, Double> out = new HashMap<>();
        try (PreparedStatement ps = prepare("SELECT town, material, factor FROM price_history p WHERE ts = "
                + "(SELECT MAX(ts) FROM price_history q WHERE q.town = p.town AND q.material = p.material)");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1) + "|" + rs.getString(2), rs.getDouble(3));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("latest price factors failed", e);
        }
    }

    // ---- currency exchange (Tier 3b Part 4) ----------------------------------------------

    @Override
    public synchronized Map<String, RateOverride> rateOverrides() throws StorageException {
        Map<String, RateOverride> out = new LinkedHashMap<>();
        try (PreparedStatement ps = prepare("SELECT town, medium, mid_cents, spread, updated, by_who, reason "
                + "FROM fx_rate_overrides ORDER BY town, medium"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1) + "|" + rs.getString(2), new RateOverride(rs.getString(1), rs.getString(2),
                        rs.getLong(3), rs.getDouble(4), rs.getLong(5), rs.getString(6), rs.getString(7)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("rate overrides read failed", e);
        }
    }

    @Override
    public synchronized void setRateOverride(RateOverride o) throws StorageException {
        update("INSERT INTO fx_rate_overrides (town, medium, mid_cents, spread, updated, by_who, reason) VALUES (?,?,?,?,?,?,?) "
                        + "ON CONFLICT(town, medium) DO UPDATE SET mid_cents = excluded.mid_cents, spread = excluded.spread, "
                        + "updated = excluded.updated, by_who = excluded.by_who, reason = excluded.reason",
                o.town(), o.medium(), o.mid(), o.spread(), o.updated(), o.by(), o.reason());
    }

    @Override
    public synchronized boolean removeRateOverride(String town, String medium) throws StorageException {
        try (PreparedStatement ps = prepare("DELETE FROM fx_rate_overrides WHERE town = ? AND medium = ?", town, medium)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("rate override delete failed", e);
        }
    }

    @Override
    public synchronized void addRateChange(RateChange c) throws StorageException {
        update("INSERT INTO fx_rate_history (ts, town, medium, mid_cents, spread, reason, by_who) VALUES (?,?,?,?,?,?,?)",
                c.ts(), c.town(), c.medium(), c.mid(), c.spread(), c.reason(), c.by());
    }

    @Override
    public synchronized List<RateChange> rateHistory(String town, String medium, long sinceTs) throws StorageException {
        List<RateChange> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT ts, town, medium, mid_cents, spread, reason, by_who FROM fx_rate_history "
                + "WHERE town = ? AND medium = ? AND ts >= ? ORDER BY ts, rowid", town, medium, sinceTs);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new RateChange(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getDouble(5),
                        rs.getString(6), rs.getString(7)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("rate history read failed", e);
        }
    }

    @Override
    public synchronized Map<String, Long> boothStock(String booth) throws StorageException {
        Map<String, Long> out = new TreeMap<>();
        try (PreparedStatement ps = prepare("SELECT medium, qty FROM fx_stock WHERE booth = ?", booth);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getLong(2));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("booth stock read failed", e);
        }
    }

    @Override
    public synchronized OptionalLong adjustStock(String booth, String medium, long delta, long max) throws StorageException {
        return inTransaction(() -> {
            try (PreparedStatement ins = conn.prepareStatement(
                    "INSERT OR IGNORE INTO fx_stock (booth, medium, qty) VALUES (?, ?, 0)")) {
                ins.setString(1, booth);
                ins.setString(2, medium);
                ins.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("UPDATE fx_stock SET qty = qty + ? WHERE booth = ? AND "
                    + "medium = ? AND qty + ? >= 0 AND qty + ? <= ?")) {
                ps.setLong(1, delta);
                ps.setString(2, booth);
                ps.setString(3, medium);
                ps.setLong(4, delta);
                ps.setLong(5, delta);
                ps.setLong(6, max);
                if (ps.executeUpdate() == 0) {
                    conn.rollback();
                    return OptionalLong.empty();
                }
            }
            try (PreparedStatement q = conn.prepareStatement("SELECT qty FROM fx_stock WHERE booth = ? AND medium = ?")) {
                q.setString(1, booth);
                q.setString(2, medium);
                try (ResultSet rs = q.executeQuery()) {
                    rs.next();
                    return OptionalLong.of(rs.getLong(1));
                }
            }
        });
    }

    @Override
    public synchronized void clearStock(String booth) throws StorageException {
        update("DELETE FROM fx_stock WHERE booth = ?", booth);
    }

    @Override
    public synchronized long dailyVolume(String player, String booth, long day) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT volume_cents FROM fx_daily WHERE player = ? AND booth = ? AND day = ?",
                player, booth, day); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new StorageException("daily volume read failed", e);
        }
    }

    @Override
    public synchronized void addDailyVolume(String player, String booth, long day, long cents) throws StorageException {
        update("INSERT INTO fx_daily (player, booth, day, volume_cents) VALUES (?,?,?,?) ON CONFLICT(player, booth, day) "
                + "DO UPDATE SET volume_cents = volume_cents + excluded.volume_cents", player, booth, day, cents);
    }

    @Override
    public synchronized void addFxTrade(FxTrade t) throws StorageException {
        update("INSERT INTO fx_trades (ts, booth, town, player, medium, qty, unit_cents, total_cents, spread_cents, tax_cents, "
                        + "confiscated) VALUES (?,?,?,?,?,?,?,?,?,?,?)", t.ts(), t.booth(), t.town(), t.player(), t.medium(),
                t.qty(), t.unit(), t.total(), t.spread(), t.tax(), t.confiscated() ? 1 : 0);
    }

    @Override
    public synchronized List<FxTrade> fxTradesSince(long ts) throws StorageException {
        List<FxTrade> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT ts, booth, town, player, medium, qty, unit_cents, total_cents, "
                + "spread_cents, tax_cents, confiscated FROM fx_trades WHERE ts >= ? ORDER BY id", ts);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new FxTrade(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getInt(6), rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10), rs.getInt(11) != 0));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("exchange trades read failed", e);
        }
    }

    // ---- player shops (Tier 3b Part 5) -----------------------------------------------------

    private static com.pintland.econ.pshop.PlayerShopStore.Lot lotRow(ResultSet rs) throws SQLException {
        return new com.pintland.econ.pshop.PlayerShopStore.Lot(rs.getString("id"), rs.getString("town"), rs.getString("world"),
                rs.getString("region"), rs.getInt("managed") != 0, rs.getLong("price"), rs.getLong("rent"),
                com.pintland.econ.pshop.PlayerShopStore.LotStatus.valueOf(rs.getString("status")), rs.getString("owner"),
                rs.getString("shop"), rs.getLong("rent_paid_until"), rs.getString("lien"));
    }

    private static com.pintland.econ.pshop.PlayerShopStore.Shop shopRow(ResultSet rs) throws SQLException {
        return new com.pintland.econ.pshop.PlayerShopStore.Shop(rs.getString("id"), rs.getString("lot"), rs.getString("town"),
                rs.getString("owner"), rs.getString("owner_name"), rs.getString("name"),
                com.pintland.econ.pshop.PlayerShopStore.ShopStatus.valueOf(rs.getString("status")), rs.getInt("npc_id"),
                rs.getLong("created"), rs.getLong("licence_paid_until"), rs.getLong("ended"), rs.getString("end_reason"));
    }

    @Override
    public synchronized List<com.pintland.econ.pshop.PlayerShopStore.Lot> lots() throws StorageException {
        List<com.pintland.econ.pshop.PlayerShopStore.Lot> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT * FROM lots ORDER BY id"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(lotRow(rs));
            }
            return out;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("lots read failed", e);
        }
    }

    @Override
    public synchronized com.pintland.econ.pshop.PlayerShopStore.Lot lot(String id) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT * FROM lots WHERE id = ?", id); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? lotRow(rs) : null;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("lot read failed", e);
        }
    }

    @Override
    public synchronized void putLot(com.pintland.econ.pshop.PlayerShopStore.Lot l) throws StorageException {
        update("INSERT OR REPLACE INTO lots (id, town, world, region, managed, price, rent, status, owner, shop, rent_paid_until, lien) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", l.id(), l.town(), l.world(), l.region(), l.managedRegion() ? 1 : 0,
                l.price(), l.rent(), l.status().name(), l.owner(), l.shop(), l.rentPaidUntil(), l.lien());
    }

    @Override
    public synchronized void removeLot(String id) throws StorageException {
        update("DELETE FROM lots WHERE id = ?", id);
    }

    @Override
    public synchronized List<com.pintland.econ.pshop.PlayerShopStore.Shop> shops(boolean includeEnded) throws StorageException {
        List<com.pintland.econ.pshop.PlayerShopStore.Shop> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT * FROM pshops" + (includeEnded ? "" : " WHERE status <> 'ENDED'")
                + " ORDER BY created"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(shopRow(rs));
            }
            return out;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("shops read failed", e);
        }
    }

    @Override
    public synchronized com.pintland.econ.pshop.PlayerShopStore.Shop shop(String id) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT * FROM pshops WHERE id = ?", id); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? shopRow(rs) : null;
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("shop read failed", e);
        }
    }

    @Override
    public synchronized void putShop(com.pintland.econ.pshop.PlayerShopStore.Shop s) throws StorageException {
        update("INSERT OR REPLACE INTO pshops (id, lot, town, owner, owner_name, name, status, npc_id, created, licence_paid_until, "
                        + "ended, end_reason) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", s.id(), s.lot(), s.town(), s.owner(), s.ownerName(),
                s.name(), s.status().name(), s.npcId(), s.created(), s.licencePaidUntil(), s.ended(), s.endReason());
    }

    @Override
    public synchronized int shopCount(String lot) throws StorageException {
        try (PreparedStatement ps = prepare("SELECT COUNT(*) FROM pshops WHERE lot = ?", lot); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new StorageException("shop count failed", e);
        }
    }

    @Override
    public synchronized List<com.pintland.econ.pshop.PlayerShopStore.Container> containers() throws StorageException {
        List<com.pintland.econ.pshop.PlayerShopStore.Container> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT shop, world, x, y, z FROM pshop_containers"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new com.pintland.econ.pshop.PlayerShopStore.Container(rs.getString(1), rs.getString(2), rs.getInt(3),
                        rs.getInt(4), rs.getInt(5)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("containers read failed", e);
        }
    }

    @Override
    public synchronized boolean addContainer(com.pintland.econ.pshop.PlayerShopStore.Container c) throws StorageException {
        try (PreparedStatement ps = prepare("INSERT OR IGNORE INTO pshop_containers (shop, world, x, y, z) VALUES (?,?,?,?,?)",
                c.shop(), c.world(), c.x(), c.y(), c.z())) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("container add failed", e);
        }
    }

    @Override
    public synchronized boolean removeContainer(String world, int x, int y, int z) throws StorageException {
        try (PreparedStatement ps = prepare("DELETE FROM pshop_containers WHERE world = ? AND x = ? AND y = ? AND z = ?", world, x, y, z)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("container remove failed", e);
        }
    }

    @Override
    public synchronized void removeContainers(String shop) throws StorageException {
        update("DELETE FROM pshop_containers WHERE shop = ?", shop);
    }

    @Override
    public synchronized List<com.pintland.econ.pshop.PlayerShopStore.Listing> listings(String shop) throws StorageException {
        List<com.pintland.econ.pshop.PlayerShopStore.Listing> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT id, shop, item, material, custom, unit, price, created FROM pshop_listings "
                + "WHERE shop = ? ORDER BY id", shop); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new com.pintland.econ.pshop.PlayerShopStore.Listing(rs.getLong(1), rs.getString(2), rs.getBytes(3),
                        rs.getString(4), rs.getInt(5) != 0, rs.getInt(6), rs.getLong(7), rs.getLong(8)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("listings read failed", e);
        }
    }

    @Override
    public synchronized long addListing(com.pintland.econ.pshop.PlayerShopStore.Listing l) throws StorageException {
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO pshop_listings (shop, item, material, custom, unit, price, "
                + "created) VALUES (?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, l.shop());
            ps.setBytes(2, l.item());
            ps.setString(3, l.material());
            ps.setInt(4, l.custom() ? 1 : 0);
            ps.setInt(5, l.unit());
            ps.setLong(6, l.price());
            ps.setLong(7, l.created());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new StorageException("listing add failed", e);
        }
    }

    @Override
    public synchronized boolean removeListing(String shop, long id) throws StorageException {
        try (PreparedStatement ps = prepare("DELETE FROM pshop_listings WHERE shop = ? AND id = ?", shop, id)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("listing remove failed", e);
        }
    }

    @Override
    public synchronized boolean setListingPrice(String shop, long id, long price) throws StorageException {
        try (PreparedStatement ps = prepare("UPDATE pshop_listings SET price = ? WHERE shop = ? AND id = ?", price, shop, id)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("listing price failed", e);
        }
    }

    @Override
    public synchronized void removeListings(String shop) throws StorageException {
        update("DELETE FROM pshop_listings WHERE shop = ?", shop);
    }

    @Override
    public synchronized void addEscrow(String owner, byte[] item, int qty, String reason, long ts) throws StorageException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO pshop_escrow (owner, item, qty, reason, ts) VALUES (?,?,?,?,?)")) {
            ps.setString(1, owner);
            ps.setBytes(2, item);
            ps.setInt(3, qty);
            ps.setString(4, reason);
            ps.setLong(5, ts);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new StorageException("escrow add failed", e);
        }
    }

    @Override
    public synchronized List<com.pintland.econ.pshop.PlayerShopStore.Escrow> escrow(String owner) throws StorageException {
        List<com.pintland.econ.pshop.PlayerShopStore.Escrow> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT id, owner, item, qty, reason, ts FROM pshop_escrow WHERE owner = ? ORDER BY id",
                owner); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new com.pintland.econ.pshop.PlayerShopStore.Escrow(rs.getLong(1), rs.getString(2), rs.getBytes(3),
                        rs.getInt(4), rs.getString(5), rs.getLong(6)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("escrow read failed", e);
        }
    }

    @Override
    public synchronized boolean removeEscrow(long id) throws StorageException {
        try (PreparedStatement ps = prepare("DELETE FROM pshop_escrow WHERE id = ?", id)) {
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StorageException("escrow remove failed", e);
        }
    }

    @Override
    public synchronized void addStats(com.pintland.econ.pshop.PlayerShopStore.DayStats d) throws StorageException {
        update("INSERT INTO pshop_stats (shop, day, sales, revenue, tax, wages, rent, licence) VALUES (?,?,?,?,?,?,?,?) "
                        + "ON CONFLICT(shop, day) DO UPDATE SET sales = sales + excluded.sales, revenue = revenue + excluded.revenue, "
                        + "tax = tax + excluded.tax, wages = wages + excluded.wages, rent = rent + excluded.rent, "
                        + "licence = licence + excluded.licence",
                d.shop(), d.day(), d.sales(), d.revenue(), d.tax(), d.wages(), d.rent(), d.licence());
    }

    @Override
    public synchronized List<com.pintland.econ.pshop.PlayerShopStore.DayStats> stats(String shop, long sinceDay)
            throws StorageException {
        List<com.pintland.econ.pshop.PlayerShopStore.DayStats> out = new ArrayList<>();
        try (PreparedStatement ps = prepare("SELECT shop, day, sales, revenue, tax, wages, rent, licence FROM pshop_stats "
                + "WHERE shop = ? AND day >= ? ORDER BY day", shop, sinceDay); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new com.pintland.econ.pshop.PlayerShopStore.DayStats(rs.getString(1), rs.getLong(2), rs.getInt(3),
                        rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getLong(8)));
            }
            return out;
        } catch (SQLException e) {
            throw new StorageException("stats read failed", e);
        }
    }

    @Override
    public synchronized long[] addWash(String buyer, String owner, long day, long cents) throws StorageException {
        update("INSERT INTO pshop_wash (buyer, owner, day, trades, volume) VALUES (?,?,?,1,?) ON CONFLICT(buyer, owner, day) "
                + "DO UPDATE SET trades = trades + 1, volume = volume + excluded.volume", buyer, owner, day, cents);
        try (PreparedStatement ps = prepare("SELECT trades, volume FROM pshop_wash WHERE buyer = ? AND owner = ? AND day = ?",
                buyer, owner, day); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? new long[]{rs.getLong(1), rs.getLong(2)} : new long[]{0, 0};
        } catch (SQLException e) {
            throw new StorageException("wash read failed", e);
        }
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        if (conn == null) {
            throw new SQLException("database is not open");
        }
        PreparedStatement ps = conn.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) {
            ps.setObject(i + 1, args[i]);
        }
        return ps;
    }

    private void update(String sql, Object... args) throws StorageException {
        try (PreparedStatement ps = prepare(sql, args)) {
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new StorageException("write failed: " + sql.substring(0, Math.min(40, sql.length())), e);
        }
    }

    // ---- internals (caller holds the lock and the transaction) ------------------

    private OptionalLong applyNoTx(String town, long delta, LedgerType type, String reason, String actor)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE treasury SET balance_cents = balance_cents + ? WHERE town = ? AND balance_cents + ? >= 0")) {
            ps.setLong(1, delta);
            ps.setString(2, town);
            ps.setLong(3, delta);
            if (ps.executeUpdate() == 0) {
                return OptionalLong.empty();
            }
        }
        long after = selectBalance(town).orElseThrow();
        insertLedger(town, delta, after, type, reason, actor);
        return OptionalLong.of(after);
    }

    private OptionalLong selectBalance(String town) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT balance_cents FROM treasury WHERE town = ?")) {
            ps.setString(1, town);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? OptionalLong.of(rs.getLong(1)) : OptionalLong.empty();
            }
        }
    }

    private void insertLedger(String town, long delta, long after, LedgerType type, String reason, String actor)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO ledger (ts, town, delta_cents, balance_after, type, reason, actor) VALUES (?,?,?,?,?,?,?)")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, town);
            ps.setLong(3, delta);
            ps.setLong(4, after);
            ps.setString(5, type.name());
            ps.setString(6, reason);
            ps.setString(7, actor);
            ps.executeUpdate();
        }
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run() throws SQLException;
    }

    /** Runs work in one transaction; commits unless the work already rolled back or threw. */
    private <T> T inTransaction(SqlWork<T> work) throws StorageException {
        if (conn == null) {
            throw new StorageException("database is not open", null);
        }
        try {
            conn.setAutoCommit(false);
            try {
                T result = work.run();
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new StorageException("transaction failed", e);
        }
    }
}
