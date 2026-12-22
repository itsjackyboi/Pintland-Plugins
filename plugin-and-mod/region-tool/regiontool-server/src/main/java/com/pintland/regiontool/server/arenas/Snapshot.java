package com.pintland.regiontool.server.arenas;

import com.pintland.regiontool.api.Arena;
import com.pintland.regiontool.common.geom.Columns;
import com.pintland.regiontool.common.geom.Volume;
import java.util.List;
import java.util.Set;
import org.bukkit.util.BoundingBox;

/** An {@link Arena} as handed to other plugins. Built once from the file's entry and never touched again. */
final class Snapshot implements Arena {
    final ArenaBook.Entry entry;
    private final String world;
    private final Set<String> games;
    private final Columns shape;

    Snapshot(String world, ArenaBook.Entry entry) {
        this.world = world;
        this.entry = entry;
        this.games = entry.games() == null ? Set.of() : Set.copyOf(entry.games());
        this.shape = new Columns(new Volume(entry.parts(), entry.cuts() == null ? List.of() : entry.cuts()));
    }

    @Override
    public String id() {
        return entry.id();
    }

    @Override
    public String name() {
        return entry.name();
    }

    @Override
    public String town() {
        return entry.town();
    }

    @Override
    public boolean fullTown() {
        return entry.isFull();
    }

    @Override
    public String worldName() {
        return world;
    }

    @Override
    public boolean enabled() {
        return entry.enabled();
    }

    @Override
    public boolean allGames() {
        return entry.games() == null;
    }

    @Override
    public Set<String> games() {
        return games;
    }

    @Override
    public BoundingBox bounds() {
        Volume v = shape.volume;
        return new BoundingBox(v.minX, v.minY, v.minZ, v.maxX + 1.0, v.maxY + 1.0, v.maxZ + 1.0);
    }

    @Override
    public boolean contains(int x, int y, int z) {
        return shape.contains(x, y, z);
    }

    @Override
    public int[] column(int x, int z) {
        return shape.spans(x, z);
    }

    @Override
    public String toString() {
        return "Arena[" + entry.id() + " in " + world + "]";
    }
}
