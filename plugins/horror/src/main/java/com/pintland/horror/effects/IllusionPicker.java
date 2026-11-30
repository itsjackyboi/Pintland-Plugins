package com.pintland.horror.effects;

import com.pintland.horror.effects.SanityRules.Band;
import com.pintland.horror.session.Tier;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;

/** Decides when an illusion may happen and which one. Pure logic, unit tested. */
public final class IllusionPicker {

    public enum Kind {
        FIGURE, BEHIND, WHISPER, SCREAM;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final long minGapMillis;
    private final double uneasyChance;
    private final double brokenChance;
    private final Map<Kind, Double> uneasyWeights;
    private final Map<Kind, Double> brokenWeights;

    public IllusionPicker(long minGapMillis, double uneasyChance, double brokenChance,
                          Map<Kind, Double> uneasyWeights, Map<Kind, Double> brokenWeights) {
        this.minGapMillis = minGapMillis;
        this.uneasyChance = uneasyChance;
        this.brokenChance = brokenChance;
        this.uneasyWeights = uneasyWeights;
        this.brokenWeights = brokenWeights;
    }

    public static IllusionPicker from(ConfigurationSection c) {
        return new IllusionPicker((long) (c.getDouble("min-gap-seconds", 45) * 1000),
                c.getDouble("chance-per-second-uneasy", 0.02), c.getDouble("chance-per-second-broken", 0.05),
                weights(c.getConfigurationSection("weights.uneasy")), weights(c.getConfigurationSection("weights.broken")));
    }

    private static Map<Kind, Double> weights(ConfigurationSection s) {
        Map<Kind, Double> w = new EnumMap<>(Kind.class);
        for (Kind k : Kind.values()) {
            w.put(k, s == null ? 0 : Math.max(0, s.getDouble(k.key(), 0)));
        }
        return w;
    }

    /**
     * Whether an illusion may fire now: the survivor is uneasy or broken, the per-player gap has
     * passed, and no killer is Imminent (real danger always comes first).
     */
    public boolean eligible(Band band, Tier tier, long nowMillis, long lastMillis) {
        return band != Band.NORMAL && tier != Tier.IMMINENT && nowMillis - lastMillis >= minGapMillis;
    }

    /** Chance per second of an illusion for an eligible survivor in this band. */
    public double chancePerSecond(Band band) {
        return switch (band) {
            case NORMAL -> 0;
            case UNEASY -> uneasyChance;
            case BROKEN -> brokenChance;
        };
    }

    /** A weighted pick for this band; `roll` is uniform in [0, 1). Null when every weight is 0. */
    public Kind pick(Band band, double roll) {
        Map<Kind, Double> w = band == Band.BROKEN ? brokenWeights : uneasyWeights;
        double total = w.values().stream().mapToDouble(Double::doubleValue).sum();
        if (band == Band.NORMAL || total <= 0) {
            return null;
        }
        double target = roll * total;
        for (Kind k : Kind.values()) {
            target -= w.get(k);
            if (target < 0) {
                return k;
            }
        }
        return null;
    }
}
