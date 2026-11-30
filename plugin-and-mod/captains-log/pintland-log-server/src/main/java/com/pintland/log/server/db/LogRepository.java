package com.pintland.log.server.db;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Every read and write of log data. No Bukkit types here, so it is fully unit tested.
 *
 * <p>Append-only: items get new revisions, never edited rows. "Delete" is {@link #hide}. The one
 * real DELETE is {@link #purge}, which a test checks (see {@code PurgeOnlyDeleteTest}).
 *
 * <p>Call only from the database thread (see {@link Database#submit}).
 */
public final class LogRepository {

    public static final String FORMAT_TEXT = "text";

    private final Connection c;

    public LogRepository(Database db) {
        this.c = db.connection();
    }

    // ---- records -------------------------------------------------------------------------

    public record Owner(String kind, String id) {
        public static Owner player(String uuid) {
            return new Owner("player", uuid);
        }
    }

    public record NewItem(String id, Owner owner, String tab, String type, long createdAt,
                          Long pintlandDay, String pintlandText, String world, Double x, Double y, Double z,
                          String region, String meta) {}

    public record ItemView(String id, Owner owner, String tab, String type, long createdAt,
                           Long pintlandDay, String pintlandText, String world, Double x, Double y, Double z,
                           String region, int headRev, Long hiddenAt, String text, boolean conflict,
                           String author, String meta) {
        public boolean hidden() {
            return hiddenAt != null;
        }
    }

    public record RevisionView(int rev, String author, long createdAt, String opId, Integer baseRev,
                               boolean conflict, String format, byte[] body) {
        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    /** {@code duplicate=true} means this op_id was already applied, and nothing new was written. */
    public record WriteResult(String itemId, int rev, boolean conflict, boolean duplicate) {}

    public record Stats(int items, int hidden, int revisions, long bytes) {}

    /** The player tried to change something that is not theirs. */
    public static final class NotOwnerException extends SQLException {
        public NotOwnerException(String itemId) {
            super("not your item: " + itemId);
        }
    }

    public static final class NoSuchItemException extends SQLException {
        public NoSuchItemException(String itemId) {
            super("no such item: " + itemId);
        }
    }

    // ---- writes --------------------------------------------------------------------------

    /** Create an item with its first revision. Replaying the same opId returns the original result. */
    public WriteResult create(NewItem item, String body, String format, String author, String opId) throws SQLException {
        return createBytes(item, body.getBytes(StandardCharsets.UTF_8), format, author, opId);
    }

    /** Create with a binary body (a sketch or a chart). Same rules as {@link #create}. */
    public WriteResult createBytes(NewItem item, byte[] body, String format, String author, String opId) throws SQLException {
        Optional<WriteResult> dup = findOp(opId);
        if (dup.isPresent()) {
            return dup.get();
        }
        try {
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO items (id, owner_kind, owner_id, tab, type, created_at, pintland_day, pintland_text,
                                       world, x, y, z, region, head_rev, meta)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,1,?)""")) {
                ps.setString(1, item.id());
                ps.setString(2, item.owner().kind());
                ps.setString(3, item.owner().id());
                ps.setString(4, item.tab());
                ps.setString(5, item.type());
                ps.setLong(6, item.createdAt());
                setLong(ps, 7, item.pintlandDay());
                ps.setString(8, item.pintlandText());
                ps.setString(9, item.world());
                setDouble(ps, 10, item.x());
                setDouble(ps, 11, item.y());
                setDouble(ps, 12, item.z());
                ps.setString(13, item.region());
                ps.setString(14, item.meta());
                ps.executeUpdate();
            }
            insertRevision(item.id(), 1, author, item.createdAt(), opId, null, false, format, body);
            c.commit();
            return new WriteResult(item.id(), 1, false, false);
        } catch (SQLException e) {
            c.rollback();
            throw e;
        }
    }

    /**
     * Save a new revision of an item. The previous text is kept as the older revision.
     * The revision is always stored, even when it conflicts with a newer one.
     */
    public WriteResult edit(String itemId, Owner owner, Integer baseRev, String body, String format,
                            String author, String opId, long now) throws SQLException {
        return editBytes(itemId, owner, baseRev, body.getBytes(StandardCharsets.UTF_8), format, author, opId, now);
    }

    /** New revision with a binary body. The previous revision is kept. */
    public WriteResult editBytes(String itemId, Owner owner, Integer baseRev, byte[] body, String format,
                                 String author, String opId, long now) throws SQLException {
        Optional<WriteResult> dup = findOp(opId);
        if (dup.isPresent()) {
            return dup.get();
        }
        try {
            int head = headRevFor(itemId, owner);
            boolean conflict = RevisionPolicy.isConflict(baseRev, head);
            int rev = head + 1;
            insertRevision(itemId, rev, author, now, opId, baseRev, conflict, format, body);
            try (PreparedStatement ps = c.prepareStatement("UPDATE items SET head_rev = ? WHERE id = ?")) {
                ps.setInt(1, rev);
                ps.setString(2, itemId);
                ps.executeUpdate();
            }
            c.commit();
            return new WriteResult(itemId, rev, conflict, false);
        } catch (SQLException e) {
            c.rollback();
            throw e;
        }
    }

    /** Move an item to the Trash. Nothing is removed. Returns false if it was already hidden. */
    public boolean hide(String itemId, Owner owner, String by, long now) throws SQLException {
        headRevFor(itemId, owner); // ownership check
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE items SET hidden_at = ?, hidden_by = ? WHERE id = ? AND hidden_at IS NULL")) {
            ps.setLong(1, now);
            ps.setString(2, by);
            ps.setString(3, itemId);
            boolean changed = ps.executeUpdate() == 1;
            c.commit();
            return changed;
        }
    }

    /** Bring an item back from the Trash. Returns false if it was not hidden. */
    public boolean restore(String itemId, Owner owner) throws SQLException {
        headRevFor(itemId, owner);
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE items SET hidden_at = NULL, hidden_by = NULL WHERE id = ? AND hidden_at IS NOT NULL")) {
            ps.setString(1, itemId);
            boolean changed = ps.executeUpdate() == 1;
            c.commit();
            return changed;
        }
    }

    /**
     * Move an item to another tab. The move is recorded in {@code item_moves} (append-only); the
     * item's tab column is just the current head, like {@code hidden_at}. Returns false when the
     * item was already in that tab.
     */
    public boolean move(String itemId, Owner owner, String toTab, String by, long now) throws SQLException {
        headRevFor(itemId, owner); // ownership check
        String from = get(itemId).map(ItemView::tab).orElseThrow(() -> new NoSuchItemException(itemId));
        if (from.equals(toTab)) {
            return false;
        }
        try {
            recordMove(itemId, from, toTab, by, now);
            try (PreparedStatement ps = c.prepareStatement("UPDATE items SET tab = ? WHERE id = ?")) {
                ps.setString(1, toTab);
                ps.setString(2, itemId);
                ps.executeUpdate();
            }
            c.commit();
            return true;
        } catch (SQLException e) {
            c.rollback();
            throw e;
        }
    }

    /**
     * Move every item of one tab, hidden ones included, into another (a player deleting a tab).
     * {@code toTab} null means: leave them where they are but put the visible ones in the Trash.
     * Returns how many items changed.
     */
    public int moveAll(Owner owner, String fromTab, String toTab, String by, long now) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id FROM items WHERE owner_kind = ? AND owner_id = ? AND tab = ?"
                        + (toTab == null ? " AND hidden_at IS NULL" : ""))) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setString(3, fromTab);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            }
        }
        try {
            for (String id : ids) {
                if (toTab == null) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE items SET hidden_at = ?, hidden_by = ? WHERE id = ?")) {
                        ps.setLong(1, now);
                        ps.setString(2, by);
                        ps.setString(3, id);
                        ps.executeUpdate();
                    }
                } else {
                    recordMove(id, fromTab, toTab, by, now);
                    try (PreparedStatement ps = c.prepareStatement("UPDATE items SET tab = ? WHERE id = ?")) {
                        ps.setString(1, toTab);
                        ps.setString(2, id);
                        ps.executeUpdate();
                    }
                }
            }
            c.commit();
            return ids.size();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        }
    }

    /** The tabs an item has been in, oldest move first: [from, to] pairs. */
    public List<String[]> moves(String itemId) throws SQLException {
        List<String[]> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT from_tab, to_tab FROM item_moves WHERE item_id = ? ORDER BY at, rowid")) {
            ps.setString(1, itemId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new String[] {rs.getString(1), rs.getString(2)});
                }
            }
        }
        return out;
    }

    private void recordMove(String itemId, String from, String to, String by, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO item_moves (item_id, from_tab, to_tab, at, by) VALUES (?,?,?,?,?)")) {
            ps.setString(1, itemId);
            ps.setString(2, from);
            ps.setString(3, to);
            ps.setLong(4, now);
            ps.setString(5, by);
            ps.executeUpdate();
        }
    }

    /** Total stored bytes of this owner's revisions in one format (image upload quota). */
    public long bytesInFormat(Owner owner, String format) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(SUM(LENGTH(r.body)), 0) FROM revisions r JOIN items i ON i.id = r.item_id"
                        + " WHERE i.owner_kind = ? AND i.owner_id = ? AND r.format = ?")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setString(3, format);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** This owner's items of a type linked to a picture (notes and boxes beside it). */
    public List<ItemView> attachedTo(Owner owner, String imageId, String type) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT_ITEM
                + " WHERE i.owner_kind = ? AND i.owner_id = ? AND i.type = ? AND json_extract(i.meta, '$.attachedTo') = ?")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setString(3, type);
            ps.setString(4, imageId);
            return readItems(ps);
        }
    }

    /** Every visible item an owner keeps in their tabs (achievements: The Long Voyage). */
    public int countKept(Owner owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM items WHERE owner_kind = ? AND owner_id = ?"
                + " AND hidden_at IS NULL AND substr(tab, 1, 1) <> '_'")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** How many visible items of a type an owner has (achievements). */
    public int countType(Owner owner, String type, String tab) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM items WHERE owner_kind = ? AND owner_id = ? AND type = ?"
                + (tab == null ? "" : " AND tab = ?"))) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setString(3, type);
            if (tab != null) {
                ps.setString(4, tab);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Uploaded pictures waiting for an admin before they can be shared. */
    public List<ItemView> pendingReviews() throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT_ITEM
                + " WHERE i.type = 'image' AND json_extract(i.meta, '$.review') = 'pending' ORDER BY i.created_at LIMIT 50")) {
            return readItems(ps);
        }
    }

    /** Pressed flowers whose time in the press is up but are still marked as pressing. */
    public List<String> duePresses(Owner owner, long now) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM items WHERE owner_kind = ? AND owner_id = ? AND type = 'pressed'"
                + " AND json_extract(meta, '$.pressing') = 1 AND json_extract(meta, '$.readyAt') <= ?")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setLong(3, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    /** Admin restore by id, regardless of owner. */
    public boolean restoreAny(String itemId) throws SQLException {
        Optional<ItemView> item = get(itemId);
        if (item.isEmpty()) {
            throw new NoSuchItemException(itemId);
        }
        return restore(itemId, item.get().owner());
    }

    /** Record a first-time thing (region visited, NPC met). True only the very first time. */
    public boolean markSeen(String player, String kind, String key, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR IGNORE INTO seen (player, kind, key, first_at) VALUES (?,?,?,?)")) {
            ps.setString(1, player);
            ps.setString(2, kind);
            ps.setString(3, key);
            ps.setLong(4, now);
            boolean first = ps.executeUpdate() == 1;
            c.commit();
            return first;
        }
    }

    /**
     * Permanently remove one item and all its revisions. The ONLY delete in the plugin.
     * Called by {@code /log purge confirm}. Writes an audit row first.
     */
    public boolean purge(String itemId, String admin, long now) throws SQLException {
        Optional<ItemView> item = get(itemId);
        if (item.isEmpty()) {
            return false;
        }
        try {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO purge_audit (at, admin, item_id, owner, summary) VALUES (?,?,?,?,?)")) {
                ps.setLong(1, now);
                ps.setString(2, admin);
                ps.setString(3, itemId);
                ps.setString(4, item.get().owner().id());
                String text = item.get().text() == null ? "" : item.get().text();
                ps.setString(5, item.get().tab() + "/" + item.get().type() + ": "
                        + text.substring(0, Math.min(80, text.length())));
                ps.executeUpdate();
            }
            // PURGE-BEGIN: the only DELETE statements in the codebase.
            for (String sql : List.of("DELETE FROM revisions WHERE item_id = ?",
                    "DELETE FROM attachments WHERE item_id = ? OR sketch_id = ?",
                    "DELETE FROM items WHERE id = ?")) {
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, itemId);
                    if (sql.contains("sketch_id")) {
                        ps.setString(2, itemId);
                    }
                    ps.executeUpdate();
                }
            }
            // PURGE-END
            c.commit();
            return true;
        } catch (SQLException e) {
            c.rollback();
            throw e;
        }
    }

    // ---- reads ---------------------------------------------------------------------------

    private static final String SELECT_ITEM = """
            SELECT i.id, i.owner_kind, i.owner_id, i.tab, i.type, i.created_at, i.pintland_day, i.pintland_text,
                   i.world, i.x, i.y, i.z, i.region, i.head_rev, i.hidden_at, i.meta,
                   r.body, r.format, r.author,
                   EXISTS (SELECT 1 FROM revisions rc WHERE rc.item_id = i.id AND rc.conflict = 1) AS has_conflict
            FROM items i JOIN revisions r ON r.item_id = i.id AND r.rev = i.head_rev
            """;

    public Optional<ItemView> get(String itemId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT_ITEM + " WHERE i.id = ?")) {
            ps.setString(1, itemId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readItem(rs)) : Optional.empty();
            }
        }
    }

    /** A page of a tab, newest first. Hidden items appear only in the Trash listing. */
    public List<ItemView> list(Owner owner, String tab, int offset, int limit) throws SQLException {
        return list(owner, tab, offset, limit, false);
    }

    /** A page of a tab. {@code oldestFirst} suits a journal read front to back; the Log reads newest first. */
    public List<ItemView> list(Owner owner, String tab, int offset, int limit, boolean oldestFirst) throws SQLException {
        String order = oldestFirst ? "ASC" : "DESC";
        try (PreparedStatement ps = c.prepareStatement(SELECT_ITEM
                + " WHERE i.owner_kind = ? AND i.owner_id = ? AND i.tab = ? AND i.hidden_at IS NULL"
                + " ORDER BY i.created_at " + order + ", i.id LIMIT ? OFFSET ?")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setString(3, tab);
            ps.setInt(4, limit);
            ps.setInt(5, offset);
            return readItems(ps);
        }
    }

    /** Everything this owner has hidden, from any tab, most recently hidden first. */
    public List<ItemView> trash(Owner owner, int offset, int limit) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT_ITEM
                + " WHERE i.owner_kind = ? AND i.owner_id = ? AND i.hidden_at IS NOT NULL"
                + " ORDER BY i.hidden_at DESC, i.id LIMIT ? OFFSET ?")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setInt(3, limit);
            ps.setInt(4, offset);
            return readItems(ps);
        }
    }

    public int count(Owner owner, String tab, boolean trash) throws SQLException {
        String sql = trash
                ? "SELECT COUNT(*) FROM items WHERE owner_kind = ? AND owner_id = ? AND hidden_at IS NOT NULL"
                : "SELECT COUNT(*) FROM items WHERE owner_kind = ? AND owner_id = ? AND tab = ? AND hidden_at IS NULL";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            if (!trash) {
                ps.setString(3, tab);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /** Full history of one item, oldest first. */
    public List<RevisionView> revisions(String itemId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT rev, author, created_at, op_id, base_rev, conflict, format, body FROM revisions WHERE item_id = ? ORDER BY rev")) {
            ps.setString(1, itemId);
            List<RevisionView> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int base = rs.getInt(5);
                    out.add(new RevisionView(rs.getInt(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                            rs.wasNull() ? null : base, rs.getInt(6) == 1, rs.getString(7), rs.getBytes(8)));
                }
            }
            return out;
        }
    }

    public Set<String> seenKeys(String player, String kind) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT key FROM seen WHERE player = ? AND kind = ?")) {
            ps.setString(1, player);
            ps.setString(2, kind);
            Set<String> out = new HashSet<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
            return out;
        }
    }

    public Stats stats(Owner owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(DISTINCT i.id), COUNT(DISTINCT CASE WHEN i.hidden_at IS NOT NULL THEN i.id END),
                       COUNT(r.rev), COALESCE(SUM(LENGTH(r.body)), 0)
                FROM items i LEFT JOIN revisions r ON r.item_id = i.id
                WHERE i.owner_kind = ? AND i.owner_id = ?""")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new Stats(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getLong(4));
            }
        }
    }

    // ---- identity claims -------------------------------------------------------------------

    public enum ClaimOutcome { OK, ALREADY_CHOSE, TAKEN }

    /** The profile this player has chosen, if any ("new" for a blank journal). */
    public Optional<String> activeProfile(String player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT profile FROM identity_claims WHERE player = ? AND revoked_at IS NULL")) {
            ps.setString(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    /** Accounts that currently hold a Liquor King (not "new"). */
    public Set<String> kingAccounts() throws SQLException {
        Set<String> out = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT player FROM identity_claims WHERE revoked_at IS NULL AND profile <> 'new'");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }

    /** Liquor Kings currently claimed by someone. */
    public Set<String> takenProfiles() throws SQLException {
        Set<String> out = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT profile FROM identity_claims WHERE revoked_at IS NULL AND profile <> 'new'");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }

    /** The one-time choice. The database's unique indexes are the real lock, even under races. */
    public ClaimOutcome claim(String player, String profile, String by, long now) throws SQLException {
        if (activeProfile(player).isPresent()) {
            return ClaimOutcome.ALREADY_CHOSE;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO identity_claims (player, profile, claimed_at, claimed_by) VALUES (?,?,?,?)")) {
            ps.setString(1, player);
            ps.setString(2, profile);
            ps.setLong(3, now);
            ps.setString(4, by);
            ps.executeUpdate();
            c.commit();
            return ClaimOutcome.OK;
        } catch (SQLException e) {
            c.rollback();
            if (activeProfile(player).isPresent()) {
                return ClaimOutcome.ALREADY_CHOSE;
            }
            if (takenProfiles().contains(profile)) {
                return ClaimOutcome.TAKEN;
            }
            throw e;
        }
    }

    /** Admin reset: marks the claim revoked (kept for history). Returns the profile it was. */
    public Optional<String> revokeClaim(String player, String by, long now) throws SQLException {
        Optional<String> current = activeProfile(player);
        if (current.isEmpty()) {
            return current;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE identity_claims SET revoked_at = ?, revoked_by = ? WHERE player = ? AND revoked_at IS NULL")) {
            ps.setLong(1, now);
            ps.setString(2, by);
            ps.setString(3, player);
            ps.executeUpdate();
            c.commit();
        }
        return current;
    }

    /**
     * Search every visible tab: current text and titles, case-insensitive, newest first.
     * Hidden (Trash) items are left out; search the Trash tab by listing it.
     */
    public List<ItemView> search(Owner owner, String query, int limit) throws SQLException {
        return search(owner, query, limit, null, null, null, null);
    }

    /** Search, narrowed by tab, item types and a real-time range when given. Hidden tabs never match. */
    public List<ItemView> search(Owner owner, String query, int limit, String tab, List<String> types, Long from, Long to) throws SQLException {
        String like = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        StringBuilder sql = new StringBuilder(SELECT_ITEM
                + " WHERE i.owner_kind = ? AND i.owner_id = ? AND i.hidden_at IS NULL AND substr(i.tab, 1, 1) <> '_'"
                + " AND (CAST(r.body AS TEXT) LIKE ? ESCAPE ?"
                + "      OR COALESCE(json_extract(i.meta, '$.title'), '') LIKE ? ESCAPE ?"
                + "      OR COALESCE(i.pintland_text, '') LIKE ? ESCAPE ?)");
        if (tab != null) {
            sql.append(" AND i.tab = ?");
        }
        if (types != null && !types.isEmpty()) {
            sql.append(" AND i.type IN (").append("?,".repeat(types.size() - 1)).append("?)");
        }
        if (from != null) {
            sql.append(" AND i.created_at >= ?");
        }
        if (to != null) {
            sql.append(" AND i.created_at <= ?");
        }
        sql.append(" ORDER BY i.created_at DESC LIMIT ?");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int n = 1;
            String esc = String.valueOf((char) 92);
            ps.setString(n++, owner.kind());
            ps.setString(n++, owner.id());
            ps.setString(n++, like);
            ps.setString(n++, esc);
            ps.setString(n++, like);
            ps.setString(n++, esc);
            ps.setString(n++, like);
            ps.setString(n++, esc);
            if (tab != null) {
                ps.setString(n++, tab);
            }
            if (types != null) {
                for (String t : types) {
                    ps.setString(n++, t);
                }
            }
            if (from != null) {
                ps.setLong(n++, from);
            }
            if (to != null) {
                ps.setLong(n++, to);
            }
            ps.setInt(n, limit);
            return readItems(ps);
        }
    }

    /** Oldest timestamp among this owner's own (non-seeded) items, if they have any. */
    public Optional<Long> earliestCreated(Owner owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT MIN(created_at) FROM items WHERE owner_kind = ? AND owner_id = ? AND json_extract(meta, '$.seed') IS NULL")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            try (ResultSet rs = ps.executeQuery()) {
                long v = rs.next() ? rs.getLong(1) : 0;
                return rs.wasNull() ? Optional.empty() : Optional.of(v);
            }
        }
    }

    /** Ids of this owner's items that were seeded from a profile (any tab, hidden or not). */
    public List<String> seededItems(Owner owner, String profile) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id FROM items WHERE owner_kind = ? AND owner_id = ? AND json_extract(meta, '$.seed') = ?")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            ps.setString(3, profile);
            List<String> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
            return out;
        }
    }

    /** The stored bytes and format of one revision (0 = the newest). */
    public Optional<RevisionView> body(String itemId, int rev) throws SQLException {
        String sql = rev > 0
                ? "SELECT rev, author, created_at, op_id, base_rev, conflict, format, body FROM revisions WHERE item_id = ? AND rev = ?"
                : "SELECT r.rev, r.author, r.created_at, r.op_id, r.base_rev, r.conflict, r.format, r.body FROM revisions r JOIN items i ON i.id = r.item_id AND i.head_rev = r.rev WHERE r.item_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, itemId);
            if (rev > 0) {
                ps.setInt(2, rev);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                int base = rs.getInt(5);
                return Optional.of(new RevisionView(rs.getInt(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                        rs.wasNull() ? null : base, rs.getInt(6) == 1, rs.getString(7), rs.getBytes(8)));
            }
        }
    }

    /**
     * Set one presentation flag in an item's meta (for example a letter's "opened"). This is not
     * content: the item's text and revisions are untouched.
     */
    public void setMetaFlag(String itemId, String key, Object value) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE items SET meta = json_set(COALESCE(meta, '{}'), ?, json(?)) WHERE id = ?")) {
            ps.setString(1, "$." + key);
            ps.setString(2, com.google.gson.JsonParser.parseString(com.pintland.log.common.Json.GSON.toJson(value)).toString());
            ps.setString(3, itemId);
            ps.executeUpdate();
            c.commit();
        }
    }

    /** Every visible item of an owner, oldest first (export). */
    public List<ItemView> everything(Owner owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT_ITEM
                + " WHERE i.owner_kind = ? AND i.owner_id = ? ORDER BY i.created_at, i.id")) {
            ps.setString(1, owner.kind());
            ps.setString(2, owner.id());
            return readItems(ps);
        }
    }

    // ---- helpers -------------------------------------------------------------------------

    private Optional<WriteResult> findOp(String opId) throws SQLException {
        if (opId == null) {
            throw new SQLException("every write needs an op id");
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT item_id, rev, conflict FROM revisions WHERE op_id = ?")) {
            ps.setString(1, opId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new WriteResult(rs.getString(1), rs.getInt(2), rs.getInt(3) == 1, true));
                }
            }
        }
        return Optional.empty();
    }

    private int headRevFor(String itemId, Owner owner) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT head_rev, owner_kind, owner_id FROM items WHERE id = ?")) {
            ps.setString(1, itemId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new NoSuchItemException(itemId);
                }
                if (!rs.getString(2).equals(owner.kind()) || !rs.getString(3).equals(owner.id())) {
                    throw new NotOwnerException(itemId);
                }
                return rs.getInt(1);
            }
        }
    }

    private void insertRevision(String itemId, int rev, String author, long at, String opId, Integer baseRev,
                                boolean conflict, String format, byte[] body) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO revisions (item_id, rev, author, created_at, op_id, base_rev, conflict, format, body)
                VALUES (?,?,?,?,?,?,?,?,?)""")) {
            ps.setString(1, itemId);
            ps.setInt(2, rev);
            ps.setString(3, author);
            ps.setLong(4, at);
            ps.setString(5, opId);
            if (baseRev == null) {
                ps.setNull(6, Types.INTEGER);
            } else {
                ps.setInt(6, baseRev);
            }
            ps.setInt(7, conflict ? 1 : 0);
            ps.setString(8, format);
            ps.setBytes(9, body);
            ps.executeUpdate();
        }
    }

    private List<ItemView> readItems(PreparedStatement ps) throws SQLException {
        List<ItemView> out = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(readItem(rs));
            }
        }
        return out;
    }

    private static ItemView readItem(ResultSet rs) throws SQLException {
        long day = rs.getLong(7);
        Long pDay = rs.wasNull() ? null : day;
        Double x = getDouble(rs, 10), y = getDouble(rs, 11), z = getDouble(rs, 12);
        long hidden = rs.getLong(15);
        Long hiddenAt = rs.wasNull() ? null : hidden;
        String format = rs.getString(18);
        String text = FORMAT_TEXT.equals(format) ? new String(rs.getBytes(17), StandardCharsets.UTF_8) : null;
        return new ItemView(rs.getString(1), new Owner(rs.getString(2), rs.getString(3)), rs.getString(4),
                rs.getString(5), rs.getLong(6), pDay, rs.getString(8), rs.getString(9), x, y, z, rs.getString(13),
                rs.getInt(14), hiddenAt, text, rs.getInt(20) == 1, rs.getString(19), rs.getString(16));
    }

    private static Double getDouble(ResultSet rs, int col) throws SQLException {
        double v = rs.getDouble(col);
        return rs.wasNull() ? null : v;
    }

    private static void setLong(PreparedStatement ps, int i, Long v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.INTEGER);
        } else {
            ps.setLong(i, v);
        }
    }

    private static void setDouble(PreparedStatement ps, int i, Double v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.REAL);
        } else {
            ps.setDouble(i, v);
        }
    }
}
