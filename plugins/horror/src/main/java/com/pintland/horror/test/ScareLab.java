package com.pintland.horror.test;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.Figures;
import com.pintland.horror.effects.StaticCurve;
import com.pintland.horror.effects.StaticVoice;
import com.pintland.horror.module.ProximityModule;
import com.pintland.horror.session.Tier;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntFunction;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * Plays one scare at a time on one player for /horrortest, using the same code paths and config as
 * the real thing. Works with effects on or off and without anyone being tagged. Static demos fake
 * a killer at a chosen distance; only one runs per player at a time.
 */
public final class ScareLab {

    private static final int PERIOD = 5;

    private final HorrorPlugin plugin;
    private final Map<UUID, Demo> demos = new HashMap<>();
    private final Map<UUID, Mannequin> closeUps = new HashMap<>();

    /** A running static demo: what to play at each tick, until `total` ticks have passed. */
    private record Frame(StaticCurve.Layers layers, int heartbeatInterval) {
    }

    private static final class Demo {
        final StaticVoice voice;
        BukkitTask task;
        int elapsed;

        Demo(StaticVoice voice) {
            this.voice = voice;
        }
    }

    public ScareLab(HorrorPlugin plugin) {
        this.plugin = plugin;
    }

    private StaticCurve curve() {
        return plugin.threats().curve();
    }

    // ---- static ----------------------------------------------------------------------------

    /** A distance in the middle of a tier, scaled the same way real killers are. */
    public double middleOf(Tier tier) {
        StaticCurve.Tuning t = curve().tuning();
        return switch (tier) {
            case FAR -> (t.far() + t.mid()) / 2;
            case MID -> (t.mid() + t.close()) / 2;
            case CLOSE -> (t.close() + t.imminent()) / 2;
            case IMMINENT -> t.imminent() / 2;
            case NONE -> t.far() + 10;
        };
    }

    /** Static as if a killer stood in the middle of this tier for `seconds`. */
    public void staticTier(Player p, Tier tier, double seconds, boolean walled) {
        double d = middleOf(tier);
        run(p, ticks(seconds), t -> new Frame(curve().layers(d, walled), curve().heartbeatInterval(d)));
    }

    /** A killer walking in from beyond Far to point-blank over `seconds`. */
    public void staticSweep(Player p, double seconds) {
        int total = ticks(seconds);
        double start = curve().tuning().far() + 5;
        run(p, total, t -> {
            double d = Math.max(0, start * (1 - (double) t / total));
            return new Frame(curve().layers(d, false), curve().heartbeatInterval(d));
        });
    }

    /** A false burst of static with nobody there, as at uneasy sanity. */
    public void lieBurst(Player p) {
        int burst = lies().getInt("burst-ticks", 30);
        double d = ProximityModule.burstDistance(curve());
        run(p, 20 + burst + 20, t -> t >= 20 && t < 20 + burst
                ? new Frame(curve().layers(d, true), curve().heartbeatInterval(d))
                : new Frame(StaticCurve.Layers.SILENT, Integer.MAX_VALUE));
    }

    /** Close-tier static that cuts out partway through, as at broken sanity. */
    public void lieDropout(Player p) {
        double d = middleOf(Tier.CLOSE);
        int from = 50;
        int until = from + ProximityModule.dropoutLength(lies());
        run(p, until + 60, t -> t >= from && t < until
                ? new Frame(StaticCurve.Layers.SILENT, Integer.MAX_VALUE)
                : new Frame(curve().layers(d, false), curve().heartbeatInterval(d)));
    }

    /** The erratic broken-sanity heartbeat at Close, without the static. */
    public void lieHeartbeat(Player p) {
        double d = middleOf(Tier.CLOSE);
        double jitter = lies().getDouble("erratic-heartbeat-jitter", 0.4);
        StaticCurve.Layers beatOnly = new StaticCurve.Layers(0, 0, 0, curve().layers(d, false).heartbeat());
        run(p, 160, t -> new Frame(beatOnly, ProximityModule.erratic(curve().heartbeatInterval(d), jitter)));
    }

    private ConfigurationSection lies() {
        return plugin.getConfig().getConfigurationSection("sanity.lies");
    }

    private void run(Player p, int total, IntFunction<Frame> frames) {
        stop(p);
        int clip = Math.max(1, plugin.getConfig().getInt("static.clip-ticks", 20));
        double pitch = plugin.getConfig().getDouble("heartbeat.pitch", 1.0);
        Demo demo = new Demo(new StaticVoice(plugin.sounds(), p));
        demos.put(p.getUniqueId(), demo);
        demo.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.isOnline() || demo.elapsed >= total) {
                stop(p);
                return;
            }
            Frame f = frames.apply(demo.elapsed);
            demo.voice.tick(PERIOD, f.layers(), f.heartbeatInterval(), clip, pitch);
            demo.elapsed += PERIOD;
        }, 0, PERIOD);
    }

    /** Stops this player's static demo and clears any title on their screen. */
    public void stop(Player p) {
        Mannequin figure = closeUps.remove(p.getUniqueId());
        if (figure != null) {
            plugin.figures().remove(figure);
        }
        Demo demo = demos.remove(p.getUniqueId());
        if (demo != null) {
            demo.task.cancel();
            demo.voice.silence();
        }
    }

    public void stopAll() {
        for (UUID id : Map.copyOf(demos).keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                stop(p);
            }
        }
    }

    // ---- figure ----------------------------------------------------------------------------

    /**
     * The illusion figure about 4 blocks in front, standing still for `seconds` so its skin can be looked
     * at. Same spawn code as the real scares, but it never vanishes when stared at. False if there
     * is no floor there.
     */
    public boolean figureCloseUp(Player p, int seconds) {
        Location spot = Figures.spotClose(p, 4, 45);
        if (spot == null) {
            return false;
        }
        Mannequin old = closeUps.remove(p.getUniqueId());
        if (old != null) {
            plugin.figures().remove(old);
        }
        Mannequin figure = plugin.figures().spawn(p, spot);
        closeUps.put(p.getUniqueId(), figure);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (closeUps.remove(p.getUniqueId(), figure)) {
                plugin.figures().remove(figure);
            }
        }, seconds * 20L);
        return true;
    }

    // ---- sounds placed around the player ---------------------------------------------------

    /** Six killer footsteps walking in from 30 blocks ahead. */
    public void footsteps(Player p) {
        Vector ahead = flatLook(p);
        for (int i = 0; i < 6; i++) {
            double distance = 30 - i * 5;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    plugin.signatureModule().emitTo(p, p.getEyeLocation().add(ahead.clone().multiply(distance)));
                }
            }, (long) i * 20 + 1);
        }
    }

    /** The muffled catch scream from a random direction, 15 blocks away. */
    public void scream(Player p) {
        double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        plugin.lossModule().screamFor(p, p.getEyeLocation().add(Math.cos(angle) * 15, 0, Math.sin(angle) * 15));
    }

    /** The ghost knock from 4 blocks behind. */
    public void knock(Player p) {
        plugin.lossModule().knockFor(p, p.getEyeLocation().add(flatLook(p).multiply(-4)));
    }

    /** The feel of a killer hit (no damage), as if struck from just in front. */
    public void hit(Player p) {
        Location from = p.getLocation().add(flatLook(p));
        plugin.catchModule().hitFeel(p, from);
    }

    private static Vector flatLook(Player p) {
        Vector v = p.getLocation().getDirection().setY(0);
        return v.lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : v.normalize();
    }

    private static int ticks(double seconds) {
        return (int) Math.max(PERIOD, Math.round(seconds * 20));
    }
}
