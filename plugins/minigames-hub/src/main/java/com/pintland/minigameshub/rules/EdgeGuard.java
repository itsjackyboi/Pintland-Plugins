package com.pintland.minigameshub.rules;

import com.pintland.minigameshub.area.Area;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.UUID;

/**
 * Keeps match players inside the play area. The personal border they see stops walking; this stops everything
 * else (pearls, tridents, spears, boats, mounts, portals, commands), and the area's top and bottom too. The check
 * runs every tick on where players really are, so it doesn't matter how they got there.
 */
final class EdgeGuard implements Listener {

    /** How far another plugin may move a player where there is no edge: a nudge, not a warp. */
    private static final double NUDGE = 16;

    private final Rules rules;

    EdgeGuard(Rules rules) {
        this.rules = rules;
    }

    void tick() {
        RuleSet s = rules.set();
        if (s == null || !s.edge || s.area == null) return;
        for (UUID id : s.in) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead()) continue;
            Location l = p.getLocation();
            if (s.area.contains(l)) {
                // Somewhere to go back to: on solid ground if possible.
                if (p.isOnGround() || p.getGameMode() == GameMode.SPECTATOR || !s.lastInside.containsKey(id)) {
                    s.lastInside.put(id, l);
                }
                continue;
            }
            if (s.moving.contains(id)) continue;
            pushBack(s, p, l);
        }
    }

    private void pushBack(RuleSet s, Player p, Location now) {
        Location back = target(s.area, now, s.lastInside.get(p.getUniqueId()));
        back.setYaw(now.getYaw());
        back.setPitch(now.getPitch());
        if (!rules.teleport(p, back)) {
            Location centre = s.area.center();
            rules.teleport(p, centre);
        }
        p.setVelocity(new Vector());
        rules.warn(p, "edge");
    }

    /** The last place they stood, moved a little away from the edge if there's room. */
    private static Location target(Area area, Location now, Location last) {
        if (last == null || !now.getWorld().equals(area.world())) return last != null ? last.clone() : area.center();
        BoundingBox b = area.bounds();
        Location in = last.clone();
        in.setX(Math.max(b.getMinX() + 0.6, Math.min(b.getMaxX() - 0.6, in.getX())));
        in.setZ(Math.max(b.getMinZ() + 0.6, Math.min(b.getMaxZ() - 0.6, in.getZ())));
        return in.getBlock().isPassable() && in.clone().add(0, 1, 0).getBlock().isPassable() ? in : last.clone();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        RuleSet s = rules.of(p);
        if (s == null || s.moving.contains(p.getUniqueId())) return;
        TeleportCause cause = e.getCause();
        boolean portal = cause == TeleportCause.NETHER_PORTAL || cause == TeleportCause.END_PORTAL
                || cause == TeleportCause.END_GATEWAY;
        boolean refuse;
        if (cause == TeleportCause.COMMAND) {
            refuse = true;
        } else if (portal) {
            refuse = s.edge || !s.build;
        } else if (s.edge) {
            refuse = !s.area.contains(e.getTo());
        } else {
            boolean far = !e.getFrom().getWorld().equals(e.getTo().getWorld())
                    || e.getFrom().distanceSquared(e.getTo()) > NUDGE * NUDGE;
            refuse = cause == TeleportCause.PLUGIN && far && s.area != null && !s.area.contains(e.getTo());
        }
        if (!refuse) return;
        e.setCancelled(true);
        rules.warn(p, s.edge && cause != TeleportCause.COMMAND ? "edge" : "teleport-blocked");
    }

    /** Someone who dies comes back inside the play area, unless the game has a better place (at HIGHEST). */
    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        RuleSet s = rules.of(p);
        if (s == null) return;
        if (s.edge && s.area != null && !s.area.contains(e.getRespawnLocation())) e.setRespawnLocation(s.area.center());
        // The game client forgets a personal border when it respawns.
        Bukkit.getScheduler().runTask(rules.plugin(), () -> {
            if (p.isOnline() && rules.of(p) != null && p.getWorldBorder() != null) p.setWorldBorder(p.getWorldBorder());
        });
    }
}
