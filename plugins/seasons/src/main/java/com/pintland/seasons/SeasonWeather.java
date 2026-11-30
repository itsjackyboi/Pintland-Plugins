package com.pintland.seasons;

import org.bukkit.configuration.ConfigurationSection;

/**
 * Weather tuning for one season. Durations are in real-world minutes.
 *
 * <p>Note that rain vs. snow is <em>not</em> configured here: Minecraft decides that per-biome
 * from temperature and altitude. Turning the storm on in a world gives rain in temperate biomes,
 * snow in cold ones, and nothing at all in deserts — which is exactly the "depending on biome"
 * behaviour we want, for free.
 */
public record SeasonWeather(
        double wetChance,
        double thunderChance,
        int wetMinMinutes,
        int wetMaxMinutes,
        int clearMinMinutes,
        int clearMaxMinutes) {

    public static SeasonWeather fromSection(ConfigurationSection section, SeasonWeather fallback) {
        if (section == null) {
            return fallback;
        }
        return new SeasonWeather(
                clamp01(section.getDouble("wet-chance", fallback.wetChance())),
                clamp01(section.getDouble("thunder-chance", fallback.thunderChance())),
                atLeast1(section.getInt("wet-duration-minutes.min", fallback.wetMinMinutes())),
                atLeast1(section.getInt("wet-duration-minutes.max", fallback.wetMaxMinutes())),
                atLeast1(section.getInt("clear-duration-minutes.min", fallback.clearMinMinutes())),
                atLeast1(section.getInt("clear-duration-minutes.max", fallback.clearMaxMinutes())));
    }

    /** Guards against a config where min > max. */
    public SeasonWeather {
        if (wetMinMinutes > wetMaxMinutes) {
            int swap = wetMinMinutes;
            wetMinMinutes = wetMaxMinutes;
            wetMaxMinutes = swap;
        }
        if (clearMinMinutes > clearMaxMinutes) {
            int swap = clearMinMinutes;
            clearMinMinutes = clearMaxMinutes;
            clearMaxMinutes = swap;
        }
    }

    private static double clamp01(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    private static int atLeast1(int value) {
        return Math.max(1, value);
    }
}
