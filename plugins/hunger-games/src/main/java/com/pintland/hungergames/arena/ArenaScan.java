package com.pintland.hungergames.arena;

import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Walks the city from the start point the way a survival player could: along floors, up one-block steps,
 * up ladders and vines, through wooden doors and gates, down drops of up to maxDrop blocks, and through water.
 * Every spot it reaches is reachable on foot, so only those spots are offered for chests, enchanting
 * tables and the starting ring.
 *
 * <p>The walk runs on its own thread over chunk copies (ChunkSnapshot). Chunks are loaded asynchronously
 * on the main thread and copied there, so the server never stalls. Nothing in the world is changed.
 */
public final class ArenaScan {

    /**
     * @param chestSpots air blocks on a full solid block, open on at least three sides and away from storage
     * @param ringSpots  standing spots close to the start point, for the starting ring
     * @param reachable  how many standing spots the walk reached in total
     */
    public record Result(long[] chestSpots, long[] ringSpots, long start, int reachable) {}

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int MAX_IN_FLIGHT = 64;

    private final Plugin plugin;
    private final World world;
    private final BlockRules rules;
    private final int startX, startY, startZ;
    private final int minX, minZ, minY, maxY, width, depth;
    private final int worldMin, worldMax, maxDrop, cacheSize;
    private final double ringOuterSq;

    private final BitSet visited;
    private final Map<Long, ChunkSnapshot> cache;
    private final Map<Long, CompletableFuture<ChunkSnapshot>> pending = new ConcurrentHashMap<>();
    private final AtomicInteger chunksLoaded = new AtomicInteger();
    private final int totalChunks;
    private final CompletableFuture<Result> result = new CompletableFuture<>();
    private volatile boolean cancelled;

    private long lastKey = Long.MIN_VALUE;
    private ChunkSnapshot lastChunk;
    private final LongList chestSpots = new LongList();
    private final LongList ringSpots = new LongList();

