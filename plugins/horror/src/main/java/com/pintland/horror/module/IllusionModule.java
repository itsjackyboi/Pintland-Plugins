package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.Figures;
import com.pintland.horror.effects.IllusionPicker;
import com.pintland.horror.effects.IllusionPicker.Kind;
import com.pintland.horror.effects.SanityRules;
import com.pintland.horror.session.HorrorSession;
import com.pintland.horror.session.PlayerState;
import com.pintland.horror.util.Sounds;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * Things only one survivor sees or hears, picked by their sanity band and kept rare with a
 * per-player gap. Needs the sanity module: at full sanity nothing happens.
 */
public final class IllusionModule extends ListenerModule {

    private final Sounds sounds;
    private final Figures figures;
    private final Map<UUID, Long> lastIllusion = new HashMap<>();
    private final Map<UUID, Shown> shown = new HashMap<>();
    private IllusionPicker picker;
    private BukkitTask watcher;

    /** A figure currently standing in front of one survivor. */
    private static final class Shown {
        final Mannequin figure;
        int lookTicks;
        int age;

        Shown(Mannequin figure) {
            this.figure = figure;
        }
    }

    public IllusionModule(HorrorPlugin plugin, Sounds sounds, Figures figures) {
        super(plugin);
        this.sounds = sounds;
        this.figures = figures;
    }

    @Override
    public String key() {
        return "illusions";
    }

    @Override
    protected void onStart() {
        picker = IllusionPicker.from(plugin.getConfig().getConfigurationSection("illusions"));
        every(20, this::roll);
    }

    @Override
    protected void onStop() {
        shown.values().forEach(s -> figures.remove(s.figure));
        shown.clear();
        lastIllusion.clear();
        if (watcher != null) {
            watcher.cancel();
            watcher = null;
        }
    }

    /** Starts the figure watcher if it is not already going; it stops itself when no figure is out. */
    private void ensureWatcher() {
        if (watcher == null) {
            watcher = Bukkit.getScheduler().runTaskTimer(plugin, this::watchFigures, 2, 2);
        }
    }

    private void roll() {
        if (!plugin.modules().isRunning("sanity")) {
            return;
        }
        HorrorSession session = plugin.session();
        long now = System.currentTimeMillis();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (Player p : session.livingSurvivors()) {
            PlayerState st = session.state(p.getUniqueId());
            SanityRules.Band band = plugin.sanityRules().band(st.sanity());
            long last = lastIllusion.getOrDefault(p.getUniqueId(), session.startedAtMillis());
            if (!picker.eligible(band, st.threat().tier(), now, last) || rnd.nextDouble() >= picker.chancePerSecond(band)) {
                continue;
            }
            Kind kind = picker.pick(band, rnd.nextDouble());
            if (kind != null && play(p, kind)) {
                lastIllusion.put(p.getUniqueId(), now);
            }
        }
    }

    /** Plays one illusion. Returns false if it could not happen here (no room for a figure). */
    public boolean play(Player p, Kind kind) {
        return switch (kind) {
            case FIGURE -> figure(p);
            case BEHIND -> behind(p);
            case WHISPER -> whisper(p);
            case SCREAM -> scream(p);
        };
    }

    // ---- figure down a hallway -------------------------------------------------------------

    private boolean figure(Player p) {
        if (shown.containsKey(p.getUniqueId())) {
            return false;
        }
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("illusions.figure");
        Location spot = Figures.spotAhead(p, c.getDouble("min-distance", 6), c.getDouble("max-distance", 30),
                c.getDouble("view-angle-degrees", 40));
        if (spot == null) {
            return false;
        }
        shown.put(p.getUniqueId(), new Shown(figures.spawn(p, spot)));
        ensureWatcher();
        return true;
    }

    /** Vanishes a figure once the player stares at it for look-ticks, walks within vanish-distance, or it times out. */
    private void watchFigures() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("illusions.figure");
        double vanish = c.getDouble("vanish-distance", 4);
        double cosLook = Math.cos(Math.toRadians(c.getDouble("look-angle-degrees", 8)));
        int lookTicks = c.getInt("look-ticks", 20);
        int lifetime = c.getInt("max-lifetime-ticks", 600);
        for (Iterator<Map.Entry<UUID, Shown>> it = shown.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Shown> e = it.next();
            Shown s = e.getValue();
            Player p = Bukkit.getPlayer(e.getKey());
            s.age += 2;
            boolean gone = p == null || !s.figure.isValid() || !p.getWorld().equals(s.figure.getWorld())
                    || plugin.session().isCaught(p.getUniqueId()) || s.age >= lifetime;
            if (!gone) {
                Location eye = p.getEyeLocation();
                Vector to = s.figure.getLocation().add(0, 1.5, 0).toVector().subtract(eye.toVector());
                gone = to.length() < vanish;
                if (!gone && eye.getDirection().dot(to.normalize()) >= cosLook) {
                    s.lookTicks += 2;
                    gone = s.lookTicks >= lookTicks;
                } else {
                    s.lookTicks = 0;
                }
            }
            if (gone) {
                figures.remove(s.figure);
                it.remove();
            }
        }
        if (shown.isEmpty() && watcher != null) {
            watcher.cancel();
            watcher = null;
        }
    }

    // ---- sounds ----------------------------------------------------------------------------

    private boolean behind(Player p) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("illusions.behind");
        Vector back = p.getLocation().getDirection().setY(0);
        if (back.lengthSquared() < 1e-6) {
            back = new Vector(1, 0, 0);
        }
        back.normalize().multiply(-1);
        int steps = c.getInt("steps", 4);
        int interval = c.getInt("step-interval-ticks", 6);
        double distance = c.getDouble("distance", 4);
        UUID id = p.getUniqueId();
        Vector backDir = back.clone();
        for (int i = 0; i < steps; i++) {
            later((long) i * interval + 1, () -> {
                Player now = Bukkit.getPlayer(id);
                if (now != null) {
                    sounds.playAt(now, now.getLocation().add(backDir.clone().multiply(distance)), "illusion-footstep",
                            c.getDouble("step-volume", 0.5), 1.0);
                }
            });
        }
        later((long) steps * interval + c.getInt("thud-delay-ticks", 10), () -> {
            Player now = Bukkit.getPlayer(id);
            if (now != null) {
                sounds.playAt(now, now.getLocation().add(backDir.clone().multiply(c.getDouble("thud-distance", 18))),
                        "illusion-thud", c.getDouble("thud-volume", 1.5), 0.8);
            }
        });
        return true;
    }

    private boolean whisper(Player p) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("illusions.whisper");
        Location at = around(p, c.getDouble("distance-min", 3), c.getDouble("distance-max", 6));
        sounds.playAt(p, at, "illusion-whisper", c.getDouble("volume", 0.6), 1.0);
        return true;
    }

    private boolean scream(Player p) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("illusions.scream");
        Location at = around(p, c.getDouble("distance", 35), c.getDouble("distance", 35));
        sounds.playAt(p, at, "illusion-scream", c.getDouble("volume", 3.0), c.getDouble("pitch", 0.8));
        return true;
    }

    /** A random point on a horizontal ring around the player. */
    private static Location around(Player p, double min, double max) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double angle = rnd.nextDouble(Math.PI * 2);
        double r = max > min ? rnd.nextDouble(min, max) : min;
        return p.getEyeLocation().add(Math.cos(angle) * r, 0, Math.sin(angle) * r);
    }
}
