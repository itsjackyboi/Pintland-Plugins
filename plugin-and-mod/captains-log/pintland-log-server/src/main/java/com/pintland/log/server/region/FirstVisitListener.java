package com.pintland.log.server.region;

import com.pintland.log.server.PintlandLogPlugin;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/** Writes a "first visit" entry the first time a player enters each WorldGuard region. */
public final class FirstVisitListener implements Listener {

    public static final String SEEN_KIND = "region";

    private final PintlandLogPlugin plugin;
    private final WorldGuardRegions regions;
    private final FirstVisitTracker tracker;

    public FirstVisitListener(PintlandLogPlugin plugin, WorldGuardRegions regions, FirstVisitTracker tracker) {
        this.plugin = plugin;
        this.regions = regions;
        this.tracker = tracker;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        prime(e.getPlayer());
    }

    /** Load a player's discovered places, then check where they are standing. Also used after /log reload. */
    public void prime(Player p) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> plugin.repository().seenKeys(uuid, SEEN_KIND)).whenComplete((seen, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not load discovered places for " + p.getName(), err);
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                tracker.loadSeen(uuid, seen);
                if (p.isOnline()) {
                    check(p, p.getLocation()); // a player can log in standing somewhere new
                }
            });
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        tracker.forget(e.getPlayer().getUniqueId().toString());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ() && from.getWorld() == to.getWorld()) {
            return; // only re-check when the player reaches a new block
        }
        check(e.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        check(e.getPlayer(), e.getTo());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        check(e.getPlayer(), e.getPlayer().getLocation());
    }

    /** Switching to survival inside a new place counts as arriving there. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        Player p = e.getPlayer();
        // The new mode is applied after this event, so look again on the next tick.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                check(p, p.getLocation());
            }
        });
    }

    private void check(Player p, Location at) {
        if (at == null || at.getWorld() == null) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        boolean tracked = plugin.logConfig().tracksTravel(p.getGameMode().name());
        Set<String> fresh = tracker.update(uuid, tracked ? regions.regionsAt(at) : Set.of(), tracked);
        for (String regionId : fresh) {
            long now = System.currentTimeMillis();
            plugin.database().submit(() -> plugin.repository().markSeen(uuid, SEEN_KIND, regionId, now))
                    .whenComplete((first, err) -> {
                        if (err != null || !Boolean.TRUE.equals(first)) {
                            return;
                        }
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (p.isOnline()) {
                                // The Places tab gets a card for the place itself, with a slot for a sketch later.
                                String name = tracker.displayName(regionId);
                                com.google.gson.JsonObject card = new com.google.gson.JsonObject();
                                card.addProperty("title", name);
                                card.addProperty("place", regionId);
                                var l = p.getLocation();
                                plugin.entries().writeAuto(p, "first-visit", Map.of(), regionId, null,
                                        "First visit. " + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ(), card);
                            }
                        });
                    });
        }
    }
}
