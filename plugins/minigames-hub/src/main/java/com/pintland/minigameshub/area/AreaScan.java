package com.pintland.minigameshub.area;

import com.pintland.minigameshub.api.Spot;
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

/**
 * Walks an area the way a survival player could: along floors, up one-block steps, up ladders and vines, through
 * wooden doors and gates, down safe drops, and through water. It tries several starting points and keeps the
 * largest connected part it finds, so starting on a sealed roof doesn't spoil the search.
 *
 * <p>The walk runs on its own thread over chunk copies, which are loaded asynchronously, so the server never
 * stalls. Nothing in the world is changed. (Grown out of the Hunger Games arena scan.)
 */
public final class AreaScan {

    /** Standing spots and spots with room for a chest, all connected on foot, packed as {@link Spot}. */
    public record Result(long[] spots, long[] openSpots) {}

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int MAX_IN_FLIGHT = 64;
    private static final int CACHE = 768;
    private static final int MAX_DROP = 3;
    private static final long TIME_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(45);

    private final Plugin plugin;
    private final World world;
    private final BlockRules rules;
    private final int minX, minZ, minY, maxY, width, depth;
    private final int worldMin, worldMax;
    private final int enough;
    private final boolean generate;
    private final Shape shape;
    private final BitSet visited;
    private final Map<Long, CompletableFuture<ChunkSnapshot>> pending = new ConcurrentHashMap<>();
    private final Map<Long, ChunkSnapshot> cache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, ChunkSnapshot> eldest) {
            return size() > CACHE;
        }
    };
    private final CompletableFuture<Result> result = new CompletableFuture<>();
    private volatile boolean cancelled;
    private long deadline;

    private long lastKey = Long.MIN_VALUE;
    private ChunkSnapshot lastChunk;
    private LongList spots, open;

    /**
     * @param minY     lowest foot height the walk may use
     * @param maxY     highest foot height the walk may use
     * @param enough   stop looking for a better part once one has this many spots
     * @param generate also create land that doesn't exist yet (wild only)
     * @param shape    only walk where this allows feet, or null for the whole box
     */
    public AreaScan(Plugin plugin, World world, BlockRules rules, int minX, int minZ, int width, int depth,
                    int minY, int maxY, int enough, boolean generate, Shape shape) {
        this.plugin = plugin;
        this.world = world;
        this.rules = rules;
        this.minX = minX;
        this.minZ = minZ;
        this.width = width;
        this.depth = depth;
        this.shape = shape;
        this.worldMin = world.getMinHeight();
        this.worldMax = world.getMaxHeight();
        this.minY = Math.max(worldMin + 1, minY);
        this.maxY = Math.max(this.minY, Math.min(worldMax - 2, maxY));
        this.enough = enough;
        this.generate = generate;
        long bits = (long) this.width * this.depth * (this.maxY - this.minY + 1);
        if (bits > Integer.MAX_VALUE) throw new IllegalArgumentException("the area is too large to scan");
        this.visited = new BitSet((int) bits);
    }

    public CompletableFuture<Result> start() {
        Thread t = new Thread(this::run, "PintlandMinigamesHub-area-scan");
        t.setDaemon(true);
        t.start();
        return result;
    }

    public void cancel() {
        cancelled = true;
    }

    private void run() {
        deadline = System.nanoTime() + TIME_LIMIT_NANOS;
        try {
            Result best = new Result(new long[0], new long[0]);
            // The middle first, then rings around it.
            int cx = minX + width / 2, cz = minZ + depth / 2;
            search:
            for (int ring = 0; ring <= 4; ring++) {
                double rx = width / 2.0 * ring / 4.5, rz = depth / 2.0 * ring / 4.5;
                int points = ring == 0 ? 1 : 8;
                for (int i = 0; i < points; i++) {
                    double angle = Math.PI * 2 * i / points;
                    int x = (int) Math.round(cx + Math.cos(angle) * rx), z = (int) Math.round(cz + Math.sin(angle) * rz);
                    best = from(x, z, best);
                    if (best.spots.length >= enough) break search;
                }
            }
            // A drawn shape can lie between all of those.
            if (shape != null && best.spots.length < enough) {
                int step = Math.max(3, Math.max(width, depth) / 24);
                for (int x = minX + step / 2; x < minX + width && best.spots.length < enough; x += step) {
                    for (int z = minZ + step / 2; z < minZ + depth && best.spots.length < enough; z += step) best = from(x, z, best);
                }
            }
            result.complete(best);
        } catch (Throwable t) {
            result.completeExceptionally(t);
        } finally {
            cache.clear();
            pending.clear();
        }
    }

    /** Walks from every floor of one column. The larger of what it finds and {@code best}. */
    private Result from(int x, int z, Result best) {
        if (!inside(x, z)) return best;
        for (int y = maxY; y >= minY; y--) {
            if (!standable(x, y, z) || visited.get(index(x, y, z))) continue;
            spots = new LongList();
            open = new LongList();
            walk(x, y, z);
            if (spots.size > best.spots.length) best = new Result(spots.toArray(), open.toArray());
            if (best.spots.length >= enough) break;
        }
        return best;
    }

    // ------------------------------------------------------------------ the walk

    private void walk(int startX, int startY, int startZ) {
        IntQueue queue = new IntQueue();
        visit(queue, startX, startY, startZ);
        int plane = width * depth;
        while (!queue.isEmpty()) {
            if (cancelled) throw new IllegalStateException("cancelled");
            if (System.nanoTime() > deadline) throw new IllegalStateException("the search took too long");
            int i = queue.poll();
            int y = i / plane + minY;
            int rest = i % plane;
            int z = rest / width + minZ;
            int x = rest % width + minX;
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
                // Walk off an edge and land a safe distance lower.
                if (passable(nx, y, nz) && passable(nx, y + 1, nz)) {
                    for (int drop = 1; drop <= MAX_DROP; drop++) {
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
    }

    private void visit(IntQueue queue, int x, int y, int z) {
        if (y < minY || y > maxY) return;
        int i = index(x, y, z);
        if (visited.get(i)) return;
        visited.set(i);
        queue.add(i);
    }

    private void record(int x, int y, int z) {
        Material below = type(x, y - 1, z), feet = type(x, y, z), head = type(x, y + 1, z);
        // Ladders and water are fine to pass, not to stand on.
        if (!rules.support(below) || rules.water(feet) || rules.water(head) || rules.climbable(feet)) return;
        spots.add(Spot.pack(x, y, z));
        if (!rules.full(below) || !isAir(feet) || !isAir(head)) return;
        int free = 0;
        for (int[] d : DIRS) {
            Material side = type(x + d[0], y, z + d[1]);
            if (rules.nearStorage(side)) return; // never next to a chest, hopper or comparator
            if (rules.passable(side) && rules.passable(type(x + d[0], y + 1, z + d[1]))) free++;
        }
        if (free >= 3) open.add(Spot.pack(x, y, z)); // not in a doorway or one-block corridor
    }

    private boolean standable(int x, int y, int z) {
        if (y < minY || y > maxY || shape != null && !shape.feet(x, y, z)) return false;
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
        long key = key(cx, cz);
        if (key != lastKey) {
            lastChunk = chunk(cx, cz);
            lastKey = key;
        }
        return lastChunk == null ? Material.BARRIER : lastChunk.getBlockType(x & 15, y, z & 15);
    }

    private ChunkSnapshot chunk(int cx, int cz) {
        long key = key(cx, cz);
        if (cache.containsKey(key)) return cache.get(key);
        drainReady();
        if (cache.containsKey(key)) return cache.get(key);
        CompletableFuture<ChunkSnapshot> f = request(cx, cz);
        prefetch(cx, cz);
        ChunkSnapshot snap;
        try {
            snap = f.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(cancelled ? "cancelled" : "couldn't load chunk " + cx + ", " + cz, e);
        }
        pending.remove(key);
        cache.put(key, snap);
        return snap;
    }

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
                long key = key(x, z);
                if (cache.containsKey(key) || pending.containsKey(key)) continue;
                if (pending.values().stream().filter(f -> !f.isDone()).count() >= MAX_IN_FLIGHT) return;
                request(x, z);
            }
        }
    }

    private CompletableFuture<ChunkSnapshot> request(int cx, int cz) {
        return pending.computeIfAbsent(key(cx, cz), k -> {
            CompletableFuture<ChunkSnapshot> f = new CompletableFuture<>();
            if (!plugin.isEnabled()) throw new IllegalStateException("cancelled");
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (cancelled) {
                    f.cancel(false);
                    return;
                }
                world.getChunkAtAsync(cx, cz, generate).whenComplete((chunk, ex) -> {
                    if (ex != null) f.completeExceptionally(ex);
                    else f.complete(chunk == null ? null : chunk.getChunkSnapshot(false, false, false));
                });
            });
            return f;
        });
    }

    private static long key(int cx, int cz) {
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

    private static final class LongList {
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
