package com.pintland.minigameshub.world;

import com.pintland.minigameshub.api.WildRequest;
import com.pintland.minigameshub.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Finds one safe surface spot in the wild at random, loading chunks asynchronously so the server never stalls.
 * Every check runs on the main thread (Paper completes getChunkAtAsync there).
 */
public final class RandomSpot {

    private static final Set<Material> BAD_GROUND = EnumSet.of(
            Material.LAVA, Material.WATER, Material.MAGMA_BLOCK, Material.CACTUS, Material.POWDER_SNOW,
            Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.SWEET_BERRY_BUSH,
            Material.POINTED_DRIPSTONE, Material.BEDROCK, Material.ICE, Material.BLUE_ICE, Material.PACKED_ICE);
    /** With a minimum distance, spots lie in a ring this wide. */
    private static final double RING = 1_000_000;
    private static final int EDGE = 2_000; // stay this far from the world border
    private static final int BIOME_TRIES = 60;

    private RandomSpot() {}

    /** Null if a spot like that can exist, else why not. */
    public static String whyNot(Settings.RandomLocation cfg, WildRequest want) {
        World w = Bukkit.getWorld(cfg.world());
        if (w == null) return "the world '" + cfg.world() + "' isn't loaded";
        if (w.getEnvironment() != World.Environment.NORMAL) return "'" + cfg.world() + "' isn't an overworld";
        if (want.minDistance() > 0 && reach(w, cfg) < want.minDistance() + 100) {
            return "the world border is too small (it needs land " + String.format("%,d", (long) want.minDistance())
                    + " blocks out)";
        }
        return null;
    }

    /** How far from the centre is still inside the world border on every side. */
    private static double reach(World w, Settings.RandomLocation cfg) {
        WorldBorder b = w.getWorldBorder();
        double half = Math.min(b.getSize() / 2, 29_999_984);
        double x = half - Math.abs(b.getCenter().getX() - cfg.centerX());
        double z = half - Math.abs(b.getCenter().getZ() - cfg.centerZ());
        return Math.min(x, z) - EDGE;
    }

    /** Completes with a safe spot (feet position, centred on the block), or null if none was found. */
    public static CompletableFuture<Location> find(Plugin plugin, Settings.RandomLocation cfg, WildRequest want,
                                                   int size, WorldGuardRegions regions) {
        CompletableFuture<Location> result = new CompletableFuture<>();
        if (whyNot(cfg, want) != null) {
            result.complete(null);
            return result;
        }
        new Search(plugin, Bukkit.getWorld(cfg.world()), cfg, want, size, regions, result).attempt(cfg.attempts());
        return result;
    }

    private record Search(Plugin plugin, World world, Settings.RandomLocation cfg, WildRequest want, int size,
                          WorldGuardRegions regions, CompletableFuture<Location> result) {

        void attempt(int left) {
            if (left <= 0 || !plugin.isEnabled()) {
                result.complete(null);
                return;
            }
            double min = cfg.minRadius(), max = cfg.maxRadius();
            if (want.minDistance() > min) {
                min = want.minDistance();
                max = Math.min(min + RING, reach(world, cfg));
            }
            ThreadLocalRandom r = ThreadLocalRandom.current();
            int x = 0, z = 0;
            for (int i = 0; i < BIOME_TRIES; i++) {
                double angle = r.nextDouble(Math.PI * 2);
                double dist = Math.sqrt(min * min + r.nextDouble() * (max * max - min * min)); // even over the ring
                x = (int) Math.floor(cfg.centerX() + Math.cos(angle) * dist);
                z = (int) Math.floor(cfg.centerZ() + Math.sin(angle) * dist);
                if (goodBiome(x, z)) break; // known without generating anything
            }
            int fx = x, fz = z;
            if (!world.getWorldBorder().isInside(new Location(world, x, 64, z)) || want.newLand() && visited(x, z)) {
                Bukkit.getScheduler().runTask(plugin, () -> attempt(left - 1));
                return;
            }
            world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, ex) -> {
                Location spot = ex == null ? check(fx, fz) : null;
                if (spot != null) result.complete(spot);
                else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> attempt(left - 1));
                else result.complete(null);
            });
        }

        private boolean goodBiome(int x, int z) {
            try {
                BiomeProvider provider = world.getBiomeProvider() != null ? world.getBiomeProvider() : world.vanillaBiomeProvider();
                Biome biome = provider.getBiome(world, x, world.getSeaLevel(), z);
                return !avoided(biome);
            } catch (RuntimeException e) {
                return true; // checked again once the chunk is there
            }
        }

        private boolean avoided(Biome biome) {
            String name = biome.key().value();
            for (String bad : cfg.avoidBiomes()) if (name.contains(bad)) return true;
            return false;
        }

        /** Has anyone been anywhere in the play area before? */
        private boolean visited(int x, int z) {
            int half = size / 2;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (world.isChunkGenerated((x + dx * half) >> 4, (z + dz * half) >> 4)) return true;
                }
            }
            return false;
        }

        private Location check(int x, int z) {
            int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (y <= world.getMinHeight() + 1 || y >= world.getMaxHeight() - 3) return null;
            Block ground = world.getBlockAt(x, y, z);
            Material type = ground.getType();
            if (ground.isLiquid() || !type.isSolid() || BAD_GROUND.contains(type) || type.name().contains("LEAVES")) {
                return null;
            }
            Block feet = ground.getRelative(0, 1, 0), head = ground.getRelative(0, 2, 0);
            if (!feet.isPassable() || !head.isPassable() || feet.isLiquid() || head.isLiquid()) return null;
            if (avoided(ground.getBiome())) return null;
            Location spot = new Location(world, x + 0.5, y + 1, z + 0.5, ThreadLocalRandom.current().nextFloat() * 360f, 0f);
            if (cfg.avoidRegions()) {
                int half = size / 2;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (regions.anyRegionAt(spot.clone().add(dx * half, 0, dz * half))) return null;
                    }
                }
            }
            return spot;
        }
    }
}
