package com.pintland.molehunt.world;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Finds a random start point far out, in land nobody has ever visited, for /mh start. (In the vote, the minigames hub finds
 * the spot.) Chunks are generated asynchronously; everything else runs on the main thread.
 */
public final class FarSpot {

    private static final double RING = 1_000_000; // spots lie between the distance and this much further
    private static final int EDGE = 2_000;        // blocks kept free to the world border
    private static final int ATTEMPTS = 40;
    private static final int BIOME_TRIES = 60;

    private FarSpot() {}

    /** Null if there can be a spot that far out, else why not. */
    public static String whyNot(World world, double distance) {
        if (reach(world) >= distance + 100) return null;
        return "the world border of '" + world.getName() + "' is too small: MoleHunt starts at least "
                + String.format("%,d", (long) distance) + " blocks out";
    }

    private static double reach(World w) {
        WorldBorder b = w.getWorldBorder();
        double half = Math.min(b.getSize() / 2, 29_999_984);
        return half - Math.max(Math.abs(b.getCenter().getX()), Math.abs(b.getCenter().getZ())) - EDGE;
    }

    /** Completes with a safe spot at least {@code distance} blocks from 0, 0, or null if none was found. */
    public static CompletableFuture<Location> find(Plugin plugin, World world, double distance, double size) {
        CompletableFuture<Location> result = new CompletableFuture<>();
        attempt(plugin, world, distance, size, ATTEMPTS, result);
        return result;
    }

    private static void attempt(Plugin plugin, World w, double min, double size, int left, CompletableFuture<Location> result) {
        if (left <= 0 || !plugin.isEnabled()) {
            result.complete(null);
            return;
        }
        double max = Math.min(min + RING, reach(w));
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int x = 0, z = 0;
        for (int i = 0; i < BIOME_TRIES; i++) {
            double angle = r.nextDouble(Math.PI * 2);
            double dist = Math.sqrt(min * min + r.nextDouble() * (max * max - min * min)); // even over the ring
            x = (int) Math.floor(Math.cos(angle) * dist);
            z = (int) Math.floor(Math.sin(angle) * dist);
            if (!wet(w.vanillaBiomeProvider().getBiome(w, x, w.getSeaLevel(), z))) break; // known without generating
        }
        int fx = x, fz = z;
        if (visited(w, x, z, (int) (size / 2))) {
            Bukkit.getScheduler().runTask(plugin, () -> attempt(plugin, w, min, size, left - 1, result));
            return;
        }
        w.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, ex) -> {
            Location spot = ex == null ? check(w, fx, fz) : null;
            if (spot != null) result.complete(spot);
            else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> attempt(plugin, w, min, size, left - 1, result));
            else result.complete(null);
        });
    }

    private static boolean wet(Biome biome) {
        String name = biome.key().value();
        return name.contains("ocean") || name.contains("river");
    }

    private static boolean visited(World w, int x, int z, int half) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (w.isChunkGenerated((x + dx * half) >> 4, (z + dz * half) >> 4)) return true;
            }
        }
        return false;
    }

    private static Location check(World w, int x, int z) {
        Block ground = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Material type = ground.getType();
        if (!type.isSolid() || ground.isLiquid() || type == Material.MAGMA_BLOCK || type == Material.CACTUS
                || type == Material.POWDER_SNOW || wet(ground.getBiome())) return null;
        Block feet = ground.getRelative(0, 1, 0), head = ground.getRelative(0, 2, 0);
        if (!feet.isPassable() || feet.isLiquid() || !head.isPassable() || head.isLiquid()) return null;
        return new Location(w, x + 0.5, ground.getY() + 1, z + 0.5);
    }
}
