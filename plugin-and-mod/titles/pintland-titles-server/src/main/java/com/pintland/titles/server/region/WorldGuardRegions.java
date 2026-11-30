package com.pintland.titles.server.region;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * The only class that touches WorldGuard. Loaded only when WorldGuard is installed, so the
 * plugin still starts without it (title cards are then simply off).
 */
public final class WorldGuardRegions {

    private final RegionQuery query;

    public WorldGuardRegions() {
        this.query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
    }

    public Set<String> regionsAt(Location location) {
        ApplicableRegionSet set = query.getApplicableRegions(BukkitAdapter.adapt(location));
        Set<String> ids = new HashSet<>();
        for (ProtectedRegion r : set) {
            ids.add(r.getId());
        }
        return ids;
    }

    /** Every region id in every world, lower case, for /titles check. */
    public Set<String> allRegionIds() {
        Set<String> ids = new HashSet<>();
        for (World w : Bukkit.getWorlds()) {
            var mgr = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(w));
            if (mgr != null) {
                mgr.getRegions().keySet().forEach(id -> ids.add(id.toLowerCase(Locale.ROOT)));
            }
        }
        return ids;
    }
}
