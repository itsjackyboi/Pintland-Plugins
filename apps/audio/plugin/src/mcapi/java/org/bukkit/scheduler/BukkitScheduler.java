package org.bukkit.scheduler;

import org.bukkit.plugin.Plugin;

/** Compile-only stub. Real interface provided by the server at runtime. */
public interface BukkitScheduler {
    BukkitTask runTaskTimerAsynchronously(Plugin plugin, Runnable task, long delay, long period);

    /** Main-thread one-shot. Required for anything touching Bukkit from a socket thread. */
    BukkitTask runTask(Plugin plugin, Runnable task);

    /** Main-thread repeating task, for the region heartbeat (WorldGuard is not thread-safe). */
    BukkitTask runTaskTimer(Plugin plugin, Runnable task, long delay, long period);

    /** Cancelled FIRST in onDisable, so nothing fires into a half-stopped server. */
    void cancelTasks(Plugin plugin);
}
