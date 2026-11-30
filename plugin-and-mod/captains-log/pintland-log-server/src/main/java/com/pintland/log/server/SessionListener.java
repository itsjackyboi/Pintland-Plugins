package com.pintland.log.server;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/** Forgets per-player protocol state when someone leaves. */
final class SessionListener implements Listener {

    private final PintlandLogPlugin plugin;

    SessionListener(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.channel().forget(e.getPlayer());
    }
}
