package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.util.Sounds;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * The killer's audio signature: every step is a deep thud heard far away, so survivors know a
 * killer is moving, never which player it is.
 *
 * <p>Thuds are played at the killer's position to each living survivor in range, with volume set to
 * range / 16 so Minecraft's falloff fades them out right at the configured range.
 */
public final class SignatureModule implements Module {

    private static final int PERIOD = 2;

    private final HorrorPlugin plugin;
    private final Sounds sounds;
    private final Map<UUID, Location> lastPositions = new HashMap<>();
    private final Map<UUID, Double> walked = new HashMap<>();
    private BukkitTask task;

    public SignatureModule(HorrorPlugin plugin, Sounds sounds) {
        this.plugin = plugin;
        this.sounds = sounds;
    }

    @Override
    public String key() {
        return "killer-signatures";
    }

    @Override
    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, PERIOD, PERIOD);
    }

    @Override
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        lastPositions.clear();
        walked.clear();
    }

    private void tick() {
        List<Player> survivors = plugin.session().livingSurvivors();
        for (Player killer : plugin.session().activeKillers()) {
            step(killer, survivors);
        }
    }

    private void step(Player killer, List<Player> survivors) {
        Location now = killer.getLocation();
        Location before = lastPositions.put(killer.getUniqueId(), now);
        if (before == null || !before.getWorld().equals(now.getWorld()) || !killer.isOnGround()) {
            return;
        }
        double dx = now.getX() - before.getX();
        double dz = now.getZ() - before.getZ();
        double total = walked.merge(killer.getUniqueId(), Math.sqrt(dx * dx + dz * dz), Double::sum);
        if (total >= plugin.getConfig().getDouble("signatures.footsteps.step-distance", 1.8)) {
            walked.put(killer.getUniqueId(), 0.0);
            emit(now, "killer-step",
                    plugin.getConfig().getDouble("signatures.footsteps.range", 35),
                    plugin.getConfig().getDouble("signatures.footsteps.pitch", 1.0), survivors);
        }
    }

    /** One killer footstep from `at`, as one listener hears it (for /horrortest). */
    public void emitTo(Player listener, Location at) {
        double range = plugin.getConfig().getDouble("signatures.footsteps.range", 35);
        sounds.playAt(listener, at, "killer-step", range / 16.0, plugin.getConfig().getDouble("signatures.footsteps.pitch", 1.0));
    }

    private void emit(Location at, String sound, double range, double pitch, List<Player> survivors) {
        double volume = range / 16.0;
        for (Player s : survivors) {
            if (s.getWorld().equals(at.getWorld()) && s.getLocation().distanceSquared(at) <= range * range) {
                sounds.playAt(s, at, sound, volume, pitch);
            }
        }
    }
}
