package com.pintland.horror.killer;

import com.pintland.horror.HorrorPlugin;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * The killer's walk speed, set the same way Essentials' /speed walk does (it calls the same
 * Player#setWalkSpeed), so no Essentials dependency or console commands are needed.
 *
 * <p>Walk speed is saved in the player's data file, so it would outlive the run if a killer logged
 * out mid-run or the server crashed. The original speed is therefore stored on the player too, and
 * put back on their next join unless they are still an active killer. Always registered.
 */
public final class KillerSpeed implements Listener {

    /** Vanilla's default walk speed in Bukkit units. */
    public static final float DEFAULT = 0.2f;

    private final HorrorPlugin plugin;
    private final NamespacedKey savedKey;

    public KillerSpeed(HorrorPlugin plugin) {
        this.plugin = plugin;
        this.savedKey = new NamespacedKey(plugin, "saved_walk_speed");
    }

    /**
     * Essentials' /speed scale (1 = normal walking, 0.7 = 70%, up to 10) as a Bukkit walk speed,
     * using Essentials' own formula: below 1 it scales the default, above 1 it climbs toward 1.0.
     */
    public static float fromEssentialsScale(double value) {
        double v = Math.max(0, Math.min(10, value));
        double speed = v <= 1 ? DEFAULT * v : DEFAULT + (v - 1) / 9.0 * (1.0 - DEFAULT);
        return (float) speed;
    }

    /** Sets the walk speed, remembering the player's own speed the first time. */
    public void apply(Player p, float speed) {
        PersistentDataContainer pdc = p.getPersistentDataContainer();
        if (!pdc.has(savedKey, PersistentDataType.FLOAT)) {
            pdc.set(savedKey, PersistentDataType.FLOAT, p.getWalkSpeed());
        }
        if (p.getWalkSpeed() != speed) {
            p.setWalkSpeed(speed);
        }
    }

    /** Puts back the speed the player had before, if we changed it. */
    public void release(Player p) {
        PersistentDataContainer pdc = p.getPersistentDataContainer();
        Float saved = pdc.get(savedKey, PersistentDataType.FLOAT);
        if (saved != null) {
            p.setWalkSpeed(Math.max(-1f, Math.min(1f, saved)));
            pdc.remove(savedKey);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        boolean activeKiller = plugin.modules().isRunning("killer-rules") && plugin.roster().isKiller(p.getUniqueId());
        if (!activeKiller) {
            release(p);
        }
    }
}
