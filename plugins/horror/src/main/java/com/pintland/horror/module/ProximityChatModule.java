package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;

/**
 * Proximity text chat: a tagged player's message reaches only tagged players within range, and the
 * caught talk only among themselves. Players who are not tagged (admins) still see everything, and
 * their own messages are untouched.
 *
 * <p>Chat events arrive off the main thread, so positions come from a snapshot taken on the main
 * thread every few ticks instead of reading live player state.
 */
public final class ProximityChatModule extends ListenerModule {

    private record Spot(UUID world, double x, double y, double z, boolean dead) {
        double distanceSquared(Spot o) {
            double dx = x - o.x, dy = y - o.y, dz = z - o.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /** Replaced whole on every snapshot, so the chat thread never sees a half-built map. */
    private volatile Map<UUID, Spot> spots = Map.of();

    public ProximityChatModule(HorrorPlugin plugin) {
        super(plugin);
    }

    @Override
    public String key() {
        return "proximity-chat";
    }

    @Override
    protected void onStart() {
        snapshot();
        every(5, this::snapshot);
    }

    @Override
    protected void onStop() {
        spots = Map.of();
    }

    private void snapshot() {
        Map<UUID, Spot> next = new HashMap<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.roster().isTagged(p.getUniqueId())) {
                next.put(p.getUniqueId(), new Spot(p.getWorld().getUID(), p.getX(), p.getY(), p.getZ(),
                        plugin.session().isCaught(p.getUniqueId())));
            }
        }
        spots = next;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Spot from = spots.get(event.getPlayer().getUniqueId());
        if (from == null) {
            return;
        }
        double range = plugin.getConfig().getDouble("proximity-chat.range", 30);
        double rangeSq = range * range;
        event.viewers().removeIf(viewer -> {
            if (!(viewer instanceof Player p) || p.getUniqueId().equals(event.getPlayer().getUniqueId())) {
                return false;
            }
            Spot to = spots.get(p.getUniqueId());
            if (to == null) {
                return false; // untagged players see everything
            }
            if (from.dead() || to.dead()) {
                return from.dead() != to.dead(); // the dead talk only with the dead, anywhere
            }
            return !from.world().equals(to.world()) || from.distanceSquared(to) > rangeSq;
        });
    }
}
