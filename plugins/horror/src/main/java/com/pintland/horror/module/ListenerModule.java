package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;

/**
 * Base for modules that listen to events and run timers only while they are running. Event
 * handlers are registered in start() and unregistered in stop(), so a module that is off never
 * sees an event at all.
 */
public abstract class ListenerModule implements Module, Listener {

    protected final HorrorPlugin plugin;
    private final List<BukkitTask> tasks = new ArrayList<>();

    protected ListenerModule(HorrorPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public final void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        onStart();
    }

    @Override
    public final void stop() {
        HandlerList.unregisterAll(this);
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        onStop();
    }

    /** Runs a repeating task that is cancelled automatically when the module stops. */
    protected void every(long periodTicks, Runnable body) {
        long period = Math.max(1, periodTicks);
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, body, period, period));
    }

    /**
     * Runs a delayed task that is cancelled automatically if the module stops first. Also works
     * while the module is not running (for /horrortest); the task forgets itself once it has run.
     */
    protected void later(long delayTicks, Runnable body) {
        BukkitTask[] self = new BukkitTask[1];
        self[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            tasks.remove(self[0]);
            body.run();
        }, Math.max(1, delayTicks));
        tasks.add(self[0]);
    }

    protected void onStart() {
    }

    protected void onStop() {
    }
}
