package com.pintland.molehunt.world;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/** Finds a random safe surface spot near the start point. Chunks are loaded asynchronously. */
public final class Spreader {

    private static final int ATTEMPTS = 30;

    private Spreader() {}

    /**
     * @param radius  max distance from the centre (spreadDistance)
     * @param limit   max distance on either axis (half the border, minus a margin)
     */
    public static CompletableFuture<Location> find(Location center, double radius, double limit) {
        return attempt(center, Math.min(radius, limit), ATTEMPTS);
    }

    private static CompletableFuture<Location> attempt(Location center, double radius, int left) {
        World world = center.getWorld();
        if (left == 0 || radius < 1) {
            return CompletableFuture.completedFuture(center.clone());
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(Math.PI * 2);
        double dist = Math.sqrt(r.nextDouble()) * radius; // uniform over the disc
        int x = (int) Math.floor(center.getX() + Math.cos(angle) * dist);
        int z = (int) Math.floor(center.getZ() + Math.sin(angle) * dist);
        return world.getChunkAtAsync(x >> 4, z >> 4).thenCompose(chunk -> {
            Block ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (isSafe(ground)) {
                return CompletableFuture.completedFuture(
                        new Location(world, x + 0.5, ground.getY() + 1, z + 0.5, center.getYaw(), 0));
            }
            return attempt(center, radius, left - 1);
        });
    }

    private static boolean isSafe(Block ground) {
        if (ground.getY() <= ground.getWorld().getMinHeight()) return false; // void
        Material type = ground.getType();
        if (!type.isSolid() || ground.isLiquid()) return false;
        switch (type) {
            case MAGMA_BLOCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE, POWDER_SNOW, SWEET_BERRY_BUSH, POINTED_DRIPSTONE -> {
                return false;
            }
            default -> { }
        }
        Block feet = ground.getRelative(0, 1, 0);
        Block head = ground.getRelative(0, 2, 0);
        return feet.isPassable() && !feet.isLiquid() && feet.getType() != Material.FIRE
                && head.isPassable() && !head.isLiquid();
    }
}
