package com.pintland.lastorders.map;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** One map: four spots in a town. The town is its id in the hub. */
public record Layout(String town, String name, String world, Map<Point, At> points) {

    /** In the order the setup asks for them. */
    public enum Point {
        ATTACKERS("the attackers' start"), DEFENDERS("the defenders' start"), A("site A"), B("site B");

        public final String label;

        Point(String label) {
            this.label = label;
        }
    }

    public record At(double x, double y, double z, float yaw) {
        public static At of(Location l) {
            return new At(l.getX(), l.getY(), l.getZ(), l.getYaw());
        }
    }

    public Layout {
        points = new EnumMap<>(points);
    }

    String key() {
        return town + "/" + name.toLowerCase(java.util.Locale.ROOT);
    }

    /** Null if its world isn't loaded. */
    public Location at(Point p) {
        World w = Bukkit.getWorld(world);
        At a = points.get(p);
        return w == null || a == null ? null : new Location(w, a.x, a.y, a.z, a.yaw, 0);
    }

    public List<Location> all() {
        return java.util.Arrays.stream(Point.values()).map(this::at).toList();
    }

    public boolean complete() {
        return points.size() == Point.values().length && all().stream().noneMatch(java.util.Objects::isNull);
    }

    /** Where people can walk from the attackers' start. */
    public WalkMap walk(WalkMap.Ground ground) {
        Location l = at(Point.ATTACKERS);
        return WalkMap.from(l.getBlockX(), (int) Math.floor(l.getY() + 0.1), l.getBlockZ(), ground);
    }

    public static int on(WalkMap map, Location l) {
        return map.near(l.getBlockX(), (int) Math.floor(l.getY() + 0.1), l.getBlockZ());
    }

    /** Null if all four can be walked to, else the first that can't. */
    public Point cutOff(WalkMap map) {
        for (Point p : Point.values()) if (on(map, at(p)) < 0) return p;
        return null;
    }
}
