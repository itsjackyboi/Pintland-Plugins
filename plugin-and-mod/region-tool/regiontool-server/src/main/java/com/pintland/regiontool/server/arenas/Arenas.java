package com.pintland.regiontool.server.arenas;

import com.pintland.regiontool.api.Arena;
import com.pintland.regiontool.api.ArenaService;
import com.pintland.regiontool.api.ArenasChangedEvent;
import com.pintland.regiontool.common.arena.ArenaRules;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Solid;
import com.pintland.regiontool.common.geom.Volume;
import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

/**
 * The play areas: what the mod may do with them, and what other plugins get to see of them.
 *
 * <p>Nothing in here writes to WorldGuard, {@code towns.json}, {@code borders.yml} or a WorldEdit selection.
 */
public final class Arenas implements ArenaService {

    private final JavaPlugin plugin;
    private final ArenaBook book;
    /** What other plugins see: replaced as a whole, so any thread can read it. */
    private volatile Map<String, Arena> live = Map.of();
    private boolean started;

    public Arenas(JavaPlugin plugin) {
        this.plugin = plugin;
        this.book = new ArenaBook(plugin.getDataFolder().toPath().resolve("arenas.json"));
    }

    /** Reads the file, at startup and on /regiontool reload. */
    public void load() {
        book.load();
        if (book.trouble() != null) {
            plugin.getLogger().severe("arenas.json has a problem, so it will not be written to until it is repaired: " + book.trouble()
                    + ". Repair it, or put arenas.json.bak back (the version before the last change), then /regiontool reload.");
        }
        publish();
        started = true;
    }

