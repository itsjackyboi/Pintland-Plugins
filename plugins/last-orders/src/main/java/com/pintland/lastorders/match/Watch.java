package com.pintland.lastorders.match;

import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * The dead see what a living teammate sees, and nothing else: no flying around, no enemies. With no teammate left they
 * watch the keg.
 */
final class Watch implements Listener {

    private static final double BACK = 5;

    private final Game game;
    private final Props props;
    private Entity camera;
    private Location cameraFor;
    private boolean ours;

    Watch(Game game, Props props) {
        this.game = game;
        this.props = props;
    }

    private List<Member> mates(Member m) {
        return game.members().stream().filter(o -> o.team == m.team && o.alive).toList();
    }

    /** Every tick, so nothing gets lost: a teammate far away, or one who has just died. */
    void tick() {
        for (Member m : game.members()) {
            if (m.alive || m.player.getGameMode() != GameMode.SPECTATOR) continue;
            List<Member> mates = mates(m);
            if (!mates.contains(m.watching)) {
                m.watching = mates.isEmpty() ? null : mates.getFirst();
                tell(m);
            }
            look(m, m.watching != null ? m.watching.player : camera());
        }
    }

    private void next(Member m) {
        List<Member> mates = mates(m);
        if (mates.size() < 2) return;
        m.watching = mates.get((mates.indexOf(m.watching) + 1) % mates.size());
        tell(m);
    }

    private void tell(Member m) {
        if (m.watching == null) game.texts().actionBar(m.player, "watching-keg");
        else game.texts().actionBar(m.player, "watching", com.pintland.minigameshub.kit.Texts.tag("player", m.watching.player.getName()));
    }

    private void look(Member m, Entity at) {
        if (at.equals(m.player.getSpectatorTarget())) return;
        allowed(() -> m.player.setSpectatorTarget(at));
    }

    private void allowed(Runnable r) {
        ours = true;
        try {
            r.run();
        } finally {
            ours = false;
        }
    }

    /** They're about to come back to life. */
    void release(Member m) {
        m.watching = null;
        if (m.player.getGameMode() == GameMode.SPECTATOR) allowed(() -> m.player.setSpectatorTarget(null));
    }

    void clear() {
        if (camera != null) camera.remove();
        camera = null;
        cameraFor = null;
    }

    /** A little above and beside the keg, looking at it. */
    private Entity camera() {
        Location keg = game.kegSpot();
        if (camera != null && camera.isValid() && keg.equals(cameraFor)) return camera;
        clear();
        cameraFor = keg;
        Location from = keg.clone().add(0, 0.8, 0), best = from;
        for (int i = 0; i < 8; i++) {
            Vector way = new Vector(Math.cos(i * Math.PI / 4), 0.6, Math.sin(i * Math.PI / 4)).normalize();
            RayTraceResult wall = from.getWorld().rayTraceBlocks(from, way, BACK, FluidCollisionMode.NEVER, true);
            double d = wall == null ? BACK : Math.max(0, wall.getHitPosition().distance(from.toVector()) - 0.4);
            Location l = from.clone().add(way.clone().multiply(d));
            if (l.distanceSquared(from) > best.distanceSquared(from)) best = l;
        }
        if (best != from) best.setDirection(from.toVector().subtract(best.toVector()));
        camera = props.forRound(game.match().track(best.getWorld().spawn(best, Interaction.class, e -> {
            e.setPersistent(false);
            e.setInteractionWidth(0);
            e.setInteractionHeight(0);
        })));
        return camera;
    }

    // ------------------------------------------------------------------ no other way to look around

    private boolean dead(org.bukkit.entity.Player p) {
        Member m = game.member(p);
        return m != null && !m.alive && !ours;
    }

    /** Sneaking stops the watching. Here it goes on to the next teammate instead. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStop(PlayerStopSpectatingEntityEvent e) {
        if (!dead(e.getPlayer())) return;
        e.setCancelled(true);
        next(game.member(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStart(PlayerStartSpectatingEntityEvent e) {
        if (dead(e.getPlayer())) e.setCancelled(true);
    }

    /** The number keys open a list of everybody. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE && dead(e.getPlayer())) e.setCancelled(true);
    }
}
