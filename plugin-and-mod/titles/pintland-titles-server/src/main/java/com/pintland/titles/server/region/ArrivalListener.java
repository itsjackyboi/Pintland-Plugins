package com.pintland.titles.server.region;

import com.pintland.titles.server.PintlandTitlesPlugin;
import com.pintland.titles.server.place.Place;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Notices when a modded player walks into a place's WorldGuard region and asks the card service to
 * show it. Players without the mod are never even looked up.
 */
public final class ArrivalListener implements Listener {

    private final PintlandTitlesPlugin plugin;
    private final WorldGuardRegions regions;
    /** The places each modded player is standing in right now. */
    private final Map<UUID, Set<String>> inside = new ConcurrentHashMap<>();

    public ArrivalListener(PintlandTitlesPlugin plugin, WorldGuardRegions regions) {
        this.plugin = plugin;
        this.regions = regions;
    }

    /**
     * Called once the player's mod is welcomed, and after /titles reload. Logging in counts as the first
     * entry of the session, so the place you stand in shows its full card; after a reload, places
     * already seen this session stay quiet.
     */
    public void prime(Player p) {
        inside.remove(p.getUniqueId());
        check(p, p.getLocation(), true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        inside.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom(), to = e.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ() && from.getWorld() == to.getWorld()) {
            return; // only re-check when the player reaches a new block
        }
        check(e.getPlayer(), to, false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        // the player is moved after this event; look on the next tick
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) check(p, p.getLocation(), false); });
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        check(e.getPlayer(), e.getPlayer().getLocation(), false);
    }

    private void check(Player p, Location at, boolean login) {
        if (at == null || at.getWorld() == null || !plugin.channel().isModded(p)) {
            return;
        }
        Set<String> now = new LinkedHashSet<>();
        for (String region : regions.regionsAt(at)) {
            plugin.cards().places().byRegion(region).ifPresent(place -> now.add(place.id()));
        }
        Set<String> before = inside.put(p.getUniqueId(), now);
        Set<String> entered = new LinkedHashSet<>(now);
        if (before != null) {
            entered.removeAll(before);
        }
        pick(entered).ifPresent(place -> plugin.cards().arrive(p, place, login));
    }

    /**
     * Several places entered on the same step (a teleport, or a tavern on a town's edge): show one.
     * A point of interest wins over the town around it, since it is the more specific place.
     */
    private Optional<Place> pick(Set<String> entered) {
        Map<String, Place> all = plugin.cards().places().places();
        List<Place> candidates = entered.stream().map(all::get).filter(java.util.Objects::nonNull).toList();
        return candidates.stream().min(Comparator.comparing(Place::town));
    }
}
