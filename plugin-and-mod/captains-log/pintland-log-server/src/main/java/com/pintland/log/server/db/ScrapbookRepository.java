package com.pintland.log.server.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Settings, ship's-log crews, player-made cosmetics and GM-recorded lore events. Same database
 * thread and connection as {@link LogRepository}; no Bukkit types, so it is unit tested.
 */
public final class ScrapbookRepository {

    private final Connection c;

    public ScrapbookRepository(Database db) {
        this.c = db.connection();
    }

    // ---- settings ----------------------------------------------------------------------------

    public Optional<String> settings(String player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT json FROM player_settings WHERE player = ?")) {
            ps.setString(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    public void saveSettings(String player, String json) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO player_settings (player, json) VALUES (?, ?) ON CONFLICT(player) DO UPDATE SET json = excluded.json")) {
            ps.setString(1, player);
            ps.setString(2, json);
            ps.executeUpdate();
            c.commit();
        }
    }

    // ---- crews -------------------------------------------------------------------------------

    public record Crew(String id, String name, List<String> members) {}

    public String createCrew(String name, String founder, long now) throws SQLException {
        String id = UUID.randomUUID().toString().substring(0, 8);
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO crews (id, name, created_by, created_at) VALUES (?,?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, name);
            ps.setString(3, founder);
            ps.setLong(4, now);
            ps.executeUpdate();
        }
        addMember(id, founder, "captain", now);
        c.commit();
        return id;
    }

    private void addMember(String crew, String player, String role, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO crew_members (crew_id, player, role, joined_at) VALUES (?,?,?,?)")) {
            ps.setString(1, crew);
            ps.setString(2, player);
            ps.setString(3, role);
            ps.setLong(4, now);
            ps.executeUpdate();
        }
    }

    public boolean isMember(String crew, String player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM crew_members WHERE crew_id = ? AND player = ? AND left_at IS NULL")) {
            ps.setString(1, crew);
            ps.setString(2, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void invite(String crew, String player, String by, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR REPLACE INTO crew_invites (crew_id, player, invited_by, at) VALUES (?,?,?,?)")) {
            ps.setString(1, crew);
            ps.setString(2, player);
            ps.setString(3, by);
            ps.setLong(4, now);
            ps.executeUpdate();
            c.commit();
        }
    }

    /** Join a crew you were invited to. Returns false if there is no invitation. */
    public boolean join(String crew, String player, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM crew_invites WHERE crew_id = ? AND player = ?")) {
            ps.setString(1, crew);
            ps.setString(2, player);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
            }
        }
        if (!isMember(crew, player)) {
            addMember(crew, player, "hand", now);
        }
        c.commit(); // the invitation row stays (nothing but purge ever deletes); membership is what counts
        return true;
    }

    /** Leave a crew. What you wrote stays in the crew's log. */
    public void leave(String crew, String player, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE crew_members SET left_at = ? WHERE crew_id = ? AND player = ? AND left_at IS NULL")) {
            ps.setLong(1, now);
            ps.setString(2, crew);
            ps.setString(3, player);
            ps.executeUpdate();
            c.commit();
        }
    }

    public List<Crew> crewsOf(String player) throws SQLException {
        List<Crew> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT c.id, c.name FROM crews c JOIN crew_members m ON m.crew_id = c.id WHERE m.player = ? AND m.left_at IS NULL ORDER BY c.name")) {
            ps.setString(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Crew(rs.getString(1), rs.getString(2), members(rs.getString(1))));
                }
            }
        }
        return out;
    }

    public List<Crew> invitesOf(String player) throws SQLException {
        List<Crew> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT c.id, c.name FROM crews c JOIN crew_invites i ON i.crew_id = c.id WHERE i.player = ?"
                        + " AND NOT EXISTS (SELECT 1 FROM crew_members m WHERE m.crew_id = c.id AND m.player = i.player AND m.left_at IS NULL)")) {
            ps.setString(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Crew(rs.getString(1), rs.getString(2), members(rs.getString(1))));
                }
            }
        }
        return out;
    }

    public List<String> members(String crew) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT player FROM crew_members WHERE crew_id = ? AND left_at IS NULL ORDER BY joined_at")) {
            ps.setString(1, crew);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    // ---- cosmetics ---------------------------------------------------------------------------

    public record CosmeticRow(String id, String author, String kind, String name, String status, byte[] png) {}

    public String saveCosmetic(String author, String kind, String name, byte[] png, String status, long now) throws SQLException {
        String id = UUID.randomUUID().toString().substring(0, 12);
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO cosmetics (id, author, kind, name, png, status, created_at) VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, author);
            ps.setString(3, kind);
            ps.setString(4, name);
            ps.setBytes(5, png);
            ps.setString(6, status);
            ps.setLong(7, now);
            ps.executeUpdate();
        }
        grantCosmetic(id, author, author, now);
        return id;
    }

    public void grantCosmetic(String id, String player, String by, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR IGNORE INTO cosmetic_owners (cosmetic_id, player, granted_by, at) VALUES (?,?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, player);
            ps.setString(3, by);
            ps.setLong(4, now);
            ps.executeUpdate();
            c.commit();
        }
    }

    public Optional<CosmeticRow> cosmetic(String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id, author, kind, name, status, png FROM cosmetics WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(row(rs)) : Optional.empty();
            }
        }
    }

    /** What a player can use: everything they own, plus everything public. */
    public List<CosmeticRow> cosmeticsFor(String player) throws SQLException {
        List<CosmeticRow> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT DISTINCT c.id, c.author, c.kind, c.name, c.status, NULL FROM cosmetics c
                LEFT JOIN cosmetic_owners o ON o.cosmetic_id = c.id AND o.player = ?
                WHERE o.player IS NOT NULL OR c.status = 'public' ORDER BY c.created_at""")) {
            ps.setString(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(row(rs));
                }
            }
        }
        return out;
    }

    public boolean owns(String id, String player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM cosmetic_owners WHERE cosmetic_id = ? AND player = ?")) {
            ps.setString(1, id);
            ps.setString(2, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public List<CosmeticRow> pendingCosmetics() throws SQLException {
        List<CosmeticRow> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id, author, kind, name, status, NULL FROM cosmetics WHERE status = 'pending' ORDER BY created_at")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(row(rs));
                }
            }
        }
        return out;
    }

    public void setCosmeticStatus(String id, String status, String by, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cosmetics SET status = ?, reviewed_by = ?, reviewed_at = ? WHERE id = ?")) {
            ps.setString(1, status);
            ps.setString(2, by);
            ps.setLong(3, now);
            ps.setString(4, id);
            ps.executeUpdate();
            c.commit();
        }
    }

    private static CosmeticRow row(ResultSet rs) throws SQLException {
        return new CosmeticRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBytes(6));
    }

    // ---- lore events (GM-recorded Concepts, for route maps) --------------------------------------

    public record Point(String player, long at, String world, int x, int z) {}

    public record Stop(String label, String kind, String player, String world, int x, int z, long at) {}

    public void startEvent(String id, String title, String by, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO lore_events (id, title, started_at, started_by) VALUES (?,?,?,?)
                ON CONFLICT(id) DO UPDATE SET title = excluded.title, started_at = excluded.started_at, stopped_at = NULL""")) {
            ps.setString(1, id);
            ps.setString(2, title);
            ps.setLong(3, now);
            ps.setString(4, by);
            ps.executeUpdate();
            c.commit();
        }
    }

    public void stopEvent(String id, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE lore_events SET stopped_at = ? WHERE id = ?")) {
            ps.setLong(1, now);
            ps.setString(2, id);
            ps.executeUpdate();
            c.commit();
        }
    }

    public Optional<String> eventTitle(String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT title FROM lore_events WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    public void addPoints(String event, List<Point> points) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO lore_points (event_id, player, at, world, x, z) VALUES (?,?,?,?,?,?)")) {
            for (Point p : points) {
                ps.setString(1, event);
                ps.setString(2, p.player());
                ps.setLong(3, p.at());
                ps.setString(4, p.world());
                ps.setInt(5, p.x());
                ps.setInt(6, p.z());
                ps.addBatch();
            }
            ps.executeBatch();
            c.commit();
        }
    }

    public void addStop(String event, Stop s) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO lore_stops (event_id, label, kind, player, world, x, z, at) VALUES (?,?,?,?,?,?,?,?)")) {
            ps.setString(1, event);
            ps.setString(2, s.label());
            ps.setString(3, s.kind());
            ps.setString(4, s.player());
            ps.setString(5, s.world());
            ps.setInt(6, s.x());
            ps.setInt(7, s.z());
            ps.setLong(8, s.at());
            ps.executeUpdate();
            c.commit();
        }
    }

    public List<Point> points(String event) throws SQLException {
        List<Point> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT player, at, world, x, z FROM lore_points WHERE event_id = ? ORDER BY player, at")) {
            ps.setString(1, event);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Point(rs.getString(1), rs.getLong(2), rs.getString(3), rs.getInt(4), rs.getInt(5)));
                }
            }
        }
        return out;
    }

    public List<Stop> stops(String event) throws SQLException {
        List<Stop> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT label, kind, player, world, x, z, at FROM lore_stops WHERE event_id = ? ORDER BY at")) {
            ps.setString(1, event);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Stop(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getLong(7)));
                }
            }
        }
        return out;
    }

    /** Everyone who has recorded points in an event. */
    public Set<String> participants(String event) throws SQLException {
        Set<String> out = new LinkedHashSet<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT DISTINCT player FROM lore_points WHERE event_id = ?")) {
            ps.setString(1, event);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }
}
