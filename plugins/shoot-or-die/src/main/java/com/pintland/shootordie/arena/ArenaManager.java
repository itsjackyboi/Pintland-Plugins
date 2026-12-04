package com.pintland.shootordie.arena;

import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.game.GameState;
import com.pintland.shootordie.game.Match;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Level;

/** Owns arenas.yml, one Match per arena, and the player -> match index. */
public final class ArenaManager {

    private final ShootOrDiePlugin plugin;
    private final File file;
    private final Map<String, Arena> arenas = new TreeMap<>();
    private final Map<String, Match> matches = new HashMap<>();
    private final Map<UUID, Match> byPlayer = new HashMap<>();

    public ArenaManager(ShootOrDiePlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "arenas.yml");
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public void load() {
        arenas.clear();
        matches.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("arenas");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            try {
                Arena a = Arena.load(name, root.getConfigurationSection(name));
                arenas.put(key(name), a);
                matches.put(key(name), new Match(plugin, a));
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to load arena " + name, e);
            }
        }
        plugin.getLogger().info("Loaded " + arenas.size() + " arena(s).");
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        ConfigurationSection root = y.createSection("arenas");
        for (Arena a : arenas.values()) {
            if (!a.temporary()) a.save(root.createSection(a.name()));
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save arenas.yml", e);
        }
    }

    public Arena arena(String name) {
        return name == null ? null : arenas.get(key(name));
    }

    public Match match(String name) {
        return name == null ? null : matches.get(key(name));
    }

    public Collection<Arena> arenas() {
        return arenas.values();
    }

    public Collection<Match> matches() {
        return new ArrayList<>(matches.values());
    }

    public List<String> arenaNames() {
        List<String> names = new ArrayList<>();
        for (Arena a : arenas.values()) {
            if (!a.temporary()) names.add(a.name());
        }
        return names;
    }

    /** Adds an arena for one Game Night match. It is never saved and is removed with {@link #removeTemporary}. */
    public Match addTemporary(Arena a) {
        Match m = new Match(plugin, a);
        arenas.put(key(a.name()), a);
        matches.put(key(a.name()), m);
        return m;
    }

    public void removeTemporary(String name) {
        Arena a = arenas.get(key(name));
        if (a == null || !a.temporary()) return;
        arenas.remove(key(name));
        matches.remove(key(name));
    }

    public Arena create(String name, String world) {
        Arena a = new Arena(name, world);
        arenas.put(key(name), a);
        matches.put(key(name), new Match(plugin, a));
        save();
        return a;
    }

    public void delete(String name) {
        arenas.remove(key(name));
        matches.remove(key(name));
        save();
    }

    public Match matchOf(Player p) {
        return byPlayer.get(p.getUniqueId());
    }

    public Match matchOf(UUID id) {
        return byPlayer.get(id);
    }

    public void bind(UUID id, Match m) {
        byPlayer.put(id, m);
    }

    public void unbind(UUID id) {
        byPlayer.remove(id);
    }

    /** True if any arena has players or a running match (arenas.yml can't be reloaded then). */
    public boolean anyBusy() {
        for (Match m : matches.values()) {
            if (m.state() != GameState.WAITING || m.playerCount() > 0) return true;
        }
        return false;
    }

    public void stopAll() {
        for (Match m : matches()) {
            try {
                m.forceStop(false);
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Error stopping arena " + m.arena().name(), e);
            }
        }
    }
}
