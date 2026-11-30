package com.pintland.log.server.region;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Location;

/**
 * The only class that touches WorldGuard. Loaded only when WorldGuard is installed, so the
 * plugin still starts without it (first-visit entries are then simply off).
 */
public final class WorldGuardRegions {

    private final RegionQuery query;

    public WorldGuardRegions() {
        this.query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
    }

    /** Region ids at a spot, most specific (highest priority) first. */
    public Set<String> regionsAt(Location location) {
        ApplicableRegionSet set = query.getApplicableRegions(BukkitAdapter.adapt(location));
        List<ProtectedRegion> sorted = new ArrayList<>();
        set.forEach(sorted::add);
        sorted.sort(Comparator.comparingInt(ProtectedRegion::getPriority).reversed());
        Set<String> ids = new LinkedHashSet<>();
        for (ProtectedRegion r : sorted) {
            ids.add(r.getId());
        }
        return ids;
    }

    /** Every region id in every loaded world (for "visit every place"), __global__ left out. */
    public Set<String> allRegionIds() {
        Set<String> ids = new LinkedHashSet<>();
        var container = WorldGuard.getInstance().getPlatform().getRegionContainer();
        for (org.bukkit.World w : org.bukkit.Bukkit.getWorlds()) {
            var mgr = container.get(BukkitAdapter.adapt(w));
            if (mgr != null) {
                mgr.getRegions().keySet().stream().filter(id -> !"__global__".equals(id)).forEach(ids::add);
            }
        }
        return ids;
    }
}
