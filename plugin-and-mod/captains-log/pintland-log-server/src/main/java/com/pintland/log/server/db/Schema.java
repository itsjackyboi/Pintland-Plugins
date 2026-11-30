package com.pintland.log.server.db;

import java.util.List;

/** Table definitions. Explained in docs/DESIGN.md section 3. Migrations only ever add. */
final class Schema {
    private Schema() {}

    static final List<String> V1 = List.of(
            """
            CREATE TABLE items (
              id            TEXT PRIMARY KEY,
              owner_kind    TEXT NOT NULL,
              owner_id      TEXT NOT NULL,
              tab           TEXT NOT NULL,
              type          TEXT NOT NULL,
              created_at    INTEGER NOT NULL,
              pintland_day  INTEGER,
              pintland_text TEXT,
              world TEXT, x REAL, y REAL, z REAL, region TEXT,
              head_rev      INTEGER NOT NULL,
              hidden_at     INTEGER,
              hidden_by     TEXT,
              meta          TEXT
            )""",
            "CREATE INDEX items_owner_tab ON items (owner_kind, owner_id, tab, created_at)",
            """
            CREATE TABLE revisions (
              item_id    TEXT NOT NULL REFERENCES items(id),
              rev        INTEGER NOT NULL,
              author     TEXT NOT NULL,
              created_at INTEGER NOT NULL,
              op_id      TEXT NOT NULL UNIQUE,
              base_rev   INTEGER,
              conflict   INTEGER NOT NULL DEFAULT 0,
              format     TEXT NOT NULL,
              body       BLOB NOT NULL,
              PRIMARY KEY (item_id, rev)
            )""",
            "CREATE TABLE attachments (item_id TEXT NOT NULL, sketch_id TEXT NOT NULL, added_at INTEGER NOT NULL, removed_at INTEGER)",
            "CREATE TABLE seen (player TEXT NOT NULL, kind TEXT NOT NULL, key TEXT NOT NULL, first_at INTEGER NOT NULL, PRIMARY KEY (player, kind, key))",
            "CREATE TABLE route_days (player TEXT NOT NULL, real_date TEXT NOT NULL, pintland_day INTEGER, world TEXT NOT NULL, points BLOB, PRIMARY KEY (player, real_date, world))",
            "CREATE TABLE crews (id TEXT PRIMARY KEY, name TEXT NOT NULL, created_by TEXT NOT NULL, created_at INTEGER NOT NULL)",
            "CREATE TABLE crew_members (crew_id TEXT NOT NULL, player TEXT NOT NULL, role TEXT NOT NULL, joined_at INTEGER NOT NULL, left_at INTEGER)",
            "CREATE TABLE player_settings (player TEXT PRIMARY KEY, json TEXT NOT NULL)",
            "CREATE TABLE purge_audit (at INTEGER NOT NULL, admin TEXT NOT NULL, item_id TEXT NOT NULL, owner TEXT NOT NULL, summary TEXT)"
    );

    /**
     * v2: which Liquor King (or "new" sailor) each account chose. Append-only: an admin reset
     * sets revoked_at rather than deleting the row. The partial unique indexes make a King
     * claimable by one account at a time, and an account hold one active claim.
     */
    static final List<String> V2 = List.of(
            """
            CREATE TABLE identity_claims (
              player     TEXT NOT NULL,
              profile    TEXT NOT NULL,
              claimed_at INTEGER NOT NULL,
              claimed_by TEXT NOT NULL,
              revoked_at INTEGER,
              revoked_by TEXT
            )""",
            "CREATE UNIQUE INDEX identity_active_player ON identity_claims (player) WHERE revoked_at IS NULL",
            "CREATE UNIQUE INDEX identity_active_profile ON identity_claims (profile) WHERE revoked_at IS NULL AND profile <> 'new'"
    );

    /** v3: crews' invitations, player-made cosmetics, and GM-recorded lore events (route maps). */
    static final List<String> V3 = List.of(
            "CREATE TABLE crew_invites (crew_id TEXT NOT NULL, player TEXT NOT NULL, invited_by TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (crew_id, player))",
            """
            CREATE TABLE cosmetics (
              id TEXT PRIMARY KEY, author TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL, png BLOB NOT NULL,
              status TEXT NOT NULL, created_at INTEGER NOT NULL, reviewed_by TEXT, reviewed_at INTEGER
            )""",
            "CREATE TABLE cosmetic_owners (cosmetic_id TEXT NOT NULL, player TEXT NOT NULL, granted_by TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (cosmetic_id, player))",
            "CREATE TABLE lore_events (id TEXT PRIMARY KEY, title TEXT NOT NULL, started_at INTEGER, stopped_at INTEGER, started_by TEXT)",
            "CREATE TABLE lore_points (event_id TEXT NOT NULL, player TEXT NOT NULL, at INTEGER NOT NULL, world TEXT NOT NULL, x INTEGER NOT NULL, z INTEGER NOT NULL)",
            "CREATE INDEX lore_points_event ON lore_points (event_id, player, at)",
            "CREATE TABLE lore_stops (event_id TEXT NOT NULL, label TEXT NOT NULL, kind TEXT NOT NULL, player TEXT, world TEXT NOT NULL, x INTEGER NOT NULL, z INTEGER NOT NULL, at INTEGER NOT NULL)"
    );

    /** v4: every move of an item between tabs (players can delete and add tabs; nothing is lost). */
    static final List<String> V4 = List.of(
            "CREATE TABLE item_moves (item_id TEXT NOT NULL, from_tab TEXT NOT NULL, to_tab TEXT NOT NULL, at INTEGER NOT NULL, by TEXT NOT NULL)",
            "CREATE INDEX item_moves_item ON item_moves (item_id, at)"
    );

    /**
     * v5 (0.4.0): the Sketches tab is retired; its pages move to the Gallery ("photos"). Every move
     * is recorded in item_moves, like any other.
     */
    static final List<String> V5 = List.of(
            "INSERT INTO item_moves (item_id, from_tab, to_tab, at, by) SELECT id, 'sketches', 'photos', CAST(strftime('%s','now') AS INTEGER) * 1000, 'upgrade-0.4.0' FROM items WHERE tab = 'sketches'",
            "UPDATE items SET tab = 'photos' WHERE tab = 'sketches'",
            "CREATE TABLE bottles (id TEXT PRIMARY KEY, sender TEXT NOT NULL, item_id TEXT NOT NULL, world TEXT NOT NULL, ox INTEGER NOT NULL, oz INTEGER NOT NULL, x INTEGER, y INTEGER, z INTEGER, thrown_at INTEGER NOT NULL, moved_at INTEGER, found_by TEXT, found_at INTEGER)",
            "CREATE TABLE stickers_owned (player TEXT NOT NULL, sticker TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY (player, sticker))",
            "CREATE TABLE lecterns (world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, owner TEXT NOT NULL, items TEXT NOT NULL, placed_at INTEGER NOT NULL, PRIMARY KEY (world, x, y, z))"
    );
}
