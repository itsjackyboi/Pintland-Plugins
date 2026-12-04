package com.pintland.gamenight.world;

import com.pintland.gamenight.api.GameNightCity;
import com.pintland.gamenight.config.Settings;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.util.concurrent.CompletableFuture;

/** A configured city whose WorldGuard region exists. */
public record City(String id, String displayName, String regionId, World world, BoundingBox bounds, Material icon,
                   Location center) implements GameNightCity {

    /** The city, or null if its world or region is missing. Center is filled in later by {@link #withCenter()}. */
    public static City resolve(Settings.CityConfig cfg, WorldGuardRegions regions) {
        World w = org.bukkit.Bukkit.getWorld(cfg.world());
        if (w == null) return null;
        BoundingBox box = regions.bounds(w, cfg.region());
        if (box == null) return null;
        return new City(cfg.id(), cfg.name(), cfg.region(), w, box, cfg.icon(), null);
    }

    /** Loads the centre chunk asynchronously and returns a copy with a safe standing {@link #center()}. */
    public CompletableFuture<City> withCenter() {
        int x = (int) Math.floor(bounds.getCenterX());
        int z = (int) Math.floor(bounds.getCenterZ());
        return world.getChunkAtAsync(x >> 4, z >> 4).thenApply(chunk -> {
            int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
            return new City(id, displayName, regionId, world, bounds, icon, new Location(world, x + 0.5, y, z + 0.5));
        });
    }

    @Override
    public BoundingBox bounds() {
        return bounds.clone();
    }

    @Override
    public Location center() {
        return center == null ? null : center.clone();
    }
}
