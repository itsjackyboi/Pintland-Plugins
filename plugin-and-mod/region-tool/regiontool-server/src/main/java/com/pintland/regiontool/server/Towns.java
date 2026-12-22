package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Volume;
import com.pintland.regiontool.common.net.Json;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The towns whose shape is more than WorldGuard can write down, kept in {@code towns.json}.
 *
 * <p>WorldGuard's own file holds each one as a plain outline. After WorldGuard loads (or reloads) its
 * regions, {@link #tend} puts the true shape back on every one of them, usually within a second. If
 * somebody reshapes a town with {@code /rg redefine} by hand, WorldGuard's version wins. The old shape is
 * still kept on file, and is used again if the region ever gets its old outline back (say, from a backup). Everything runs on the main thread; only {@link TownRegion#contains} is asked from others.
 */
public final class Towns {

    /**
     * @param parts   every part, the first one being the main one
     * @param around  ids of regions this one makes room for
     * @param outline what WorldGuard has on file, to recognise the region by
     */
    public record Town(List<Shape> parts, List<String> around, Shape outline) {}

    private final JavaPlugin plugin;
    private final Path file;
    private final Map<String, Map<String, Town>> worlds = new TreeMap<>();
    /** Regions a define is busy with right now: left alone until it is done. */
    private final Set<String> busy = new HashSet<>();
    private boolean readable = true;
    /** Towns already reported as not matching WorldGuard's outline. */
    private final Set<String> reported = new HashSet<>();

    public Towns(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("towns.json");
    }

    /** The shape of {@code towns.json}. */
    private record Book(Map<String, Map<String, Town>> worlds) {}

    public void load() {
        worlds.clear();
        readable = true;
        if (!Files.exists(file)) return;
        try {
            Book book = Json.GSON.fromJson(Files.readString(file), Book.class);
            book.worlds().forEach((w, towns) -> worlds.put(w, new TreeMap<>(towns)));
        } catch (IOException | RuntimeException e) {
            readable = false; // never write over a file that might still be rescued by hand
            worlds.clear();
            plugin.getLogger().severe("Could not read towns.json, so uneven towns are protected by their plain outline only. Fix or restore the file "
                    + "(towns.json.bak is the version before the last change), then /regiontool reload. " + e.getMessage());
        }
    }

    private void save() {
        if (!readable) {
            plugin.getLogger().severe("towns.json could not be read earlier, so it is not being overwritten. This change will be lost on restart.");
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("towns.json.tmp");
            Files.writeString(tmp, Json.GSON.toJson(new Book(worlds)), StandardCharsets.UTF_8);
            if (Files.exists(file)) Files.copy(file, file.resolveSibling("towns.json.bak"), StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save towns.json: " + e.getMessage());
        }
    }

    public int count() {
        return worlds.values().stream().mapToInt(Map::size).sum();
    }

    private static String key(String id) {
        return id.toLowerCase(Locale.ROOT);
    }

    public Town get(World w, String id) {
        return worlds.getOrDefault(w.getName(), Map.of()).get(key(id));
    }

    void setBusy(World w, String id, boolean on) {
        if (on) busy.add(w.getName() + "/" + key(id));
        else busy.remove(w.getName() + "/" + key(id));
    }

    /** The town a region is, or null when it is a plain one (or no longer matches the shape on file). */
    public Town of(World w, ProtectedRegion r) {
        Town t = get(w, r.getId());
        return t != null && t.outline().equals(RegionBridge.shapeOf(r)) ? t : null;
    }

    /** Every part of a region: the town's parts, or the region itself when it is a plain one. */
    public List<Shape> partsOf(World w, ProtectedRegion r) {
        Town t = of(w, r);
        Shape plain = RegionBridge.shapeOf(r);
        return t != null ? t.parts() : plain == null ? List.of() : List.of(plain);
    }

    /**
     * Has WorldGuard write its region file now, in the background. It would get round to it by itself, but
     * until then a crash or {@code /rg load} would bring back an outline that no longer fits the shape kept here.
     */
    void saveWorldGuard(RegionManager rm) {
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                rm.saveChanges();
            } catch (StorageException e) {
                plugin.getLogger().warning("WorldGuard could not save its regions just now: " + e.getMessage());
            }
        });
    }

    /** The blocks a region really owns. */
    public Volume volumeOf(World w, ProtectedRegion r) {
        return r instanceof TownRegion t ? t.shape() : new Volume(partsOf(w, r), List.of());
    }

    /** Gives a region its true shape, and remembers it. */
    void put(World w, RegionManager rm, ProtectedRegion r, List<Shape> parts, List<String> around, Shape outline) {
        worlds.computeIfAbsent(w.getName(), k -> new TreeMap<>()).put(key(r.getId()), new Town(List.copyOf(parts), List.copyOf(around), outline));
        save();
        apply(w, rm, r);
    }

    /** The region is a plain one again. */
    void forget(World w, String id) {
        Map<String, Town> m = worlds.get(w.getName());
        if (m != null && m.remove(key(id)) != null) save();
    }

    /** From now on {@code r} gives way to {@code winner} wherever both would own a block. */
    void makeRoom(World w, RegionManager rm, ProtectedRegion r, String winner) {
        Town t = of(w, r);
        List<Shape> parts = partsOf(w, r);
        Set<String> around = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (t != null) around.addAll(t.around());
        around.add(winner);
        put(w, rm, r, parts, List.copyOf(around), Volume.outline(parts));
    }

    /** {@code r} no longer gives way to {@code other}. */
    void stopMakingRoom(World w, RegionManager rm, ProtectedRegion r, String other) {
        Town t = of(w, r);
        if (t == null || t.around().stream().noneMatch(other::equalsIgnoreCase)) return;
        put(w, rm, r, t.parts(), t.around().stream().filter(a -> !a.equalsIgnoreCase(other)).toList(), t.outline());
    }

    private void apply(World w, RegionManager rm, ProtectedRegion r) {
        Town t = get(w, r.getId());
        List<Object> sources = new ArrayList<>();
        Volume v = new Volume(t.parts(), room(w, rm, t, sources));
        TownRegion town = new TownRegion(r.getId(), t.outline(), v);
        town.copyFrom(r); // flags, owners, members, priority and parent all stay
        town.madeFrom = sources;
        rm.addRegion(town);
    }

    /** The parts of every region this town goes round, noting what they came from. */
    private List<Shape> room(World w, RegionManager rm, Town t, List<Object> sources) {
        List<Shape> out = new ArrayList<>();
        sources.add(t);
        for (String id : t.around()) {
            ProtectedRegion o = rm.getRegion(id);
            if (o == null) continue; // that town is gone, so the space is ours again
            Town ot = get(w, id);
            sources.add(ot != null && o instanceof TownRegion ? ot : o);
            out.addAll(partsOf(w, o));
        }
        return out;
    }

    /** Puts true shapes back where WorldGuard has only the outline, and keeps them up to date with their neighbours. */
    public void tend() {
        for (World w : plugin.getServer().getWorlds()) {
            Map<String, Town> towns = worlds.get(w.getName());
            if (towns == null || towns.isEmpty()) continue;
            RegionManager rm = RegionBridge.manager(w);
            if (rm == null) continue;
            for (Map.Entry<String, Town> e : List.copyOf(towns.entrySet())) {
                if (busy.contains(w.getName() + "/" + e.getKey())) continue;
                ProtectedRegion r = rm.getRegion(e.getKey());
                if (r == null) continue;
                if (r instanceof TownRegion t) {
                    List<Object> sources = new ArrayList<>();
                    List<Shape> cuts = room(w, rm, e.getValue(), sources);
                    if (!same(sources, t.madeFrom)) {
                        t.reshape(new Volume(e.getValue().parts(), cuts));
                        t.madeFrom = sources;
                    }
                } else if (e.getValue().outline().equals(RegionBridge.shapeOf(r))) {
                    reported.remove(w.getName() + "/" + e.getKey());
                    apply(w, rm, r);
                } else if (reported.add(w.getName() + "/" + e.getKey())) {
                    plugin.getLogger().warning("Region " + r.getId() + " no longer has the outline the region tool gave it (reshaped by hand, or an older "
                            + "WorldGuard file), so WorldGuard's plain shape is used. The town's shape is still kept in towns.json.");
                }
            }
        }
    }

    private static boolean same(List<Object> a, List<Object> b) {
        if (b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }
}
