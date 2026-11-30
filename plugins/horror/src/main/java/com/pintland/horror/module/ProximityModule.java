package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.SanityRules;
import com.pintland.horror.effects.StaticCurve;
import com.pintland.horror.effects.StaticVoice;
import com.pintland.horror.session.HorrorSession;
import com.pintland.horror.session.PlayerState;
import com.pintland.horror.session.Threat;
import com.pintland.horror.session.Tier;
import com.pintland.horror.util.Sounds;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * Proximity static and heartbeat, played to each living survivor only (see StaticVoice for how the
 * layers are played).
 *
 * <p>When the sanity module is on, low sanity makes the static lie (see SanityRules): false bursts
 * with no killer near, dropouts with one near, and an erratic heartbeat. None of it happens while
 * a killer is Imminent.
 */
public final class ProximityModule implements Module {

    private final HorrorPlugin plugin;
    private final Sounds sounds;
    private final Map<UUID, Voice> voices = new HashMap<>();
    private BukkitTask task;

    /** Playback and active lies for one survivor. */
    private static final class Voice {
        final StaticVoice out;
        int dropoutTicks;
        int burstTicks;
        double burstDistance;

        Voice(StaticVoice out) {
            this.out = out;
        }
    }

    public ProximityModule(HorrorPlugin plugin, Sounds sounds) {
        this.plugin = plugin;
        this.sounds = sounds;
    }

    @Override
    public String key() {
        return "proximity-static";
    }

    @Override
    public void start() {
        int period = Math.max(1, plugin.getConfig().getInt("static.update-ticks", 5));
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(period), period, period);
    }

    @Override
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        voices.values().forEach(v -> v.out.silence());
        voices.clear();
    }

    private void tick(int period) {
        HorrorSession session = plugin.session();
        StaticCurve curve = plugin.threats().curve();
        int clip = Math.max(1, plugin.getConfig().getInt("static.clip-ticks", 20));
        double heartPitch = plugin.getConfig().getDouble("heartbeat.pitch", 1.0);
        boolean sanityOn = plugin.modules().isRunning("sanity");
        ConfigurationSection lies = plugin.getConfig().getConfigurationSection("sanity.lies");

        Set<UUID> living = new HashSet<>();
        for (Player p : session.livingSurvivors()) {
            living.add(p.getUniqueId());
            Voice voice = voices.computeIfAbsent(p.getUniqueId(), id -> new Voice(new StaticVoice(sounds, p)));
            PlayerState st = session.state(p.getUniqueId());
            Threat threat = st.threat();
            SanityRules.Band band = sanityOn ? plugin.sanityRules().band(st.sanity()) : SanityRules.Band.NORMAL;

            StaticCurve.Layers layers = sanityOn
                    ? lie(voice, band, threat, curve, lies, period)
                    : curve.layers(threat.scaledDistance(), threat.blocked());
            double beatDistance = voice.burstTicks > 0 ? voice.burstDistance : threat.scaledDistance();
            int interval = curve.heartbeatInterval(beatDistance);
            if (band == SanityRules.Band.BROKEN) {
                interval = erratic(interval, lies.getDouble("erratic-heartbeat-jitter", 0.4));
            }
            voice.out.tick(period, layers, interval, clip, heartPitch);

            if (band == SanityRules.Band.BROKEN && threat.tier() == Tier.NONE && voice.burstTicks <= 0
                    && roll(lies.getDouble("stray-heartbeat-chance-per-second", 0.05), period)) {
                // A lone heartbeat with nothing there.
                voice.out.beat(curve.tuning().heartbeatMinVolume() * 2, heartPitch);
            }
        }

        // Caught, dead or offline survivors stop hearing anything.
        for (Iterator<Map.Entry<UUID, Voice>> it = voices.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Voice> e = it.next();
            if (!living.contains(e.getKey())) {
                if (Bukkit.getPlayer(e.getKey()) != null) {
                    e.getValue().out.silence();
                }
                it.remove();
            }
        }
    }

    /** The layers this survivor hears once sanity has had its say. */
    private StaticCurve.Layers lie(Voice v, SanityRules.Band band, Threat threat, StaticCurve curve,
                                   ConfigurationSection lies, int period) {
        SanityRules rules = plugin.sanityRules();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        // Dropouts: the static cuts out while a killer is near. Never inside Imminent, never longer
        // than dropout-max-ticks (3 seconds by default).
        if (v.dropoutTicks > 0) {
            v.dropoutTicks = rules.mayDropOut(band, threat.tier()) ? v.dropoutTicks - period : 0;
        } else if (rules.mayDropOut(band, threat.tier()) && roll(lies.getDouble("dropout-chance-per-second", 0.08), period)) {
            v.dropoutTicks = dropoutLength(lies);
        }
        if (v.dropoutTicks > 0) {
            return StaticCurve.Layers.SILENT;
        }

        // False bursts: static as if a killer were nearby, with nobody there.
        if (v.burstTicks > 0) {
            v.burstTicks = rules.mayBurst(band, threat.tier()) ? v.burstTicks - period : 0;
        } else if (rules.mayBurst(band, threat.tier())) {
            String key = band == SanityRules.Band.BROKEN ? "burst-chance-per-second-broken" : "burst-chance-per-second-uneasy";
            if (roll(lies.getDouble(key, 0.03), period)) {
                v.burstTicks = lies.getInt("burst-ticks", 30);
                v.burstDistance = burstDistance(curve);
            }
        }
        if (v.burstTicks > 0) {
            return curve.layers(v.burstDistance, true);
        }
        return curve.layers(threat.scaledDistance(), threat.blocked());
    }

    /** A random dropout length within the configured (fairness-capped) range. */
    public static int dropoutLength(ConfigurationSection lies) {
        int min = lies.getInt("dropout-min-ticks", 20);
        int max = Math.max(min, lies.getInt("dropout-max-ticks", 60));
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    /** Where a false burst pretends the killer is: somewhere between Close and the middle of Far. */
    public static double burstDistance(StaticCurve curve) {
        StaticCurve.Tuning t = curve.tuning();
        return ThreadLocalRandom.current().nextDouble(t.close(), (t.far() + t.mid()) / 2);
    }

    /** A heartbeat interval varied by up to +/- jitter, as at broken sanity. */
    public static int erratic(int interval, double jitter) {
        return (int) Math.max(2, interval * (1 + jitter * (ThreadLocalRandom.current().nextDouble() * 2 - 1)));
    }

    /** True with the given per-second probability, scaled to one update of `period` ticks. */
    private static boolean roll(double perSecond, int period) {
        return ThreadLocalRandom.current().nextDouble() < perSecond * period / 20.0;
    }
}
