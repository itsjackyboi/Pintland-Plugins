package com.pintland.seasons;

import org.bukkit.GameRule;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Replaces the vanilla weather cycle with a season-weighted one.
 *
 * <p>Vanilla's cycle is disabled ({@code doWeatherCycle = false}) so it cannot fight us, and this
 * class rolls its own dice on a schedule instead. Each roll picks "wet" or "clear" using the
 * current season's chance, then holds that state for a randomised stretch of real minutes.
 */
public final class WeatherController {

    private final PintlandSeasonsPlugin plugin;

    /** World UUID -> epoch millis at which the next weather roll is due. */
    private final Map<UUID, Long> nextRollAt = new HashMap<>();

    public WeatherController(PintlandSeasonsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Called from the plugin's main task. */
    public void tick(Season season) {
        long now = System.currentTimeMillis();
        for (World world : plugin.managedWorlds()) {
            if (Boolean.TRUE.equals(world.getGameRuleValue(GameRule.DO_WEATHER_CYCLE))) {
                world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
            }
            if (now >= nextRollAt.getOrDefault(world.getUID(), 0L)) {
                roll(world, season, now);
            }
        }
    }

    /**
     * Forces an immediate re-roll in every managed world.
     *
     * @return one human-readable line per world, e.g. {@code "world: Thunderstorm for 12m"}
     */
    public List<String> rollAll(Season season) {
        long now = System.currentTimeMillis();
        List<String> results = new ArrayList<>();
        for (World world : plugin.managedWorlds()) {
            results.add(world.getName() + ": " + roll(world, season, now));
        }
        return results;
    }

    /**
     * Clears the sky and restarts the roll timer. Vanilla clears weather when players sleep
     * through the night, so the daylight controller calls this after a sleep skip.
     */
    public void forceClear(World world) {
        SeasonWeather settings = plugin.weatherSettings(plugin.currentSeason());
        int minutes = randomBetween(settings.clearMinMinutes(), settings.clearMaxMinutes());
        apply(world, false, false, minutes, System.currentTimeMillis());
    }

    /** @return a description of what was rolled, for the admin command and logs */
    private String roll(World world, Season season, long now) {
        SeasonWeather settings = plugin.weatherSettings(season);
        ThreadLocalRandom random = ThreadLocalRandom.current();

        boolean wet = random.nextDouble() < settings.wetChance();
        boolean thunder = wet && random.nextDouble() < settings.thunderChance();
        int minutes = wet
                ? randomBetween(settings.wetMinMinutes(), settings.wetMaxMinutes())
                : randomBetween(settings.clearMinMinutes(), settings.clearMaxMinutes());

        apply(world, wet, thunder, minutes, now);
        return (thunder ? "Thunderstorm" : wet ? "Precipitation" : "Clear") + " for " + minutes + "m";
    }

    private void apply(World world, boolean wet, boolean thunder, int minutes, long now) {
        world.setStorm(wet);
        world.setThundering(thunder);

        // doWeatherCycle is off so these never tick down, but setting them keeps the world data
        // sane for anything else that reads it (and for when the plugin is removed).
        int ticks = (int) Math.min(Integer.MAX_VALUE, minutes * 1200L);
        world.setWeatherDuration(ticks);
        world.setThunderDuration(ticks);

        nextRollAt.put(world.getUID(), now + minutes * 60_000L);
    }

    /** Hands the worlds back to vanilla. */
    public void restore() {
        for (World world : plugin.managedWorlds()) {
            world.setGameRule(GameRule.DO_WEATHER_CYCLE, true);
        }
        nextRollAt.clear();
    }

    /** Drops cached timers so a reload re-rolls immediately with the new settings. */
    public void reset() {
        nextRollAt.clear();
    }

    private static int randomBetween(int min, int max) {
        return min >= max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }
}
