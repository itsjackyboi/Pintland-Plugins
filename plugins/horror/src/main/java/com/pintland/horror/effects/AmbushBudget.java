package com.pintland.horror.effects;

import com.pintland.horror.session.Tier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Ambush scare rules. Rarity is what keeps them working, so: at most one per player every few
 * minutes, a small total per player, none in the first minutes after effects start, none while a
 * killer is Imminent, and never the same type twice in a row. Pure logic, unit tested.
 */
public final class AmbushBudget {

    public enum Type {
        STING, FLASH, FIGURE;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final long gapMillis;
    private final int maxPerPlayer;
    private final long graceMillis;

    public AmbushBudget(long gapMillis, int maxPerPlayer, long graceMillis) {
        this.gapMillis = gapMillis;
        this.maxPerPlayer = maxPerPlayer;
        this.graceMillis = graceMillis;
    }

    public static AmbushBudget from(ConfigurationSection c) {
        return new AmbushBudget((long) (c.getDouble("min-gap-seconds", 240) * 1000), c.getInt("max-per-player", 3),
                (long) (c.getDouble("grace-seconds", 180) * 1000));
    }

    /**
     * @param sinceStart ms since effects went on
     * @param sinceLast  ms since this player's last ambush (Long.MAX_VALUE if none)
     * @param count      ambushes this player has had so far
     */
    public boolean allowed(long sinceStart, long sinceLast, int count, Tier tier) {
        return sinceStart >= graceMillis && sinceLast >= gapMillis && count < maxPerPlayer && tier != Tier.IMMINENT;
    }

    /** A random type that differs from the last one; `roll` is uniform in [0, 1). */
    public Type pick(Type last, double roll) {
        List<Type> options = new ArrayList<>(List.of(Type.values()));
        options.remove(last);
        return options.get(Math.min(options.size() - 1, (int) (roll * options.size())));
    }
}
