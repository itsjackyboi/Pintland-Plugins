package com.pintland.minigameshub.world;

import com.pintland.minigameshub.area.Shape;
import com.pintland.regiontool.api.Arena;
import com.pintland.regiontool.api.ArenaService;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * The play areas drawn with the Pintland Region Tool. The only class that knows that plugin's types, and it's only
 * touched when the plugin is there, so the hub runs without it.
 */
public final class Arenas {

    /** What the hub needs to know about one play area, and the part of it that takes work to find out. */
    private record Known(Arena arena, Drawn shape) {}

    private static final Map<String, Known> KNOWN = new HashMap<>();
    private static boolean warned;

    private Arenas() {}

    /** A drawn play area as the scan and the edge see it. */
    private record Drawn(Arena arena, BoundingBox box) implements Shape {
        @Override
        public boolean contains(int x, int y, int z) {
            return arena.contains(x, y, z);
        }

        @Override
        public int[] column(int x, int z) {
            return arena.column(x, z);
        }

        @Override
        public BoundingBox bounds() {
            return box.clone();
        }
    }

    /** Every drawn play area, also the ones switched off. Null if none was ever drawn or the Region Tool isn't there. */
    public static List<City> all(Logger log) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PintlandRegionTool")) return null;
        try {
            return read();
        } catch (LinkageError | RuntimeException e) {
            // LinkageError: a Region Tool from before play areas.
            if (!warned) log.warning("The Pintland Region Tool is there, but its play areas can't be read (needs 0.3.0): " + e);
            warned = true;
            return null;
        }
    }

    private static List<City> read() {
        ArenaService service = Bukkit.getServicesManager().load(ArenaService.class);
        List<Arena> all = service == null ? List.of() : service.all();
        if (all.isEmpty()) return null;
        List<City> out = new ArrayList<>();
        for (Arena a : all) {
            // An arena object never changes, so what was worked out for it stays right.
            Known k = KNOWN.get(a.id());
            if (k == null || k.arena != a) KNOWN.put(a.id(), k = new Known(a, new Drawn(a, a.bounds())));
            World w = a.world();
            out.add(new City(a.id(), a.name(), a.town(), a.fullTown(), w, k.shape, a.enabled(),
                    a.allGames() ? null : a.games()));
        }
        KNOWN.keySet().retainAll(all.stream().map(Arena::id).toList());
        return out;
    }
}
