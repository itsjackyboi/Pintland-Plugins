package com.pintland.minigameshub.area;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.world.City;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Turns a game's {@link AreaRequest} into a play area. Results arrive on the main thread or a scan thread. */
public final class AreaFinder {

    private static final int BELOW = 32, ABOVE = 72, AROUND_SPOT = 4;
    /** A play area this tall or less is searched from bottom to top. */
    private static final int ALL_HEIGHTS = 192, GRID = 6;
    private static final long MOST_BLOCKS = 1L << 30;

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
        if (city.shape() != null) {
            String why = city.whyNot(want);
            return why == null ? drawn(city.world(), city.shape(), want, city.columns())
                    : CompletableFuture.failedFuture(new IllegalStateException(why));
        }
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
            return CompletableFuture.completedFuture(new Area(w, box, spot.clone(), new long[0], new long[0], rules, null));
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
            AreaScan scan = new AreaScan(plugin, w, rules, (int) box.getMinX(), (int) box.getMinZ(), size, size,
                    Math.max(floor, low), Math.min(top, high), Math.max(want.minSpots(), size * size / 3),
                    generate, null);
            running = scan;
            return scan.start();
        }).thenApply(found -> area(w, box, want, found, null));
    }

    private Area area(World w, BoundingBox box, AreaRequest want, AreaScan.Result found, Shape shape) {
        running = null;
        if (found.spots().length < want.minSpots()) {
            throw new IllegalStateException("there isn't enough room to walk around there");
        }
        Location middle = Area.middle(w, box, found.spots(), found.openSpots(), shape);
        return new Area(w, box, middle, found.spots(), found.openSpots(), rules, shape);
    }

    /**
     * All of a play area drawn with the Region Tool. One copied from a region can be as tall as the world, thousands of
     * blocks, so then only the heights around its ground are searched: looked up in a grid of places, because a town
     * on a slope has no single ground level.
     */
    private CompletableFuture<Area> drawn(World w, Shape shape, AreaRequest want, long columns) {
        BoundingBox box = shape.bounds();
        int minX = (int) box.getMinX(), minZ = (int) box.getMinZ();
        int width = (int) box.getWidthX(), depth = (int) box.getWidthZ();
        int bottom = (int) box.getMinY(), top = (int) box.getMaxY();
        CompletableFuture<int[]> heights;
        if (top - bottom <= ALL_HEIGHTS) {
            heights = CompletableFuture.completedFuture(new int[]{bottom, top});
        } else {
            List<CompletableFuture<Integer>> grounds = new ArrayList<>();
            for (int i = 0; i < GRID; i++) {
                for (int j = 0; j < GRID; j++) {
                    int x = minX + width * (2 * i + 1) / (2 * GRID), z = minZ + depth * (2 * j + 1) / (2 * GRID);
                    int[] col = shape.column(x, z);
                    if (col.length == 0) continue;
                    grounds.add(w.getChunkAtAsync(x >> 4, z >> 4).thenApply(c -> Math.max(col[0], Math.min(col[col.length - 1] + 1,
                            w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1))));
                }
            }
            for (Location l : want.mustContain()) grounds.add(CompletableFuture.completedFuture(l.getBlockY()));
            if (grounds.isEmpty()) { // a thin or scattered shape: any column will do
                int[] any = anyColumn(shape, minX, minZ, width, depth);
                if (any == null) return CompletableFuture.failedFuture(new IllegalStateException("it's empty"));
                grounds.add(w.getChunkAtAsync(any[0] >> 4, any[1] >> 4).thenApply(c -> Math.max(bottom, Math.min(top,
                        w.getHighestBlockYAt(any[0], any[1], HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1))));
            }
            heights = CompletableFuture.allOf(grounds.toArray(CompletableFuture[]::new)).thenApply(v -> {
                int low = grounds.stream().mapToInt(CompletableFuture::join).min().orElse(bottom);
                int high = grounds.stream().mapToInt(CompletableFuture::join).max().orElse(top);
                return new int[]{Math.max(bottom, low - BELOW), Math.min(top, high + ABOVE)};
            });
        }
        return heights.thenCompose(h -> {
            long tallest = MOST_BLOCKS / ((long) width * depth);
            AreaScan scan = new AreaScan(plugin, w, rules, minX, minZ, width, depth, h[0],
                    (int) Math.min(h[1], h[0] + tallest - 1), (int) Math.max(want.minSpots(), Math.min(Integer.MAX_VALUE, columns / 3)),
                    false, shape);
            running = scan;
            return scan.start();
        }).thenApply(found -> area(w, box, want, found, shape));
    }

    private static int[] anyColumn(Shape shape, int minX, int minZ, int width, int depth) {
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) if (shape.column(minX + x, minZ + z).length > 0) return new int[]{minX + x, minZ + z};
        }
        return null;
    }
}
