package com.pintland.minigames;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One repeating task (default: every 20 ticks) that invites players to games when they walk
 * into a trigger point's radius. Each player is only checked against games in their own
 * world, using squared distances. No file I/O happens here.
 */
public final class ProximityTask implements Runnable, Listener {

    private final PintlandMinigamesPlugin plugin;

    /** Games each player is currently inside the radius of. Cleared on leave/quit. */
    private final Map<UUID, Set<String>> inside = new HashMap<>();
    /** Last invite time (epoch millis) per player, per game id. Drives the cooldown. */
    private final Map<UUID, Map<String, Long>> lastInvite = new HashMap<>();

    public ProximityTask(PintlandMinigamesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        long now = System.currentTimeMillis();
        long cooldown = plugin.config().cooldownMillis();

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Location loc = player.getLocation();
            Set<String> playerInside = inside.get(player.getUniqueId());

            for (Game game : plugin.games().inWorld(loc.getWorld().getName())) {
                double dx = loc.getX() - game.x();
                double dy = loc.getY() - game.y();
                double dz = loc.getZ() - game.z();
                boolean near = dx * dx + dy * dy + dz * dz <= game.radiusSquared();
                boolean wasInside = playerInside != null && playerInside.contains(game.id());

                if (near && !wasInside) {
                    if (playerInside == null) {
                        playerInside = new HashSet<>();
                        inside.put(player.getUniqueId(), playerInside);
                    }
                    playerInside.add(game.id());
                    onEnter(player, game, now, cooldown);
                } else if (!near && wasInside) {
                    playerInside.remove(game.id()); // can trigger again on re-entry, once the cooldown is over
                }
            }

            // Drop "inside" flags for games in other worlds (player changed world) or games that no longer exist.
            if (playerInside != null) {
                String world = loc.getWorld().getName();
                playerInside.removeIf(id -> {
                    Game g = plugin.games().get(id);
                    return g == null || !g.world().equals(world);
                });
            }
        }
    }

    private void onEnter(Player player, Game game, long now, long cooldown) {
        Map<String, Long> times = lastInvite.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
        Long last = times.get(game.id());
        if (last != null && now - last < cooldown) {
            return;
        }
        if (game.paid() && !canAfford(player, game)) {
            return;
        }
        times.put(game.id(), now);
        player.sendMessage(buildInvite(game));
    }

    // =========================================================================
    //  INVITE MESSAGE: the one place the chat invite is built.
    //  The text/colors come from `invite-message` in config.yml (<game> = display name).
    //  The whole line opens the game URL on click and shows the URL on hover.
    // =========================================================================
    Component buildInvite(Game game) {
        Component text = MiniMessage.miniMessage().deserialize(
                plugin.config().inviteMessage(),
                Placeholder.unparsed("game", game.displayName()));
        return text
                .clickEvent(ClickEvent.openUrl(game.url()))
                .hoverEvent(HoverEvent.showText(Component.text(game.url(), NamedTextColor.GRAY)));
    }

    // =========================================================================
    //  MONETIZATION HOOK (stub). Only called for games with `paid: true`.
    //  Later, with the in-house Vault-based economy:
    //    - soft-depend on Vault in plugin.yml
    //    - look up net.milkbowl.vault.economy.Economy via the ServicesManager in onEnable
    //    - return economy.has(player, price) here (and charge when the round starts)
    //  No pricing, currency or Vault dependency exists yet.
    // =========================================================================
    boolean canAfford(Player player, Game game) {
        return true;
    }

    /** Forget all per-player state for a game (called when a game is removed). */
    public void forget(String gameId) {
        inside.values().forEach(set -> set.remove(gameId));
        lastInvite.values().forEach(map -> map.remove(gameId));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Cooldowns are kept (memory only) so rejoining doesn't bypass them; "inside" state is reset.
        inside.remove(event.getPlayer().getUniqueId());
    }
}
