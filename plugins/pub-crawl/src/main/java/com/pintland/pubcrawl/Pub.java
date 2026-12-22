package com.pintland.pubcrawl;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/** A spot an admin saved. The town is its id in the hub's config. */
record Pub(String town, String name, String world, double x, double y, double z, float yaw) {

    static Pub at(String town, String name, Location l) {
        return new Pub(town, name, l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw());
    }

    /** Null if its world isn't loaded. */
    Location location() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, 0);
    }

    String key() {
        return town + "/" + name.toLowerCase(java.util.Locale.ROOT);
    }

    /** Null if somebody can stand here safely, else what's wrong. Loads the chunk if it has to. */
    static String problem(Location l) {
        World w = l.getWorld();
        BoundingBox body = Ground.body(l);
        if (w.hasCollisionsIn(body)) return "there's a block in the way";
        if (!Ground.standing(l)) return "there's no floor any more";
        if (Ground.harmful(l)) return "it isn't safe to stand there";
        return w.getBlockAt(l).getType() == Material.WATER ? "it's under water" : null;
    }
}
