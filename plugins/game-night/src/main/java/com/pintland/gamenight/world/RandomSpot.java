package com.pintland.gamenight.world;

import com.pintland.gamenight.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Game Night's /rtp: finds one safe surface spot at random, loading chunks asynchronously so the server
 * never stalls. Every check runs on the main thread (Paper completes getChunkAtAsync there).
 */
public final class RandomSpot {

    private static final Set<Material> BAD_GROUND = EnumSet.of(
            Material.LAVA, Material.WATER, Material.MAGMA_BLOCK, Material.CACTUS, Material.POWDER_SNOW,
            Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.SWEET_BERRY_BUSH,
            Material.POINTED_DRIPSTONE, Material.BEDROCK, Material.ICE, Material.BLUE_ICE, Material.PACKED_ICE);

    private RandomSpot() {}

    /** Completes with a safe spot (feet position, centred on the block), or null if none was found. */
    public static CompletableFuture<Location> find(Plugin plugin, Settings.RandomLocation cfg, WorldGuardRegions regions) {
        CompletableFuture<Location> result = new CompletableFuture<>();
        World world = Bukkit.getWorld(cfg.world());
        if (world == null) {
            plugin.getLogger().warning("random-location.world '" + cfg.world() + "' isn't loaded.");
            result.complete(null);
            return result;
        }
        attempt(plugin, world, cfg, regions, cfg.attempts(), result);
        return result;
    }

    private static void attempt(Plugin plugin, World world, Settings.RandomLocation cfg, WorldGuardRegions regions,
                                int left, CompletableFuture<Location> result) {
        if (left <= 0 || !plugin.isEnabled()) {
            result.complete(null);
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(Math.PI * 2);
        double min2 = cfg.minRadius() * cfg.minRadius(), max2 = cfg.maxRadius() * cfg.maxRadius();
        double dist = Math.sqrt(min2 + r.nextDouble() * (max2 - min2)); // uniform over the ring's area
        int x = (int) Math.floor(cfg.centerX() + Math.cos(angle) * dist);
        int z = (int) Math.floor(cfg.centerZ() + Math.sin(angle) * dist);
        Location probe = new Location(world, x + 0.5, world.getMinHeight(), z + 0.5);
        if (!world.getWorldBorder().isInside(probe)) {
            attempt(plugin, world, cfg, regions, left - 1, result);
            return;
        }
        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, ex) -> {
            Location spot = ex == null ? check(world, x, z, cfg, regions) : null;
            if (spot != null) {
                result.complete(spot);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> attempt(plugin, world, cfg, regions, left - 1, result));
            }
        });
    }

    private static Location check(World world, int x, int z, Settings.RandomLocation cfg, WorldGuardRegions regions) {
        if (world.getEnvironment() != World.Environment.NORMAL) {
            return null; // the Nether's highest block is its roof; random surface spots only make sense here
        }
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (y <= world.getMinHeight() + 1 || y >= world.getMaxHeight() - 3) return null;
        Block ground = world.getBlockAt(x, y, z);
        Material type = ground.getType();
        if (ground.isLiquid() || !type.isSolid() || BAD_GROUND.contains(type) || type.name().contains("LEAVES")) {
            return null;
        }
        Block feet = ground.getRelative(0, 1, 0), head = ground.getRelative(0, 2, 0);
        if (!feet.isPassable() || !head.isPassable() || feet.isLiquid() || head.isLiquid()) return null;
        String biome = ground.getBiome().key().value();
        for (String bad : cfg.avoidBiomes()) {
            if (biome.contains(bad)) return null;
        }
        Location spot = new Location(world, x + 0.5, y + 1, z + 0.5, ThreadLocalRandom.current().nextFloat() * 360f, 0f);
        if (cfg.avoidRegions() && regions.anyRegionAt(spot)) return null;
        return spot;
    }
}
