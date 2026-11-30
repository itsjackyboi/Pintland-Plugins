package com.pintland.horror.roster;

import com.destroystokyo.paper.profile.PlayerProfile;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Turns a username into a UUID without the player being online. Checks online players and the
 * server's user cache first, then falls back to Paper's profile lookup off the main thread.
 */
public final class ProfileResolver {

    private final Plugin plugin;

    public ProfileResolver(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Calls back on the main thread with (uuid, exact name), or (null, null) if nobody has that name. */
    public void resolve(String name, BiConsumer<UUID, String> callback) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            callback.accept(online.getUniqueId(), online.getName());
            return;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        if (cached != null && cached.getName() != null) {
            callback.accept(cached.getUniqueId(), cached.getName());
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            UUID uuid = null;
            String exact = null;
            try {
                PlayerProfile profile = Bukkit.createProfile(name);
                if (profile.complete(false) && profile.getId() != null) {
                    uuid = profile.getId();
                    exact = profile.getName();
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Profile lookup for " + name + " failed: " + e.getMessage());
            }
            UUID foundId = uuid;
            String foundName = exact;
            Bukkit.getScheduler().runTask(plugin, () -> callback.accept(foundId, foundName));
        });
    }
}