    /**
     * @param half       half the border's side length: the walk stays inside the starting border
     * @param ringRadius radius of the starting ring (spots up to 4 blocks further are kept for it)
     */
    public ArenaScan(Plugin plugin, World world, BlockRules rules, int startX, int startY, int startZ,
                     int half, int scanBelow, int scanAbove, int maxDrop, int cacheSize, double ringRadius) {
        this.plugin = plugin;
        this.world = world;
        this.rules = rules;
        this.startX = startX;
        this.startY = startY;
        this.startZ = startZ;
        this.worldMin = world.getMinHeight();
        this.worldMax = world.getMaxHeight();
        this.minX = startX - half;
        this.minZ = startZ - half;
        this.width = half * 2 + 1;
        this.depth = half * 2 + 1;
        this.minY = Math.max(worldMin + 1, startY - scanBelow);
        this.maxY = Math.min(worldMax - 2, startY + scanAbove);
        this.maxDrop = maxDrop;
        this.cacheSize = cacheSize;
        double ringOuter = ringRadius + 4;
        this.ringOuterSq = ringOuter * ringOuter;
        long bits = (long) width * depth * (maxY - minY + 1);
        if (bits > Integer.MAX_VALUE) throw new IllegalArgumentException("border too large to scan");
        this.visited = new BitSet((int) bits);
        int chunkSpan = ((minX + width - 1) >> 4) - (minX >> 4) + 1;
        this.totalChunks = chunkSpan * (((minZ + depth - 1) >> 4) - (minZ >> 4) + 1);
        this.cache = new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, ChunkSnapshot> eldest) {
                return size() > ArenaScan.this.cacheSize;
            }
        };
    }

    /** True if a border of this size can be scanned with these settings. */
    public static boolean fits(int half, int scanBelow, int scanAbove) {
        return (long) (half * 2 + 1) * (half * 2 + 1) * (scanBelow + scanAbove + 1) <= Integer.MAX_VALUE;
    }

    public CompletableFuture<Result> start() {
        Thread t = new Thread(this::run, "PintlandHungerGames-arena-scan");
        t.setDaemon(true);
        t.start();
        return result;
    }

    public void cancel() {
        cancelled = true;
    }

    /** Rough progress for the action bar: chunks read so far out of the chunks inside the border. */
    public int percent() {
        return Math.min(99, chunksLoaded.get() * 100 / Math.max(1, totalChunks));
    }

    // ------------------------------------------------------------------ the walk

    private void run() {
        try {
            long start = findStart();
            if (start == Long.MIN_VALUE) {
                result.completeExceptionally(new IllegalStateException(
                        "There's no room to stand where you are. Stand on solid ground with two blocks of space."));
                return;
            }
            int reached = walk(start);
            result.complete(new Result(chestSpots.toArray(), ringSpots.toArray(), start, reached));
        } catch (Throwable t) {
            result.completeExceptionally(t);
        } finally {
            cache.clear();
            pending.clear();
        }
    }

    private long findStart() {
        int[] heights = {0, 1, -1, 2, -2, 3};
        for (int r = 0; r <= 2; r++) {
            for (int dy : heights) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        if (standable(startX + dx, startY + dy, startZ + dz)) {
                            return Pos.pack(startX + dx, startY + dy, startZ + dz);
                        }
                    }
                }
            }
        }
        return Long.MIN_VALUE;
    }

    private int walk(long start) {
        IntQueue queue = new IntQueue();
        int first = index(Pos.x(start), Pos.y(start), Pos.z(start));
        visited.set(first);
        queue.add(first);
        int reached = 0;
        int plane = width * depth;
        while (!queue.isEmpty()) {
            if (cancelled) throw new IllegalStateException("cancelled");
            int i = queue.poll();
            int y = i / plane + minY;
            int rest = i % plane;
            int z = rest / width + minZ;
            int x = rest % width + minX;
            reached++;
            record(x, y, z);

            for (int[] d : DIRS) {
                int nx = x + d[0], nz = z + d[1];
                if (!inside(nx, nz)) continue;
                if (standable(nx, y, nz)) {
                    visit(queue, nx, y, nz);
                    continue;
                }
                // A one-block step or jump up, if there's head room to jump.
                if (passable(x, y + 2, z) && standable(nx, y + 1, nz)) visit(queue, nx, y + 1, nz);
                // Walk off an edge and land up to maxDrop blocks lower.
                if (passable(nx, y, nz) && passable(nx, y + 1, nz)) {
                    for (int drop = 1; drop <= maxDrop; drop++) {
                        int ny = y - drop;
                        if (standable(nx, ny, nz)) {
                            visit(queue, nx, ny, nz);
                            break;
                        }
                        if (!passable(nx, ny, nz)) break;
                    }
                }
            }
            // Ladders, vines, scaffolding and water go straight up and down.
            Material feet = type(x, y, z);
            if ((rules.climbable(feet) || rules.water(feet)) && standable(x, y + 1, z)) visit(queue, x, y + 1, z);
            Material below = type(x, y - 1, z);
            if ((rules.climbable(below) || rules.water(below)) && standable(x, y - 1, z)) visit(queue, x, y - 1, z);
        }
        return reached;
    }

    private void visit(IntQueue queue, int x, int y, int z) {
        if (y < minY || y > maxY) return;
        int i = index(x, y, z);
        if (visited.get(i)) return;
        visited.set(i);
        queue.add(i);
    }

    /** Keeps the spot for the ring and/or for chests. */
    private void record(int x, int y, int z) {
        Material below = type(x, y - 1, z);
        if (!rules.support(below)) return; // ladders and water are fine to pass, not to spawn on
        double dx = x - startX, dz = z - startZ;
        if (dx * dx + dz * dz <= ringOuterSq) ringSpots.add(Pos.pack(x, y, z));
        if (!rules.full(below) || !isAir(type(x, y, z)) || !isAir(type(x, y + 1, z))) return;
        int open = 0;
        for (int[] d : DIRS) {
            Material side = type(x + d[0], y, z + d[1]);
            if (rules.nearStorage(side)) return; // never next to a chest, hopper or comparator
            if (rules.passable(side) && rules.passable(type(x + d[0], y + 1, z + d[1]))) open++;
        }
        if (open >= 3) chestSpots.add(Pos.pack(x, y, z)); // not in a doorway or one-block corridor
    }

    private boolean standable(int x, int y, int z) {
        if (y < minY || y > maxY) return false;
        Material feet = type(x, y, z);
        if (!rules.passable(feet) || !rules.passable(type(x, y + 1, z))) return false;
        return rules.support(type(x, y - 1, z)) || rules.climbable(feet) || rules.water(feet);
    }

    private boolean passable(int x, int y, int z) {
        return rules.passable(type(x, y, z));
    }

    private static boolean isAir(Material m) {
        return m == Material.AIR || m == Material.CAVE_AIR;
    }

    private boolean inside(int x, int z) {
        return x >= minX && x < minX + width && z >= minZ && z < minZ + depth;
    }

    private int index(int x, int y, int z) {
        return ((y - minY) * depth + (z - minZ)) * width + (x - minX);
    }

    // ------------------------------------------------------------------ chunk copies

    private Material type(int x, int y, int z) {
        if (y < worldMin) return Material.BARRIER;
        if (y >= worldMax) return Material.AIR;
        int cx = x >> 4, cz = z >> 4;
        long key = chunkKey(cx, cz);
        if (key != lastKey) {
            lastChunk = chunk(cx, cz);
            lastKey = key;
        }
        // An ungenerated chunk counts as a solid wall.
        return lastChunk == null ? Material.BARRIER : lastChunk.getBlockType(x & 15, y, z & 15);
    }

    private ChunkSnapshot chunk(int cx, int cz) {
        long key = chunkKey(cx, cz);
        if (cache.containsKey(key)) return cache.get(key);
        drainReady();
        if (cache.containsKey(key)) return cache.get(key);
        CompletableFuture<ChunkSnapshot> f = request(cx, cz);
        prefetch(cx, cz);
        ChunkSnapshot snap;
        try {
            snap = f.get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            if (cancelled) throw new IllegalStateException("cancelled");
            throw new IllegalStateException("Couldn't load chunk " + cx + ", " + cz + ": " + e.getMessage(), e);
        }
        pending.remove(key);
        cache.put(key, snap);
        return snap;
    }

    /** Moves chunk copies that finished loading into the cache. */
    private void drainReady() {
        Iterator<Map.Entry<Long, CompletableFuture<ChunkSnapshot>>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, CompletableFuture<ChunkSnapshot>> e = it.next();
            CompletableFuture<ChunkSnapshot> f = e.getValue();
            if (!f.isDone()) continue;
            it.remove();
            if (!f.isCompletedExceptionally()) cache.put(e.getKey(), f.getNow(null));
        }
    }

    /** Asks for the chunks around one being read, so the walk rarely waits. */
    private void prefetch(int cx, int cz) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int x = cx + dx, z = cz + dz;
                if (x < minX >> 4 || x > (minX + width - 1) >> 4 || z < minZ >> 4 || z > (minZ + depth - 1) >> 4) continue;
                long key = chunkKey(x, z);
                if (cache.containsKey(key) || pending.containsKey(key)) continue;
                if (inFlight() >= MAX_IN_FLIGHT) return;
                request(x, z);
            }
        }
    }

    private int inFlight() {
        int n = 0;
        for (CompletableFuture<ChunkSnapshot> f : pending.values()) {
            if (!f.isDone()) n++;
        }
        return n;
    }

    private CompletableFuture<ChunkSnapshot> request(int cx, int cz) {
        return pending.computeIfAbsent(chunkKey(cx, cz), k -> {
            CompletableFuture<ChunkSnapshot> f = new CompletableFuture<>();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (cancelled) {
                    f.cancel(false);
                    return;
                }
                world.getChunkAtAsync(cx, cz, false).whenComplete((chunk, ex) -> {
                    if (ex != null) {
                        f.completeExceptionally(ex);
                        return;
                    }
                    if (chunk != null) chunksLoaded.incrementAndGet();
                    f.complete(chunk == null ? null : chunk.getChunkSnapshot(false, false, false));
                });
            });
            return f;
        });
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    // ------------------------------------------------------------------ small primitive collections

    private static final class IntQueue {
        private int[] data = new int[4096];
        private int head, tail, size;

        void add(int v) {
            if (size == data.length) {
                int[] bigger = new int[data.length * 2];
                for (int i = 0; i < size; i++) bigger[i] = data[(head + i) % data.length];
                data = bigger;
                head = 0;
                tail = size;
            }
            data[tail] = v;
            tail = (tail + 1) % data.length;
            size++;
        }

        int poll() {
            int v = data[head];
            head = (head + 1) % data.length;
            size--;
            return v;
        }

        boolean isEmpty() {
            return size == 0;
        }
    }

    static final class LongList {
        private long[] data = new long[1024];
        private int size;

        void add(long v) {
            if (size == data.length) data = Arrays.copyOf(data, size * 2);
            data[size++] = v;
        }

        long[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }
}