    /** Hands out new snapshots for whatever changed, and says so. */
    private void publish() {
        Map<String, Arena> was = live;
        List<Arena> all = new ArrayList<>();
        book.worlds().forEach((world, entries) -> entries.values().forEach(e -> {
            // an arena that didn't change stays the same object, with everything it has worked out
            Arena old = was.get(e.id());
            all.add(old instanceof Snapshot s && s.entry.equals(e) && s.worldName().equals(world) ? s : new Snapshot(world, e));
        }));
        all.sort(Comparator.comparing((Arena a) -> a.town() == null).thenComparing(a -> a.town() == null ? "" : a.town(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(a -> !a.fullTown()).thenComparing(Arena::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Arena::id));
        Map<String, Arena> next = new LinkedHashMap<>();
        for (Arena a : all) next.put(a.id(), a);
        Set<String> changed = new HashSet<>();
        for (Arena a : all) if (was.get(a.id()) != a) changed.add(a.id());
        for (String id : was.keySet()) if (!next.containsKey(id)) changed.add(id);
        live = java.util.Collections.unmodifiableMap(next);
        if (!changed.isEmpty() && started) Bukkit.getPluginManager().callEvent(new ArenasChangedEvent(changed));
    }

    // ---- for other plugins --------------------------------------------------------------------

    @Override
    public int apiVersion() {
        return 1;
    }

    @Override
    public List<Arena> all() {
        return List.copyOf(live.values());
    }

    @Override
    public Arena get(String id) {
        return id == null ? null : live.get(id);
    }

    /** One arena in full, for /regiontool arena. */
    public String describe(String id) {
        if (!(live.get(id) instanceof Snapshot s)) return id + ": none";
        ArenaBook.Entry e = s.entry;
        return id + ": " + e.parts().stream().map(Shape::toString).collect(java.util.stream.Collectors.joining(" + "))
                + (e.cuts() == null ? "" : " without " + e.cuts().stream().map(Shape::toString).collect(java.util.stream.Collectors.joining(" and ")));
    }

    // ---- for the mod --------------------------------------------------------------------------

    private static Messages.Arena message(ArenaBook.Entry e) {
        return e == null ? null : new Messages.Arena(e.id(), e.name(), e.town(), e.isFull(), e.parts(), e.cuts(), e.games(), e.enabled());
    }

    public Messages.Arenas near(World w, int x0, int z0, int x1, int z1) {
        List<Messages.Arena> out = new ArrayList<>();
        for (Arena a : live.values()) {
            if (!a.worldName().equals(w.getName())) continue;
            BoundingBox b = a.bounds();
            if (b.getMaxX() > x0 && b.getMinX() <= x1 && b.getMaxZ() > z0 && b.getMinZ() <= z1) out.add(message(((Snapshot) a).entry));
        }
        return new Messages.Arenas(w.getName(), out, book.deletedIn(w.getName()).stream().limit(20).map(Arenas::message).toList(), games(), book.towns(w.getName()));
    }

    /**
     * The games that are installed right now, from Bukkit's services manager, or null when the minigames hub
     * isn't there. The hub's class is found by its name, so this plugin doesn't need the hub in any way.
     */
    private List<Messages.Game> games() {
        Class<?> hub = null;
        for (Class<?> c : Bukkit.getServicesManager().getKnownServices()) {
            if (c.getName().equals("com.pintland.minigameshub.api.Minigame")) hub = c;
        }
        if (hub == null) return Bukkit.getPluginManager().isPluginEnabled("PintlandMinigamesHub") ? List.of() : null;
        List<Messages.Game> out = new ArrayList<>();
        for (RegisteredServiceProvider<?> p : Bukkit.getServicesManager().getRegistrations(hub)) {
            try {
                String id = (String) hub.getMethod("id").invoke(p.getProvider());
                String name = ArenaRules.cleanName((String) hub.getMethod("displayName").invoke(p.getProvider()));
                if (ArenaRules.isGameId(id)) out.add(new Messages.Game(id, name == null ? id : name));
            } catch (ReflectiveOperationException | RuntimeException e) {
                plugin.getLogger().warning("Could not ask a minigame of " + p.getPlugin().getName() + " for its name: " + e);
            }
        }
        out.sort(Comparator.comparing(Messages.Game::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Checks and saves what the mod sent. */
    public Messages.ArenaResult save(World w, Messages.ArenaSave m) {
        Messages.Arena a = m.arena();
        return attempt("save", m.ref(), () -> {
            if (a == null) throw new ArenaBook.Refused("Nothing to save.");
            int lo = w.getMinHeight(), hi = w.getMaxHeight() - 1;
            String problem = a.parts() == null ? null : ArenaRules.problem(a.parts(), a.cuts());
            if (problem != null) throw new ArenaBook.Refused("Can't save this play area: " + problem + ".");
            List<Shape> parts = a.parts() == null ? null : a.parts().stream().map(s -> s.clampY(lo, hi)).toList();
            return book.save(w.getName(), new ArenaBook.Entry(a.id(), a.name(), a.town(), a.full(), parts, a.cuts(), a.games(), a.enabled()));
        }, e -> "Saved " + e.name() + "." + (e.enabled() ? "" : " It is switched off."));
    }

    /**
     * Copies the exact blocks of a region.
     *
     * @param blocks what the region protects right now
     * @param into   an arena that gets this shape, or null for a new one named after the region
     */
    public Messages.ArenaResult copyRegion(World w, String regionId, Volume blocks, String into, int ref) {
        return attempt("region", ref, () -> {
            List<Shape> parts = Arrays.stream(blocks.parts).map(s -> s.shape).toList();
            // neighbours that don't reach it take nothing away
            List<Shape> cuts = Arrays.stream(blocks.cuts).filter(c -> touches(c, blocks)).map(c -> c.shape).toList();
            if (into != null) {
                ArenaBook.Entry e = book.get(w.getName(), into);
                if (e == null) throw new ArenaBook.Refused("That play area isn't there any more. Somebody may have deleted it.");
                return book.save(w.getName(), new ArenaBook.Entry(e.id(), e.name(), e.town(), e.full(), parts, cuts, e.games(), e.enabled()));
            }
            String name = ArenaRules.nameFromRegion(regionId);
            return book.save(w.getName(), new ArenaBook.Entry(null, name, name, true, parts, cuts, null, true));
        }, e -> into != null ? e.name() + " now has the shape of the region " + regionId + "."
                : "Saved " + e.name() + ", an exact copy of the region " + regionId + ". Rename it if you like, then press Save.");
    }

    private static boolean touches(Solid c, Volume v) {
        return c.foot.minX <= v.maxX && c.foot.maxX >= v.minX && c.foot.minZ <= v.maxZ && c.foot.maxZ >= v.minZ
                && c.shape.minY() <= v.maxY && c.shape.maxY() >= v.minY;
    }

    public Messages.ArenaResult act(World w, Messages.ArenaDo m) {
        String world = w.getName(), action = m.action() == null ? "" : m.action();
        return attempt(action, m.ref(), () -> switch (action) {
            case "copy" -> book.duplicate(world, m.id());
            case "delete" -> book.delete(world, m.id(), System.currentTimeMillis());
            case "restore" -> book.restore(world, m.id());
            case "on", "off" -> book.enable(world, m.id(), action.equals("on"));
            default -> throw new ArenaBook.Refused("This server's plugin can't do that. It may need an update.");
        }, e -> switch (action) {
            case "copy" -> "Made " + e.name() + ". Change it, then press Save.";
            case "delete" -> "Deleted " + e.name() + ". You can bring it back under Recently deleted.";
            case "restore" -> e.name() + " is back.";
            case "on" -> e.name() + " is switched on.";
            default -> e.name() + " is switched off. No game will use it.";
        });
    }

    private interface Change {
        ArenaBook.Entry run() throws ArenaBook.Refused;
    }

    private Messages.ArenaResult attempt(String action, int ref, Change change, java.util.function.Function<ArenaBook.Entry, String> message) {
        try {
            ArenaBook.Entry e = change.run();
            publish();
            return new Messages.ArenaResult("ok", action, message.apply(e), message(e), ref);
        } catch (ArenaBook.Refused r) {
            return new Messages.ArenaResult("error", action, r.getMessage(), null, ref);
        } catch (RuntimeException e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not " + action + " a play area", e);
            return new Messages.ArenaResult("error", action, "That didn't work, and nothing was changed. The server's log says why.", null, ref);
        }
    }
}
