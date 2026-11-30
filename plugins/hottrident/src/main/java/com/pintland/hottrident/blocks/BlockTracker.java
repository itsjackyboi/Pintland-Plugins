package com.pintland.hottrident.blocks;

import com.pintland.hottrident.HotTridentPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Tracks every block placed during a match, with the block that was there before.
 * Saved to placed-blocks.yml so a crash/restart still restores the arena on next enable.
 */
public final class BlockTracker {

    private record Entry(long id, String arena, String world, int x, int y, int z, String original, Material placed) {
        String key() { return key(world, x, y, z); }
        static String key(String w, int x, int y, int z) { return w + ";" + x + ";" + y + ";" + z; }
    }

    private final HotTridentPlugin plugin;
    private final File file;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private long nextId = 1;
    private boolean dirty;

    public BlockTracker(HotTridentPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "placed-blocks.yml");
    }

    /** Record a placement and schedule its automatic removal. */
    public void track(String arena, Block block, BlockState replaced, Material placed, int removeAfterTicks) {
        String key = Entry.key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        Entry existing = entries.get(key);
        Entry e = new Entry(nextId++, arena, block.getWorld().getName(), block.getX(), block.getY(), block.getZ(),
                existing != null ? existing.original() : replaced.getBlockData().getAsString(), placed);
        entries.put(key, e);
        dirty = true;
        saveNow(); // placements are rare enough; write immediately so a crash can't lose one
        long id = e.id();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Entry cur = entries.get(key);
            if (cur != null && cur.id() == id) restore(cur);
        }, Math.max(1, removeAfterTicks));
    }

    public boolean isTracked(Block b) {
        return entries.containsKey(Entry.key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()));
    }

    public void restoreArena(String arena) {
        for (Entry e : new ArrayList<>(entries.values())) {
            if (e.arena().equalsIgnoreCase(arena)) restore(e);
        }
        saveIfDirty();
    }

    public void restoreAll() {
        for (Entry e : new ArrayList<>(entries.values())) restore(e);
        saveIfDirty();
    }

    private void restore(Entry e) {
        World w = Bukkit.getWorld(e.world());
        if (w == null) return; // keep it; restored when the world is loaded and the plugin restarts
        entries.remove(e.key());
        dirty = true;
        try {
            Block b = w.getBlockAt(e.x(), e.y(), e.z());
            // Only undo it if our block is still there (don't overwrite something someone else built).
            if (b.getType() == e.placed()) b.setBlockData(Bukkit.createBlockData(e.original()), false);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Could not restore block at " + e.key(), ex);
        }
    }

    public void load() {
        entries.clear();
        if (!file.isFile()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("blocks");
        if (root == null) return;
        for (String k : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(k);
            if (s == null) continue;
            Material placed = Material.matchMaterial(s.getString("placed", ""));
            if (placed == null) continue;
            Entry e = new Entry(nextId++, s.getString("arena", ""), s.getString("world", ""),
                    s.getInt("x"), s.getInt("y"), s.getInt("z"), s.getString("original", "minecraft:air"), placed);
            entries.put(e.key(), e);
        }
        if (!entries.isEmpty()) plugin.getLogger().info("Restoring " + entries.size() + " block(s) left over from a previous run.");
    }

    public void saveIfDirty() {
        if (dirty) saveNow();
    }

    public void saveNow() {
        YamlConfiguration y = new YamlConfiguration();
        ConfigurationSection root = y.createSection("blocks");
        int i = 0;
        List<Entry> list = new ArrayList<>(entries.values());
        for (Entry e : list) {
            ConfigurationSection s = root.createSection(String.valueOf(i++));
            s.set("arena", e.arena());
            s.set("world", e.world());
            s.set("x", e.x());
            s.set("y", e.y());
            s.set("z", e.z());
            s.set("original", e.original());
            s.set("placed", e.placed().name());
        }
        try {
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not save placed-blocks.yml", ex);
        }
    }
}
