package com.pintland.hungergames.game;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/** The players added with /hg add, by UUID. Saved to roster.yml so it survives restarts. */
public final class Roster {

    private final File file;
    private final Logger log;
    private final Set<UUID> ids = new LinkedHashSet<>();

    public Roster(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "roster.yml");
        this.log = log;
        for (String s : YamlConfiguration.loadConfiguration(file).getStringList("players")) {
            try {
                ids.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
                log.warning("Bad UUID in roster.yml: " + s);
            }
        }
    }

    public Set<UUID> ids() {
        return Set.copyOf(ids);
    }

    public boolean add(UUID id) {
        boolean changed = ids.add(id);
        if (changed) save();
        return changed;
    }

    public boolean remove(UUID id) {
        boolean changed = ids.remove(id);
        if (changed) save();
        return changed;
    }

    public void clear() {
        ids.clear();
        save();
    }

    public List<String> names() {
        return ids.stream().map(Roster::name).toList();
    }

    public static String name(UUID id) {
        OfflinePlayer p = Bukkit.getOfflinePlayer(id);
        return p.getName() != null ? p.getName() : id.toString();
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("players", ids.stream().map(UUID::toString).toList());
        try {
            y.save(file);
        } catch (IOException e) {
            log.warning("Couldn't save roster.yml: " + e.getMessage());
        }
    }
}
