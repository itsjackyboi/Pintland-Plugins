package com.pintland.krunker.place;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Spawns, flag bases and hill zones that admins picked by hand, per town (spots.yml). All of them are optional. */
public final class TownSpots {

    public enum Kind { SPAWN, RED, BLUE, ZONE }

    public record Saved(List<Location> spawns, Location red, Location blue, List<Location> zones) {

        public static final Saved NONE = new Saved(List.of(), null, null, List.of());

        public boolean bases() {
            return red != null && blue != null;
        }
    }

    private final File file;
    private YamlConfiguration yaml;

    public TownSpots(File file) {
        this.file = file;
        reload();
    }

    public void reload() {
        yaml = YamlConfiguration.loadConfiguration(file);
    }

    public Saved get(String town) {
        List<Location> red = read(town, Kind.RED), blue = read(town, Kind.BLUE);
        return new Saved(read(town, Kind.SPAWN), red.isEmpty() ? null : red.getFirst(), blue.isEmpty() ? null : blue.getFirst(),
                read(town, Kind.ZONE));
    }

    private static String path(String town, Kind kind) {
        return "towns." + town + "." + kind.name().toLowerCase(Locale.ROOT);
    }

    private List<Location> read(String town, Kind kind) {
        return yaml.getStringList(path(town, kind)).stream().map(TownSpots::parse).filter(Objects::nonNull).toList();
    }

    /** Spawns and zones add up; each base is one spot. */
    public void add(String town, Kind kind, Location at) throws IOException {
        List<String> all = new ArrayList<>(kind == Kind.SPAWN || kind == Kind.ZONE ? yaml.getStringList(path(town, kind)) : List.of());
        all.add(String.format(Locale.ROOT, "%s, %.2f, %.2f, %.2f, %.0f", at.getWorld().getName(), at.getX(), at.getY(), at.getZ(),
                at.getYaw()));
        yaml.set(path(town, kind), all);
        yaml.save(file);
    }

    public void clear(String town) throws IOException {
        yaml.set("towns." + town, null);
        yaml.save(file);
    }

    private static Location parse(String line) {
        String[] p = line.split(",\\s*");
        World world = p.length == 5 ? Bukkit.getWorld(p[0]) : null;
        if (world == null) return null;
        try {
            return new Location(world, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                    Float.parseFloat(p[4]), 0);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
