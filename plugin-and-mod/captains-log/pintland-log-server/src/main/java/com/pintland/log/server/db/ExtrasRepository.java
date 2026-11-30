package com.pintland.log.server.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Bottles at sea, stickers collected, books on lecterns. DB thread only. */
public final class ExtrasRepository {

    private final Connection c;

    public ExtrasRepository(Database db) {
        this.c = db.connection();
    }

    // ---- bottles ---------------------------------------------------------------------------------

    public record Bottle(String id, String sender, String itemId, String world, int ox, int oz, Integer x, Integer y, Integer z,
                         long thrownAt, Long movedAt) {}

    public void addBottle(String id, String sender, String itemId, String world, int ox, int oz, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO bottles (id, sender, item_id, world, ox, oz, thrown_at) VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, sender);
            ps.setString(3, itemId);
            ps.setString(4, world);
            ps.setInt(5, ox);
            ps.setInt(6, oz);
            ps.setLong(7, now);
            ps.executeUpdate();
            c.commit();
        }
    }

    public void placeBottle(String id, int x, int y, int z, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE bottles SET x = ?, y = ?, z = ?, moved_at = ? WHERE id = ?")) {
            ps.setInt(1, x);
            ps.setInt(2, y);
            ps.setInt(3, z);
            ps.setLong(4, now);
            ps.setString(5, id);
            ps.executeUpdate();
            c.commit();
        }
    }

    /** Marks it found; false if someone else already did. */
    public boolean findBottle(String id, String finder, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE bottles SET found_by = ?, found_at = ? WHERE id = ? AND found_by IS NULL")) {
            ps.setString(1, finder);
            ps.setLong(2, now);
            ps.setString(3, id);
            boolean ok = ps.executeUpdate() == 1;
            c.commit();
            return ok;
        }
    }

    public List<Bottle> bottlesAtSea() throws SQLException {
        List<Bottle> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id, sender, item_id, world, ox, oz, x, y, z, thrown_at, moved_at FROM bottles WHERE found_by IS NULL");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new Bottle(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5), rs.getInt(6),
                        (Integer) rs.getObject(7), (Integer) rs.getObject(8), (Integer) rs.getObject(9), rs.getLong(10),
                        rs.getObject(11) == null ? null : rs.getLong(11)));
            }
        }
        return out;
    }

    public Optional<Bottle> bottle(String id) throws SQLException {
        for (Bottle b : bottlesAtSea()) {
            if (b.id().equals(id)) {
                return Optional.of(b);
            }
        }
        return Optional.empty();
    }

    // ---- stickers ----------------------------------------------------------------------------------

    public void addSticker(String player, String sticker, int delta) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO stickers_owned (player, sticker, count) VALUES (?,?,?) "
                + "ON CONFLICT(player, sticker) DO UPDATE SET count = MAX(0, count + excluded.count)")) {
            ps.setString(1, player);
            ps.setString(2, sticker);
            ps.setInt(3, delta);
            ps.executeUpdate();
            c.commit();
        }
    }

    public Map<String, Integer> stickers(String player) throws SQLException {
        Map<String, Integer> out = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT sticker, count FROM stickers_owned WHERE player = ? AND count > 0 ORDER BY sticker")) {
            ps.setString(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.put(rs.getString(1), rs.getInt(2));
                }
            }
        }
        return out;
    }

    // ---- lecterns ------------------------------------------------------------------------------------

    public record Lectern(String world, int x, int y, int z, String owner, List<String> items) {}

    public void putLectern(Lectern l, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO lecterns (world, x, y, z, owner, items, placed_at) VALUES (?,?,?,?,?,?,?) "
                + "ON CONFLICT(world, x, y, z) DO UPDATE SET owner = excluded.owner, items = excluded.items, placed_at = excluded.placed_at")) {
            ps.setString(1, l.world());
            ps.setInt(2, l.x());
            ps.setInt(3, l.y());
            ps.setInt(4, l.z());
            ps.setString(5, l.owner());
            ps.setString(6, String.join(",", l.items()));
            ps.setLong(7, now);
            ps.executeUpdate();
            c.commit();
        }
    }

    public Optional<Lectern> lectern(String world, int x, int y, int z) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT owner, items FROM lecterns WHERE world = ? AND x = ? AND y = ? AND z = ?")) {
            ps.setString(1, world);
            ps.setInt(2, x);
            ps.setInt(3, y);
            ps.setInt(4, z);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && !rs.getString(2).isEmpty() ? Optional.of(new Lectern(world, x, y, z, rs.getString(1), List.of(rs.getString(2).split(",")))) : Optional.empty();
            }
        }
    }

    /**
     * The lectern is taken back. The record is emptied, not removed (nothing in this plugin is
     * ever deleted outside /log purge); the pages themselves never left the owner's book.
     */
    public void clearLectern(String world, int x, int y, int z) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE lecterns SET items = '' WHERE world = ? AND x = ? AND y = ? AND z = ?")) {
            ps.setString(1, world);
            ps.setInt(2, x);
            ps.setInt(3, y);
            ps.setInt(4, z);
            ps.executeUpdate();
            c.commit();
        }
    }

    // ---- time capsules ---------------------------------------------------------------------------------

    /** This owner's sealed capsules whose day has come. */
    public List<String> dueCapsules(String player, long now, long today) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM items WHERE owner_kind = 'player' AND owner_id = ? "
                + "AND json_extract(meta, '$.sealed') = 1 AND (json_extract(meta, '$.sealedUntil') <= ? OR json_extract(meta, '$.sealedUntilDay') <= ?)")) {
            ps.setString(1, player);
            ps.setLong(2, now);
            ps.setLong(3, today);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }
}
