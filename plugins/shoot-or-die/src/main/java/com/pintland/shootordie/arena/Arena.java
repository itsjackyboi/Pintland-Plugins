package com.pintland.shootordie.arena;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;

/** Arena setup data (arenas.yml). Runtime state lives in Match. */
public final class Arena {

    private final String name;
    private final boolean temporary;
    private String world;
    private Pos lobby;
    private Pos center;
    private final List<Pos> spawns = new ArrayList<>();
    private Double borderX, borderZ, borderSize;

    public Arena(String name, String world) {
        this(name, world, false);
    }

    /** @param temporary true for an arena built for one Game Night match: never saved to arenas.yml */
    public Arena(String name, String world, boolean temporary) {
        this.name = name;
        this.world = world;
        this.temporary = temporary;
    }

    public String name() { return name; }
    public boolean temporary() { return temporary; }
    public String worldName() { return world; }
    public World world() { return Bukkit.getWorld(world); }

    public Pos lobby() { return lobby; }
    public Pos center() { return center; }
    public List<Pos> spawns() { return spawns; }
    public Double borderX() { return borderX; }
    public Double borderZ() { return borderZ; }
    public Double borderSize() { return borderSize; }

    public void setLobby(Pos p) { lobby = p; }

    public void setCenter(Pos p) {
        center = p;
        world = p.world();
    }

    public void addSpawn(Pos p) { spawns.add(p); }
    public void clearSpawns() { spawns.clear(); }

    public void setBorder(double x, double z, double size) {
        borderX = x;
        borderZ = z;
        borderSize = size;
    }

    public Location lobbyLocation() { return lobby == null ? null : lobby.toLocation(); }
    public Location centerLocation() { return center == null ? null : center.toLocation(); }

    public List<Location> spawnLocations() {
        List<Location> list = new ArrayList<>();
        for (Pos p : spawns) {
            Location l = p.toLocation();
            if (l != null && l.getWorld().getName().equals(world)) list.add(l);
        }
        return list;
    }

    /** @return a human-readable list of what's missing, or null if the arena can start. */
    public String missingSetup() {
        List<String> missing = new ArrayList<>();
        if (world() == null) missing.add("world '" + world + "' not loaded");
        if (lobby == null) missing.add("lobby (/sod setlobby)");
        if (center == null) missing.add("center (/sod setcenter)");
        return missing.isEmpty() ? null : String.join(", ", missing);
    }

    public void save(ConfigurationSection s) {
        s.set("world", world);
        if (lobby != null) lobby.save(s.createSection("lobby"));
        if (center != null) center.save(s.createSection("center"));
        ConfigurationSection sp = s.createSection("spawns");
        for (int i = 0; i < spawns.size(); i++) spawns.get(i).save(sp.createSection(String.valueOf(i)));
        if (borderSize != null) {
            s.set("border.x", borderX);
            s.set("border.z", borderZ);
            s.set("border.size", borderSize);
        }
    }

    public static Arena load(String name, ConfigurationSection s) {
        Arena a = new Arena(name, s.getString("world", "world"));
        a.lobby = Pos.load(s.getConfigurationSection("lobby"));
        a.center = Pos.load(s.getConfigurationSection("center"));
        ConfigurationSection sp = s.getConfigurationSection("spawns");
        if (sp != null) {
            for (String k : sp.getKeys(false)) {
                Pos p = Pos.load(sp.getConfigurationSection(k));
                if (p != null) a.spawns.add(p);
            }
        }
        if (s.isSet("border.size")) {
            a.borderX = s.getDouble("border.x");
            a.borderZ = s.getDouble("border.z");
            a.borderSize = s.getDouble("border.size");
        }
        return a;
    }
}
