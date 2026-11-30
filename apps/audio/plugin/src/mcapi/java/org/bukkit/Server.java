package org.bukkit;

import java.util.Collection;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;

/** Compile-only stub. Real interface provided by the server at runtime. */
public interface Server {
    PluginManager getPluginManager();
    BukkitScheduler getScheduler();

    /** Signature must match Bukkit's exactly, wildcard included. */
    Collection<? extends Player> getOnlinePlayers();

    /** Null when that player is not online. */
    Player getPlayer(UUID id);

    /** Null when no online player matches. Used by admin commands. */
    Player getPlayer(String name);
}
