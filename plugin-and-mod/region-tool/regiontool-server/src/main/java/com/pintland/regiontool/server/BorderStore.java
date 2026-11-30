package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Neighbours;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Each region's neighbour toggle from the overlay, kept in {@code borders.yml}:
 * <pre>
 * worlds:
 *   world:
 *     tavern_gilded: off   # never a neighbour, whatever its priority
 *     old_wall: on         # always a neighbour
 * </pre>
 * Regions not listed are "auto": a neighbour when their priority matches the region being made.
 */
public final class BorderStore {

    private final JavaPlugin plugin;
    private final File file;
    private YamlConfiguration yaml = new YamlConfiguration();

    public BorderStore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "borders.yml");
    }

    public void load() {
        yaml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
    }

    /** "auto", "on" or "off". Region ids are matched without case, like WorldGuard does. */
    public String get(String world, String regionId) {
        return Neighbours.normalise(yaml.getString(path(world, regionId)));
    }

    public void set(String world, String regionId, String border) {
        String b = Neighbours.normalise(border);
        yaml.set(path(world, regionId), Neighbours.AUTO.equals(b) ? null : b);
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save borders.yml: " + e.getMessage());
        }
    }

    public int count() {
        ConfigurationSection worlds = yaml.getConfigurationSection("worlds");
        if (worlds == null) return 0;
        int n = 0;
        for (String w : worlds.getKeys(false)) {
            ConfigurationSection s = worlds.getConfigurationSection(w);
            if (s != null) n += s.getKeys(false).size();
        }
        return n;
    }

    private static String path(String world, String regionId) {
        // YAML paths use '.', which WorldGuard ids can't contain, so ids are safe as keys
        return "worlds." + world + "." + regionId.toLowerCase(Locale.ROOT);
    }
}
