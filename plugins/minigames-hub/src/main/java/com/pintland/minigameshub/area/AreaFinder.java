package com.pintland.minigameshub.area;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.world.City;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Turns a game's {@link AreaRequest} into a play area. Results arrive on the main thread or a scan thread. */
public final class AreaFinder {

    private static final int BELOW = 32, ABOVE = 72, AROUND_SPOT = 4;

    private final Plugin plugin;
    private final BlockRules rules = new BlockRules();
    private volatile AreaScan running;

    public AreaFinder(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Stops a search that's no longer needed. */
    public void cancel() {
        AreaScan scan = running;
        if (scan != null) scan.cancel();
    }

    /** The part of a town a game can use. Fails with a readable message if there isn't enough room. */
    public CompletableFuture<Area> town(City city, AreaRequest want) {
        TownShape.Square square = city.square(want);
        if (square == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(want.mustContain().isEmpty()
                    ? city.displayName() + " is too small" : "the spots set up in " + city.displayName() + " don't fit inside it"));
        }
        BoundingBox region = city.bounds();
        // Feet can be on top of the region's highest block, hence no -1 there.
        BoundingBox box = new BoundingBox(square.minX(), region.getMinY(), square.minZ(),
                square.minX() + square.size(), region.getMaxY(), square.minZ() + square.size());
        return find(city.world(), box, want, false);
    }

    /** A square around a random spot in the wild. */
    public CompletableFuture<Area> wild(Location spot, AreaRequest want) {
        World w = spot.getWorld();
        int minX = spot.getBlockX() - want.size() / 2, minZ = spot.getBlockZ() - want.size() / 2;
        BoundingBox box = new BoundingBox(minX, w.getMinHeight(), minZ, minX + want.size(), w.getMaxHeight(),
                minZ + want.size());
        if (!want.scan()) {
            return CompletableFuture.completedFuture(new Area(w, box, spot.clone(), new long[0], new long[0], rules));
        }
        return find(w, box, want, true);
    }

    private CompletableFuture<Area> find(World w, BoundingBox box, AreaRequest want, boolean generate) {
        int x = (int) Math.floor(box.getCenterX()), z = (int) Math.floor(box.getCenterZ());
        return w.getChunkAtAsync(x >> 4, z >> 4).thenCompose(chunk -> {
            int ground = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
            int floor = (int) box.getMinY(), top = (int) box.getMaxY();
            ground = Math.max(floor, Math.min(top, ground));
            int low = ground - BELOW, high = ground + ABOVE;
            for (Location l : generate ? List.<Location>of() : want.mustContain()) {
                low = Math.min(low, l.getBlockY() - AROUND_SPOT);
                high = Math.max(high, l.getBlockY() + AROUND_SPOT);
            }
            int size = (int) box.getWidthX();
            AreaScan scan = new AreaScan(plugin, w, rules, (int) box.getMinX(), (int) box.getMinZ(), size,
                    Math.max(floor, low), Math.min(top, high), Math.max(want.minSpots(), size * size / 3),
                    generate);
            running = scan;
            return scan.start();
        }).thenApply(found -> {
            running = null;
            if (found.spots().length < want.minSpots()) {
                throw new IllegalStateException("there isn't enough room to walk around there");
            }
            Location middle = Area.middle(w, box, found.spots(), found.openSpots());
            return new Area(w, box, middle, found.spots(), found.openSpots(), rules);
        });
    }
}
