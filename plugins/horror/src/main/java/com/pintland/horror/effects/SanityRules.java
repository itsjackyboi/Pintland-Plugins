package com.pintland.horror.effects;

import com.pintland.horror.session.Tier;
import java.util.List;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Hidden sanity, 0 to 100. Pure logic so it can be unit tested; SanityModule feeds it the world.
 *
 * <p>Sanity is what stops experienced players trusting their ears: below the uneasy threshold the
 * static starts producing false bursts, and below the broken threshold it can cut out while a
 * killer is near. Fairness rules live here too: nothing lies while a killer is Imminent.
 *
 * <p>Sanity only ever goes down, so a run gets steadily scarier. It drains all the time, slowest
 * for a survivor in a big group and fastest for one who is alone, faster still with a killer close,
 * and in a lump when a teammate is caught nearby.
 */
public final class SanityRules {

    public enum Band {
        /** 100 to 60: static is accurate. */
        NORMAL,
        /** 60 to 30: false static bursts, footsteps behind, occasional false sightings. */
        UNEASY,
        /** Below 30: static dropouts, whispers, erratic heartbeat, frequent false sightings. */
        BROKEN
    }

    /** Drain per second by group size: groupDrain[0] for a survivor alone, [1] for a pair, and so on. */
    public static final double[] DEFAULT_GROUP_DRAIN = {0.30, 0.22, 0.16, 0.12, 0.09};

    public record Tuning(double start, double uneasyBelow, double brokenBelow,
                         double groupRadius, double[] groupDrain, double killerDrain,
                         double catchRadius, double catchCost) {

        public static Tuning from(ConfigurationSection c) {
            List<Double> list = c.getDoubleList("group-drain-per-second");
            double[] drain = list.isEmpty() ? DEFAULT_GROUP_DRAIN
                    : list.stream().mapToDouble(d -> Math.max(0, d)).toArray();
            return new Tuning(
                    c.getDouble("start", 100), c.getDouble("uneasy-below", 60), c.getDouble("broken-below", 30),
                    c.getDouble("group-radius", 15), drain,
                    Math.max(0, c.getDouble("killer-drain-per-second", 1.5)),
                    c.getDouble("catch-radius", 30), Math.max(0, c.getDouble("catch-cost", 15)));
        }
    }

    private final Tuning t;

    public SanityRules(Tuning tuning) {
        this.t = tuning;
    }

    public Tuning tuning() {
        return t;
    }

    public Band band(double sanity) {
        if (sanity < t.brokenBelow()) return Band.BROKEN;
        if (sanity < t.uneasyBelow()) return Band.UNEASY;
        return Band.NORMAL;
    }

    /** Drain per second for a group of this size (counting the survivor). Bigger groups than listed use the last entry. */
    public double groupDrain(int groupSize) {
        double[] d = t.groupDrain();
        if (d.length == 0) {
            return 0;
        }
        return d[Math.max(0, Math.min(d.length - 1, groupSize - 1))];
    }

    /**
     * Sanity after `seconds` of this situation. Never higher than before.
     *
     * @param groupSize survivors within group-radius of this one, counting themselves (1 = alone)
     * @param tier      nearest killer's tier; Close and Imminent drain extra
     */
    public double step(double sanity, int groupSize, Tier tier, double seconds) {
        double drain = groupDrain(groupSize);
        if (tier.atLeast(Tier.CLOSE)) {
            drain += t.killerDrain();
        }
        return clamp(sanity - Math.max(0, drain) * seconds);
    }

    /** Sanity after watching a teammate get caught `distance` blocks away. */
    public double afterCatch(double sanity, double distance) {
        return distance <= t.catchRadius() ? clamp(sanity - t.catchCost()) : sanity;
    }

    /** False static bursts: uneasy or broken, and only when no killer is in range at all. */
    public boolean mayBurst(Band band, Tier tier) {
        return band != Band.NORMAL && tier == Tier.NONE;
    }

    /** Static dropouts: broken only, with a killer in range but never inside Imminent. */
    public boolean mayDropOut(Band band, Tier tier) {
        return band == Band.BROKEN && tier != Tier.NONE && tier != Tier.IMMINENT;
    }

    private static double clamp(double s) {
        return Math.max(0, Math.min(100, s));
    }
}
