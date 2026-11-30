package com.pintland.horror.roster;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/** The hidden roster, keyed by UUID and saved to roster.yml after every change. */
public final class Roster {

    private final File file;
    private final Logger log;
    private final Map<UUID, RosterEntry> entries = new LinkedHashMap<>();

    public Roster(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "roster.yml");
        this.log = log;
    }

    public void load() {
        entries.clear();
        if (!file.exists()) {
            return;
        }
        ConfigurationSection players = YamlConfiguration.loadConfiguration(file).getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String key : players.getKeys(false)) {
            ConfigurationSection s = players.getConfigurationSection(key);
            Role role = s == null ? null : Role.parse(s.getString("role", ""));
            if (role == null) {
                log.warning("roster.yml: skipping " + key + " (missing or unknown role)");
                continue;
            }
            try {
                UUID uuid = UUID.fromString(key);
                entries.put(uuid, new RosterEntry(uuid, s.getString("name", "?"), role));
            } catch (IllegalArgumentException e) {
                log.warning("roster.yml: skipping " + key + " (not a UUID)");
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (RosterEntry e : entries.values()) {
            String path = "players." + e.uuid();
            yaml.set(path + ".name", e.name());
            yaml.set(path + ".role", e.role().key());
        }
        try {
            yaml.save(file);
        } catch (IOException ex) {
            log.severe("Could not save roster.yml: " + ex.getMessage());
        }
    }

    public RosterEntry get(UUID uuid) {
        return entries.get(uuid);
    }

    public RosterEntry byName(String name) {
        for (RosterEntry e : entries.values()) {
            if (e.name().equalsIgnoreCase(name)) {
                return e;
            }
        }
        return null;
    }

    public void put(RosterEntry entry) {
        entries.put(entry.uuid(), entry);
        save();
    }

    public RosterEntry remove(UUID uuid) {
        RosterEntry removed = entries.remove(uuid);
        save();
        return removed;
    }

    public void clear() {
        entries.clear();
        save();
    }

    public Collection<RosterEntry> all() {
        return Collections.unmodifiableCollection(entries.values());
    }

    public boolean isTagged(UUID uuid) {
        return entries.containsKey(uuid);
    }

    public boolean isKiller(UUID uuid) {
        RosterEntry e = entries.get(uuid);
        return e != null && e.role() == Role.KILLER;
    }

    public boolean isSurvivor(UUID uuid) {
        RosterEntry e = entries.get(uuid);
        return e != null && e.role() == Role.PLAYER;
    }

    /** Online players with the given role. */
    public List<Player> online(Role role) {
        List<Player> out = new ArrayList<>();
        for (RosterEntry e : entries.values()) {
            if (e.role() == role) {
                Player p = Bukkit.getPlayer(e.uuid());
                if (p != null) {
                    out.add(p);
                }
            }
        }
        return out;
    }
}
