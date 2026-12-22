package com.pintland.hungergames.arena;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Everything a round has changed in the world, kept in changes.yml so it is undone even after a crash:
 * <ul>
 *   <li>the original state of every block the round placed (chests, enchanting tables) or a player
 *       toggled (doors, trapdoors, gates, levers, buttons, anvils);</li>
 *   <li>which of those blocks the round spawned (their contents are wiped before they are removed);</li>
 *   <li>every item, arrow and experience orb the round created. Ones in unloaded chunks are removed the
 *       moment their chunk loads, however long that takes.</li>
 * </ul>
 * Nothing else is ever touched: the city's own chests, item frames and dropped items are never in here.
 */
public final class WorldChanges {

    public record Key(String world, long pos) {
        public static Key of(Block b) {
            return new Key(b.getWorld().getName(), Pos.pack(b.getX(), b.getY(), b.getZ()));
        }
    }

    private final File file;
    private final Logger log;
    private final Map<Key, String> originals = new LinkedHashMap<>();
    private final Set<Key> spawned = new HashSet<>();
    private final Map<UUID, String> entities = new HashMap<>();
    private final Set<UUID> orphans = new HashSet<>(); // tracked entities in chunks that weren't loaded
    private boolean dirty;

    public WorldChanges(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "changes.yml");
        this.log = log;
        load();
    }

    // ------------------------------------------------------------------ recording

    /** Remembers how a block looks now, the first time the round is about to change it. */
    public void rememberOriginal(Block b) {
        if (originals.putIfAbsent(Key.of(b), b.getBlockData().getAsString()) == null) dirty = true;
    }

    /** Places a block the round owns (a loot chest or enchanting table), remembering what was there. */
    public void place(Block b, BlockData data) {
        rememberOriginal(b);
        spawned.add(Key.of(b));
        dirty = true;
        b.setBlockData(data, false);
    }

    public boolean isSpawned(Block b) {
        return !spawned.isEmpty() && spawned.contains(Key.of(b));
    }

    /** Removes one spawned block straight away (used when a supply drop can't be filled). */
    public void unplace(Block b) {
        Key k = Key.of(b);
        if (!spawned.remove(k)) return;
        restoreBlock(k, originals.remove(k));
        dirty = true;
    }

    public void track(Entity e) {
        entities.put(e.getUniqueId(), e.getWorld().getName());
        dirty = true;
    }

    public boolean isTracked(UUID id) {
        return entities.containsKey(id) || orphans.contains(id);
    }

    public void untrack(UUID id) {
        if (entities.remove(id) != null) dirty = true;
    }

    public boolean hasRoundChanges() {
        return !originals.isEmpty() || !entities.isEmpty();
    }

    // ------------------------------------------------------------------ undoing

    /** Puts every recorded block back and removes every tracked entity. Main thread only. */
    public void restoreAll() {
        // Empty the spawned chests first so nothing spills when they turn back into air.
        for (Key k : spawned) {
            World w = Bukkit.getWorld(k.world);
            if (w == null) continue;
            Block b = block(w, k.pos);
            if (b.getState(false) instanceof Container c) c.getInventory().clear();
        }
        int blocks = 0;
        for (Map.Entry<Key, String> e : originals.entrySet()) {
            if (restoreBlock(e.getKey(), e.getValue())) blocks++;
        }
        int removed = 0;
        for (UUID id : List.copyOf(entities.keySet())) { // removing one untracks it
            Entity en = Bukkit.getEntity(id);
            if (en != null) {
                en.remove();
                removed++;
            } else {
                orphans.add(id);
            }
        }
        if (blocks + removed > 0 || !orphans.isEmpty()) {
            log.info("Round cleanup: " + blocks + " block(s) restored, " + removed + " item(s)/arrow(s) removed"
                    + (orphans.isEmpty() ? "." : ", " + orphans.size() + " more will be removed when their chunks load."));
        }
        originals.clear();
        spawned.clear();
        entities.clear();
        dirty = true;
        save();
    }

    private boolean restoreBlock(Key k, String data) {
        World w = Bukkit.getWorld(k.world);
        if (w == null || data == null) {
            log.warning("Couldn't restore block at " + Pos.format(k.pos) + " in '" + k.world + "' (world not loaded).");
            return false;
        }
        try {
            BlockData original = Bukkit.createBlockData(data);
            Material m = original.getMaterial();
            // Levers and buttons update their redstone so doors or lamps they power go back too.
            boolean physics = m == Material.LEVER || Tag.BUTTONS.isTagged(m);
            block(w, k.pos).setBlockData(original, physics);
            return true;
        } catch (IllegalArgumentException ex) {
            log.warning("Couldn't restore block at " + Pos.format(k.pos) + ": " + ex.getMessage());
            return false;
        }
    }

    /** Of the entities that just loaded, the ones an earlier cleanup couldn't reach. They must be removed now. */
    public List<Entity> takeOrphans(List<Entity> loaded) {
        List<Entity> gone = new ArrayList<>();
        if (orphans.isEmpty()) return gone;
        for (Entity e : loaded) {
            if (orphans.remove(e.getUniqueId())) {
                gone.add(e);
                dirty = true;
            }
        }
        return gone;
    }

    private static Block block(World w, long pos) {
        return w.getBlockAt(Pos.x(pos), Pos.y(pos), Pos.z(pos));
    }

    // ------------------------------------------------------------------ disk

    public void saveIfDirty() {
        if (dirty) save();
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<Key, String> e : originals.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", e.getKey().world);
            m.put("pos", e.getKey().pos);
            m.put("data", e.getValue());
            m.put("spawned", spawned.contains(e.getKey()));
            list.add(m);
        }
        y.set("blocks", list);
        y.set("entities", entities.keySet().stream().map(UUID::toString).toList());
        y.set("orphans", orphans.stream().map(UUID::toString).toList());
        try {
            y.save(file);
            dirty = false;
        } catch (IOException e) {
            log.warning("Couldn't save changes.yml: " + e.getMessage());
        }
    }

    private void load() {
        if (!file.isFile()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (Map<?, ?> m : y.getMapList("blocks")) {
            if (!(m.get("pos") instanceof Number pos)) continue;
            Key k = new Key(String.valueOf(m.get("world")), pos.longValue());
            originals.put(k, String.valueOf(m.get("data")));
            if (Boolean.TRUE.equals(m.get("spawned"))) spawned.add(k);
        }
        for (String s : y.getStringList("entities")) {
            try {
                entities.put(UUID.fromString(s), "");
            } catch (IllegalArgumentException ignored) {
            }
        }
        for (String s : y.getStringList("orphans")) {
            try {
                orphans.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }
}
