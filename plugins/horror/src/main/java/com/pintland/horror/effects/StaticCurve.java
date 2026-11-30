package com.pintland.horror.effects;

import com.pintland.horror.session.Tier;
import org.bukkit.configuration.ConfigurationSection;

/**
 * The proximity static math, kept free of Bukkit calls so it can be unit tested.
 *
 * <p>Each static layer has a span of tiers it plays in: hiss in Far and Mid, crackle in Mid and
 * Close, harsh in Close and Imminent. Across its span a layer's volume rises linearly from
 * min-volume to max-volume along a curve (faint for most of the span, swelling near the end), so it
 * never dips as the killer approaches. A new layer joins quietly at the edge where the next tier starts.
 *
 * <p>The heartbeat plays from heartbeat.max-distance inward. Its volume and tempo both change
 * continuously with distance, from slow and faint to fast and loud at point-blank.
 */
public final class StaticCurve {

    /** Volumes for one update; 0 means the layer is silent. */
    public record Layers(double hiss, double crackle, double harsh, double heartbeat) {
        public static final Layers SILENT = new Layers(0, 0, 0, 0);
    }

    public record Tuning(double far, double mid, double close, double imminent,
                         double minVolume, double maxVolume, double volumeCurve, double losReduction,
                         double heartbeatMaxDistance, double heartbeatMinVolume, double heartbeatMaxVolume,
                         int heartbeatSlowTicks, int heartbeatFastTicks) {

        public static Tuning from(ConfigurationSection staticSec, ConfigurationSection heart) {
            return new Tuning(
                    staticSec.getDouble("far", 40), staticSec.getDouble("mid", 25),
                    staticSec.getDouble("close", 12), staticSec.getDouble("imminent", 5),
                    staticSec.getDouble("min-volume", 0.03), staticSec.getDouble("max-volume", 0.7),
                    staticSec.getDouble("volume-curve", 2.0),
                    staticSec.getDouble("line-of-sight-reduction", 0.15),
                    heart.getDouble("max-distance", 40), heart.getDouble("min-volume", 0.1),
                    heart.getDouble("max-volume", 1.0),
                    heart.getInt("slow-interval-ticks", 30), heart.getInt("fast-interval-ticks", 7));
        }
    }

    private final Tuning t;

    public StaticCurve(Tuning tuning) {
        this.t = tuning;
    }

    public Tuning tuning() {
        return t;
    }

    /** The tier for a scaled distance (real distance divided by the killer's range multiplier). */
    public Tier tierFor(double d) {
        if (d < t.imminent()) return Tier.IMMINENT;
        if (d < t.close()) return Tier.CLOSE;
        if (d < t.mid()) return Tier.MID;
        if (d <= t.far()) return Tier.FAR;
        return Tier.NONE;
    }

    /** Layer volumes for a scaled distance. A wall between killer and survivor softens everything. */
    public Layers layers(double d, boolean blocked) {
        Tier tier = tierFor(d);
        if (tier == Tier.NONE) {
            return Layers.SILENT;
        }
        double scale = blocked ? 1.0 - t.losReduction() : 1.0;
        double hiss = tier == Tier.FAR || tier == Tier.MID ? ramp(d, t.far(), t.close()) : 0;
        double crackle = tier == Tier.MID || tier == Tier.CLOSE ? ramp(d, t.mid(), t.imminent()) : 0;
        double harsh = tier == Tier.CLOSE || tier == Tier.IMMINENT ? ramp(d, t.close(), 0) : 0;
        double heart = d <= t.heartbeatMaxDistance()
                ? lerp(t.heartbeatMinVolume(), t.heartbeatMaxVolume(), progress(d, t.heartbeatMaxDistance(), 0))
                : 0;
        return new Layers(hiss * scale, crackle * scale, harsh * scale, heart * scale);
    }

    /** Ticks between heartbeats: slow at the edge of hearing, fast at point-blank, continuous between. */
    public int heartbeatInterval(double d) {
        double p = progress(d, t.heartbeatMaxDistance(), 0);
        return (int) Math.round(lerp(t.heartbeatSlowTicks(), t.heartbeatFastTicks(), p));
    }

    /**
     * A layer's volume across its span: min-volume at the outer edge, max-volume at the inner edge.
     * Progress is raised to volume-curve, so with a curve above 1 the layer stays faint for most of
     * its span and swells near the end (1 is a straight line).
     */
    private double ramp(double d, double outer, double inner) {
        double p = Math.pow(progress(d, outer, inner), Math.max(0.1, t.volumeCurve()));
        return lerp(t.minVolume(), t.maxVolume(), p);
    }

    /** 0 at outer, 1 at inner, clamped. */
    private static double progress(double d, double outer, double inner) {
        if (outer <= inner) return 1;
        return Math.max(0, Math.min(1, (outer - d) / (outer - inner)));
    }

    private static double lerp(double a, double b, double p) {
        return a + (b - a) * p;
    }
}
