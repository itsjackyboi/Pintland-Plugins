package com.pintland.quietupdates;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Unregisters the PlayerJoinEvent listeners that MagmaCore (shaded into each MagmaGuy plugin)
 * uses to tell ops about updates, and replays them on demand with /updatestatus.
 */
public final class QuietUpdates extends JavaPlugin implements Listener {

    private static final List<String> TARGETS =
            List.of("FreeMinecraftModels", "BetterStructures", "ResourcePackManager");

    /** Class-name endings. MagmaCore is relocated per plugin, e.g. com.magmaguy.betterstructures.magmacore... */
    static final String VERSION_CHECKER = ".VersionChecker$VersionCheckerEvents";
    static final String CHANGELOG = ".NightbreakChangelogManager";
    private static final List<String> SUFFIXES = List.of(VERSION_CHECKER, CHANGELOG);

    /** plugin name -> (suffix -> the join registration we removed). */
    private final Map<String, Map<String, RegisteredListener>> silenced = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
    }

    /**
     * MagmaCore registers most of these listeners late, after its async web checks finish, so a sweep
     * at ServerLoadEvent alone misses them. Sweep once a second as well (a few dozen reference
     * comparisons). The startup summary waits until everything is found, or 60 seconds have passed.
     */
    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        if (event.getType() != ServerLoadEvent.LoadType.STARTUP) return;
        long[] secondsLeft = {60};
        getServer().getScheduler().runTaskTimer(this, task -> {
            sweep();
            if (secondsLeft[0] >= 0 && (allFound() || secondsLeft[0]-- == 0)) {
                getLogger().info(summary());
                secondsLeft[0] = -1;
            }
        }, 0L, 20L);
    }

    /** Also sweep right before join handlers run, for the rare join that lands between timer ticks. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        sweep();
    }

    /** A hot-swapped plugin re-registers in onEnable; sweeping here keeps even its first join quiet. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(PluginEnableEvent event) {
        if (TARGETS.contains(event.getPlugin().getName())) sweep();
    }

    /** Idempotent: once a listener is gone from the handler list there is nothing left to match. */
    private void sweep() {
        HandlerList handlers = PlayerJoinEvent.getHandlerList();
        for (String name : TARGETS) {
            Plugin plugin = getServer().getPluginManager().getPlugin(name);
            if (plugin == null) continue;
            try {
                for (RegisteredListener registration : handlers.getRegisteredListeners()) {
                    if (registration.getPlugin() != plugin) continue;
                    String className = registration.getListener().getClass().getName();
                    for (String suffix : SUFFIXES) {
                        if (!className.endsWith(suffix)) continue;
                        handlers.unregister(registration);
                        silenced.computeIfAbsent(name, k -> new ConcurrentHashMap<>()).put(suffix, registration);
                    }
                }
            } catch (Throwable t) {
                warnOnce("sweep:" + name, "Could not inspect " + name + "'s join listeners", t);
            }
        }
    }

    private boolean allFound() {
        for (String name : TARGETS) {
            if (getServer().getPluginManager().getPlugin(name) == null) continue;
            if (silenced.getOrDefault(name, Map.of()).size() < SUFFIXES.size()) return false;
        }
        return true;
    }

    private String summary() {
        List<String> parts = new ArrayList<>();
        for (String name : TARGETS) {
            if (getServer().getPluginManager().getPlugin(name) == null) {
                parts.add(name + ": not installed");
                continue;
            }
            Map<String, RegisteredListener> found = silenced.getOrDefault(name, Map.of());
            List<String> bits = new ArrayList<>();
            for (String suffix : SUFFIXES) {
                bits.add((found.containsKey(suffix) ? "silenced " : "NOT FOUND ") + label(suffix));
            }
            parts.add(name + ": " + String.join(", ", bits));
        }
        return String.join(" | ", parts);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Run this in game. It replays the join messages for the player who runs it.");
            return true;
        }
        sweep(); // pick up anything re-registered since the last join

        PlayerJoinEvent replay = new PlayerJoinEvent(player, (Component) null);
        List<String> problems = new ArrayList<>();
        int outdated = 0;

        for (String name : TARGETS) {
            Plugin plugin = getServer().getPluginManager().getPlugin(name);
            if (plugin == null || !plugin.isEnabled()) {
                problems.add(name + " is not installed or not enabled.");
                continue;
            }
            Map<String, RegisteredListener> saved = silenced.getOrDefault(name, Map.of());
            for (String suffix : SUFFIXES) {
                RegisteredListener registration = saved.get(suffix);
                if (registration == null || registration.getPlugin() != plugin) {
                    problems.add(name + ": no " + label(suffix) + " listener found. Its MagmaCore layout may have changed.");
                    continue;
                }
                try {
                    if (reportOutdated(suffix, registration.getListener())) outdated++;
                    registration.callEvent(replay); // the listener does its own op/up-to-date checks
                } catch (Throwable t) {
                    warnOnce("replay:" + name + suffix, "Could not replay " + name + "'s " + label(suffix) + " listener", t);
                    problems.add(name + ": replaying the " + label(suffix) + " listener failed. See console.");
                }
            }
        }

        if (outdated == 0) {
            player.sendMessage(Component.text("All MagmaGuy plugins up to date, or no listeners found", NamedTextColor.GREEN));
        } else {
            player.sendMessage(Component.text(outdated + " MagmaGuy plugin(s) outdated. Details arrive in about 3 seconds.", NamedTextColor.YELLOW));
        }
        problems.forEach(p -> player.sendMessage(Component.text(p, NamedTextColor.RED)));
        return true;
    }

    /**
     * Whether this saved listener is about to tell the player a plugin is outdated.
     * Only used for the summary line; the listener itself is always replayed.
     */
    private boolean reportOutdated(String suffix, Listener listener) {
        // Only the version checker knows; changelog notes aren't "outdated". An unreadable flag (null)
        // isn't counted, so the reply never promises a message MagmaCore won't send.
        return suffix.equals(VERSION_CHECKER) && Boolean.FALSE.equals(upToDateFlag(listener));
    }

    /**
     * Reads MagmaCore's private static VersionChecker.pluginIsUpToDate for this plugin's copy of
     * MagmaCore. Returns null if the field is missing or unreadable (layout changed).
     */
    private Boolean upToDateFlag(Listener versionListener) {
        try {
            Class<?> versionChecker = versionListener.getClass().getEnclosingClass();
            Field field = versionChecker.getDeclaredField("pluginIsUpToDate");
            field.setAccessible(true);
            return field.getBoolean(null);
        } catch (Throwable t) {
            warnOnce("flag:" + versionListener.getClass().getName(),
                    "Could not read pluginIsUpToDate from " + versionListener.getClass().getName(), t);
            return null;
        }
    }

    private static String label(String suffix) {
        return suffix.equals(VERSION_CHECKER) ? "update-check" : "changelog";
    }

    private void warnOnce(String key, String message, Throwable t) {
        if (warned.add(key)) getLogger().log(Level.WARNING, message + ": " + t);
    }
}
