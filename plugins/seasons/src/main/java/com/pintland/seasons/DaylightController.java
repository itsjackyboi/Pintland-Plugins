package com.pintland.seasons;

import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stretches and squashes the day/night cycle during Veilfrost.
 *
 * <p>A vanilla Minecraft day is 24000 game ticks in 20 real minutes: 12000 ticks of day, then
 * 12000 of night. To get a 7-minute day and a 30-minute night we switch {@code doDaylightCycle}
 * off and advance the clock ourselves at a different rate on each side of dusk:
 *
 * <pre>
 *   day rate   = 12000 game ticks / (7  min * 1200 real ticks/min) = 1.4286x
 *   night rate = 12000 game ticks / (30 min * 1200 real ticks/min) = 0.3333x
 * </pre>
 *
 * <p>Outside Veilfrost the gamerule is handed straight back to vanilla, so Stormtide and Goldsun
 * run at the normal 10/10.
 */
public final class DaylightController {

    /** Game ticks in the day half and the night half of a Minecraft day. */
    private static final double HALF_DAY_TICKS = 12000.0D;

    /** Time-of-day at which night begins. */
    private static final long NIGHT_START = 12000L;

    private static final long FULL_DAY_TICKS = 24000L;

    /** Real ticks in one real minute (20 tps * 60 s). */
    private static final double REAL_TICKS_PER_MINUTE = 1200.0D;

    /** Sleep only counts once the player is properly under the covers, as in vanilla. */
    private static final int DEEP_SLEEP_TICKS = 100;

    private final PintlandSeasonsPlugin plugin;

    /** World UUID -> leftover fractional game tick carried into the next update. */
    private final Map<UUID, Double> carry = new HashMap<>();

    /** Worlds whose doDaylightCycle we switched off, so we know what to hand back. */
    private final List<UUID> held = new ArrayList<>();

    public DaylightController(PintlandSeasonsPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param intervalTicks how many real ticks have elapsed since the previous call
     */
    public void tick(Season season, int intervalTicks) {
        boolean veilfrost = season == Season.VEILFROST && plugin.getConfig().getBoolean("daylight.enabled", true);
        for (World world : plugin.managedWorlds()) {
            if (veilfrost) {
                drive(world, intervalTicks);
            } else {
                release(world);
            }
        }
    }

    private void drive(World world, int intervalTicks) {
        if (Boolean.TRUE.equals(world.getGameRuleValue(GameRule.DO_DAYLIGHT_CYCLE))) {
            world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        }
        if (!held.contains(world.getUID())) {
            held.add(world.getUID());
        }

        if (plugin.getConfig().getBoolean("daylight.allow-sleep-skip", true) && trySleepSkip(world)) {
            return;
        }

        long fullTime = world.getFullTime();
        long timeOfDay = Math.floorMod(fullTime, FULL_DAY_TICKS);

        double minutes = timeOfDay < NIGHT_START
                ? plugin.getConfig().getDouble("daylight.veilfrost.day-minutes", 7.0D)
                : plugin.getConfig().getDouble("daylight.veilfrost.night-minutes", 30.0D);
        if (minutes <= 0.0D) {
            minutes = 0.1D;   // never divide by zero; 6 seconds is the floor
        }

        double rate = HALF_DAY_TICKS / (minutes * REAL_TICKS_PER_MINUTE);
        double accumulated = carry.merge(world.getUID(), rate * intervalTicks, Double::sum);

        long whole = (long) Math.floor(accumulated);
        if (whole > 0L) {
            carry.put(world.getUID(), accumulated - whole);
            world.setFullTime(fullTime + whole);
        }
    }

    /**
     * With doDaylightCycle off, vanilla will not advance the clock when players sleep — they would
     * be stuck in bed until the 30-minute night ran out on its own. This reimplements the skip.
     *
     * @return true if we jumped the clock this tick
     */
    private boolean trySleepSkip(World world) {
        if (Math.floorMod(world.getFullTime(), FULL_DAY_TICKS) < NIGHT_START) {
            return false;
        }

        List<Player> awakeable = new ArrayList<>();
        int sleeping = 0;
        for (Player player : world.getPlayers()) {
            if (player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            awakeable.add(player);
            if (player.isSleeping() && player.getSleepTicks() >= DEEP_SLEEP_TICKS) {
                sleeping++;
            }
        }
        if (awakeable.isEmpty() || sleeping == 0) {
            return false;
        }

        Integer percentage = world.getGameRuleValue(GameRule.PLAYERS_SLEEPING_PERCENTAGE);
        int required = percentage == null || percentage <= 0
                ? 1
                : Math.max(1, (int) Math.ceil(awakeable.size() * percentage / 100.0D));
        if (sleeping < required) {
            return false;
        }

        long nextDawn = Math.floorDiv(world.getFullTime(), FULL_DAY_TICKS) * FULL_DAY_TICKS + FULL_DAY_TICKS;
        world.setFullTime(nextDawn);
        carry.put(world.getUID(), 0.0D);

        for (Player player : awakeable) {
            if (player.isSleeping()) {
                player.wakeup(true);
            }
        }
        plugin.weather().forceClear(world);
        return true;
    }

    private void release(World world) {
        if (held.remove(world.getUID())) {
            world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, true);
            carry.remove(world.getUID());
        }
    }

    /** Hands every held world back to vanilla. */
    public void restore() {
        for (World world : plugin.managedWorlds()) {
            world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, true);
        }
        held.clear();
        carry.clear();
    }
}
