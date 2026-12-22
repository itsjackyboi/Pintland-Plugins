package com.pintland.minigameshub.rules;

import com.pintland.minigameshub.api.Spot;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Everything a match changes in the world, so it can all be undone, even after a crash. Each change is added to
 * changes.log <em>before</em> it happens:
 * <ul>
 *   <li>how a block looked before the match placed something there or a player used it (doors, levers...);</li>
 *   <li>every item, arrow, orb, display or mob the match created.</li>
 * </ul>
 * Anything in a chunk that isn't loaded is put right the moment that chunk loads, however long that takes.
 *
 * <p>The server saves chunks every few minutes, so for a while after the cleanup the copy on disk can still show the
 * match. Entries therefore stay in the file for {@link #SETTLE_MILLIS} after they're done: if the server crashes in
 * that time, the old chunk is cleaned again when it comes back.
 *
 * <p>Lines: {@code B} a block to put back, {@code S} one already put back (only redone if the match's block is there
 * again), {@code E} an entity to remove, {@code P} a world where PvP was switched on.
 */
public final class WorldChanges {

    private static final long SETTLE_MILLIS = 15 * 60_000;
    private static final int MAX_ORPHANS = 5_000;

    private record Key(String world, long pos) {
        static Key of(Block b) {
            return new Key(b.getWorld().getName(), Spot.pack(b.getX(), b.getY(), b.getZ()));
        }
    }

    private static final class Entry {
        final String original;
        boolean placed;    // the match put a block here (its contents are wiped before it goes)
        boolean overdue;   // its match is over: restore as soon as the chunk is loaded
        Material onlyIf;   // already restored once: only again if this is what's there

        Entry(String original, boolean placed) {
            this.original = original;
            this.placed = placed;
        }
    }

    private record Settled(Material was, String original, long until) {}

    private final Plugin plugin;
    private final Path file;
    private final Logger log;
    private final Map<Key, Entry> blocks = new LinkedHashMap<>();
    private final Map<Key, Settled> settled = new LinkedHashMap<>();
    private final Set<UUID> entities = new HashSet<>();        // made by the running match, still there
    private final Set<UUID> past = new HashSet<>();            // every entity the match made, also picked-up ones
    private final Map<UUID, Long> settledEntities = new HashMap<>();
    private final Set<UUID> orphans = new LinkedHashSet<>();   // to remove when they load
    private final Set<String> pvp = new HashSet<>();
    private boolean crashed;

    public WorldChanges(Plugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "changes.log").toPath();
        this.log = plugin.getLogger();
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::forgetSettled, 1200, 1200);
    }

    // ------------------------------------------------------------------ recording

    /** Remembers how a block looks now, the first time the match is about to change it. */
    public void remember(Block b) {
        remember(b, b.getBlockData().getAsString(), false);
    }

    /** Remembers a block a player has just placed a temporary block over. */
    public void rememberPlaced(Block b, BlockData before) {
        remember(b, before.getAsString(), true);
    }

    private void remember(Block b, String original, boolean placed) {
        Key k = Key.of(b);
        Entry e = blocks.get(k);
        if (e == null) {
            e = new Entry(original, placed);
            blocks.put(k, e);
            settled.remove(k);
        } else if (!placed || e.placed) {
            return;
        } else {
            e.placed = true;
        }
        append(line(k, e));
    }

    /** Someone built where a match's block has been put back: from now on whatever is there is theirs. */
    void builtOver(Block b) {
        if (!settled.isEmpty() && settled.remove(Key.of(b)) != null) rewrite();
    }

    /** Puts down a block that belongs to the match. */
    public void place(Block b, BlockData data) {
        if (!isPlaced(b) && b.getState(false) instanceof TileState) {
            throw new IllegalArgumentException("There is a block with contents at " + b.getX() + " " + b.getY() + " " + b.getZ()
                    + "; a match can't replace it.");
        }
        remember(b, b.getBlockData().getAsString(), true);
        b.setBlockData(data, false);
    }

    public boolean isPlaced(Block b) {
        if (blocks.isEmpty()) return false;
        Entry e = blocks.get(Key.of(b));
        return e != null && e.placed;
    }

    /** Puts one placed block back straight away. */
    public void unplace(Block b) {
        Key k = Key.of(b);
        Entry e = blocks.get(k);
        if (e == null || !e.placed) return;
        restore(k, e);
        blocks.remove(k);
        append(line(k, settled.get(k)));
    }

    public void track(Entity e) {
        entities.add(e.getUniqueId());
        if (past.add(e.getUniqueId())) append("E|" + e.getUniqueId());
    }

    public boolean isTracked(UUID id) {
        return entities.contains(id);
    }

    /** Picked up, merged or despawned. It stays in the file: after a crash the chunk on disk may still have it. */
    void gone(UUID id) {
        entities.remove(id);
        orphans.remove(id);
    }

    /** Match players must be able to fight even in a world where PvP is off. */
    public void allowPvp(World w) {
        if (w.getPVP() || !pvp.add(w.getName())) return;
        append("P|" + w.getName());
        w.setPVP(true);
    }

    /** True while PvP is only on in this world because of a match. */
    public boolean pvpIsOurs(World w) {
        return pvp.contains(w.getName());
    }

    // ------------------------------------------------------------------ undoing

    /** Puts everything back. Blocks and entities in unloaded chunks follow when those load. Main thread only. */
    public void restoreAll() {
        int before = blocks.size(), removed = 0;
        for (Entry e : blocks.values()) e.overdue = true;
        long until = System.currentTimeMillis() + SETTLE_MILLIS;
        for (UUID id : List.copyOf(entities)) {
            Entity en = Bukkit.getEntity(id);
            if (en != null) {
                en.remove();
                removed++;
            } else {
                orphans.add(id);
            }
        }
        for (UUID id : past) if (!orphans.contains(id)) settledEntities.put(id, until);
        entities.clear();
        past.clear();
        while (orphans.size() > MAX_ORPHANS) orphans.remove(orphans.iterator().next());
        for (String name : List.copyOf(pvp)) {
            World w = Bukkit.getWorld(name);
            if (w == null) continue;
            w.setPVP(false);
            pvp.remove(name);
        }
        Map<Key, Entry> toggled = new LinkedHashMap<>();
        blocks.forEach((k, e) -> {
            if (!e.placed) toggled.put(k, e);
        });
        restoreOverdue(null);
        rewrite();
        // Ask for the rest now, so it doesn't have to wait for someone to walk by.
        if (plugin.isEnabled()) {
            Set<String> asked = new HashSet<>();
            for (Key k : List.copyOf(blocks.keySet())) {
                World w = Bukkit.getWorld(k.world);
                int cx = Spot.x(k.pos) >> 4, cz = Spot.z(k.pos) >> 4;
                if (w != null && asked.add(k.world + cx + "," + cz)) w.getChunkAtAsync(cx, cz, false);
            }
            // Redstone set off by levers and buttons may still be moving: check the doors once more.
            if (!toggled.isEmpty()) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> toggled.forEach((k, e) -> {
                    if (!blocks.containsKey(k) && loaded(k)) again(k, e);
                }), 30);
            }
        }
        if (before + removed > 0) {
            log.info("World cleanup: " + (before - blocks.size()) + " block(s) put back, " + removed + " leftover(s) removed"
                    + (blocks.isEmpty() ? "." : "; " + blocks.size() + " more when their chunks load."));
        }
    }

    /** The server went down with a match in the world, or just after one. */
    public boolean hasLeftovers() {
        return crashed;
    }

    /** A clean stop: the server saves every chunk after this, so nothing needs a second look. */
    public void close() {
        settled.clear();
        settledEntities.clear();
        rewrite();
    }

    /** A chunk loaded: put back what a finished match left in it. */
    void onChunkLoad(Chunk chunk) {
        if (!blocks.isEmpty() && restoreOverdue(chunk) > 0) rewrite();
    }

    private int restoreOverdue(Chunk only) {
        int done = 0;
        // Levers and buttons first: they power doors and pistons, which then get their own state back.
        for (boolean power : new boolean[]{true, false}) {
            for (Map.Entry<Key, Entry> e : new ArrayList<>(blocks.entrySet())) {
                Key k = e.getKey();
                if (!e.getValue().overdue || isPower(e.getValue().original) != power) continue;
                if (only != null) {
                    if (!only.getWorld().getName().equals(k.world) || Spot.x(k.pos) >> 4 != only.getX()
                            || Spot.z(k.pos) >> 4 != only.getZ()) continue;
                } else if (!loaded(k)) {
                    continue;
                }
                restore(k, e.getValue());
                blocks.remove(k);
                done++;
            }
        }
        return done;
    }

    private static boolean isPower(String data) {
        return data.startsWith("minecraft:lever") || data.contains("_button[");
    }

    private static boolean loaded(Key k) {
        World w = Bukkit.getWorld(k.world);
        return w != null && w.isChunkLoaded(Spot.x(k.pos) >> 4, Spot.z(k.pos) >> 4);
    }

    private static Block block(Key k) {
        return Bukkit.getWorld(k.world).getBlockAt(Spot.x(k.pos), Spot.y(k.pos), Spot.z(k.pos));
    }

    private void restore(Key k, Entry e) {
        try {
            Block b = block(k);
            Material was = b.getType();
            settled.put(k, new Settled(e.onlyIf != null ? e.onlyIf : was, e.original, System.currentTimeMillis() + SETTLE_MILLIS));
            if (e.onlyIf != null && e.onlyIf != was) return;
            // Empty a match chest first so nothing spills when it goes.
            if (e.placed && b.getState(false) instanceof Container c) c.getInventory().clear();
            BlockData original = Bukkit.createBlockData(e.original);
            Material m = original.getMaterial();
            if (!b.getBlockData().equals(original)) b.setBlockData(original, m == Material.LEVER || Tag.BUTTONS.isTagged(m));
        } catch (RuntimeException ex) {
            log.log(Level.WARNING, "Couldn't put back the block at " + Spot.x(k.pos) + " " + Spot.y(k.pos) + " "
                    + Spot.z(k.pos) + " in " + k.world, ex);
        }
    }

    private void again(Key k, Entry e) {
        Block b = block(k);
        BlockData original = Bukkit.createBlockData(e.original);
        if (b.getType() == original.getMaterial() && !b.getBlockData().equals(original)) b.setBlockData(original, false);
    }

    /** Of the entities that just loaded, the ones an earlier cleanup couldn't reach. They must be removed now. */
    List<Entity> takeOrphans(List<Entity> loaded) {
        List<Entity> gone = new ArrayList<>();
        if (orphans.isEmpty()) return gone;
        for (Entity e : loaded) if (orphans.remove(e.getUniqueId())) gone.add(e);
        for (Entity e : gone) settledEntities.put(e.getUniqueId(), System.currentTimeMillis() + SETTLE_MILLIS);
        return gone;
    }

    private void forgetSettled() {
        long now = System.currentTimeMillis();
        if (settled.values().removeIf(s -> s.until < now) | settledEntities.values().removeIf(t -> t < now)) rewrite();
    }

    // ------------------------------------------------------------------ disk

    private static String line(Key k, Entry e) {
        return "B|" + k.world + "|" + k.pos + "|" + (e.placed ? 1 : 0) + "|" + e.original;
    }

    private static String line(Key k, Settled s) {
        return "S|" + k.world + "|" + k.pos + "|" + s.was.name() + "|" + s.original;
    }

    private void append(String line) {
        try {
            Files.writeString(file, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.log(Level.SEVERE, "Couldn't write changes.log; a crash now could leave match blocks behind", e);
        }
    }

    private void rewrite() {
        StringBuilder out = new StringBuilder();
        blocks.forEach((k, e) -> out.append(line(k, e)).append('\n'));
        settled.forEach((k, s) -> out.append(line(k, s)).append('\n'));
        for (Set<UUID> ids : List.of(past, settledEntities.keySet())) ids.forEach(id -> out.append("E|").append(id).append('\n'));
        orphans.forEach(id -> out.append("O|").append(id).append('\n'));
        pvp.forEach(w -> out.append("P|").append(w).append('\n'));
        try {
            Path tmp = file.resolveSibling("changes.log.tmp");
            Files.writeString(tmp, out, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.log(Level.SEVERE, "Couldn't save changes.log", e);
        }
    }

    private void load() {
        if (!Files.isRegularFile(file)) return;
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.log(Level.SEVERE, "Couldn't read changes.log", e);
            return;
        }
        for (String line : lines) {
            try {
                String[] p = line.split("\\|", 5);
                switch (p[0]) {
                    case "B" -> blocks.put(new Key(p[1], Long.parseLong(p[2])), new Entry(p[4], p[3].equals("1")));
                    case "S" -> {
                        Entry e = new Entry(p[4], true);
                        e.onlyIf = Material.valueOf(p[3]);
                        blocks.put(new Key(p[1], Long.parseLong(p[2])), e);
                    }
                    case "E", "O" -> orphans.add(UUID.fromString(p[1]));
                    case "P" -> pvp.add(p[1]);
                    default -> { }
                }
                crashed |= !p[0].equals("O") && !p[0].isEmpty();
            } catch (RuntimeException e) {
                log.warning("Skipped a broken line in changes.log: " + line); // cut off by a crash
            }
        }
    }
}
