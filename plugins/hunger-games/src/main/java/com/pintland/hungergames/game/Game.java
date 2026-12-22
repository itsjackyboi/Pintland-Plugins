package com.pintland.hungergames.game;

import com.pintland.hungergames.arena.ArenaScan;
import com.pintland.hungergames.border.GameBorder;
import com.pintland.hungergames.config.Settings;
import com.pintland.hungergames.loot.LootTier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** One round. Sets are concurrent because a few events read them off the main thread. */
public final class Game {

    /**
     * PREPARING = scanning the arena (nothing changed yet); COUNTDOWN = players frozen in the ring;
     * RUNNING = live; ENDING = winner shown, restore in a few seconds.
     */
    public enum State { PREPARING, COUNTDOWN, RUNNING, ENDING }

    final Settings settings;
    final boolean test;
    final double timeScale;
    final UUID worldId;
    final Location center;
    final GameBorder border;
    final Random rnd = new Random();
    final Set<UUID> roster = ConcurrentHashMap.newKeySet();
    final Set<UUID> alive = ConcurrentHashMap.newKeySet();
    final Map<UUID, String> names = new ConcurrentHashMap<>();
    final Map<UUID, Integer> kills = new ConcurrentHashMap<>();
    final Map<UUID, Location> deathSpots = new ConcurrentHashMap<>();
    /** Spawned loot chests (packed position) and the tier they refill from. */
    final Map<Long, LootTier> chests = new ConcurrentHashMap<>();
    /** Supply drops nobody has opened yet: they get a particle beam. */
    final Set<Long> unopenedDrops = ConcurrentHashMap.newKeySet();
    /** Players who logged off mid-round: what they carried, where, and the task that eliminates them. */
    final Map<UUID, List<ItemStack>> quitItems = new ConcurrentHashMap<>();
    final Map<UUID, Location> quitSpots = new ConcurrentHashMap<>();
    final Map<UUID, BukkitTask> quitTimers = new ConcurrentHashMap<>();
    volatile State state = State.PREPARING;
    ArenaScan scan;
    ArenaScan.Result arena;
    int countdown;
    boolean refilled;
    int nextDropAt;
    BukkitTask task;
    /** Set when another plugin (the minigames hub) runs this round; null for /hg start and /hg test. */
    RoundHost host;
    /** Who won, once {@link #won} is true. Null = nobody. */
    UUID winner;
    boolean won;

    Game(Settings settings, Location center, boolean test, double timeScale) {
        this(settings, center, center.getBlockX() + 0.5, center.getBlockZ() + 0.5, test, timeScale);
    }

    Game(Settings settings, Location center, double borderX, double borderZ, boolean test, double timeScale) {
        this.settings = settings;
        this.test = test;
        this.timeScale = timeScale;
        this.worldId = center.getWorld().getUID();
        this.center = center.clone();
        this.border = new GameBorder(borderX, borderZ, settings.borderSize(), settings.shrink().scaled(timeScale));
    }

    public State state() {
        return state;
    }

    /** True if another plugin runs this round: it does the protecting, saving and cleaning up. */
    public boolean hosted() {
        return host != null;
    }

    public boolean inRoster(UUID id) {
        return roster.contains(id);
    }

    public boolean isAlive(UUID id) {
        return alive.contains(id);
    }

    /** True once players have been moved into the arena (the rules only apply from then on). */
    public boolean isActive() {
        return state != State.PREPARING;
    }

    public UUID worldId() {
        return worldId;
    }

    public World world() {
        return Bukkit.getWorld(worldId);
    }

    /** True if the block column is inside the starting border, where the round's protections apply. */
    public boolean inArena(Location l) {
        if (l.getWorld() == null || !l.getWorld().getUID().equals(worldId)) return false;
        double half = settings.borderSize() / 2 + 8;
        return Math.abs(l.getX() - border.centerX()) <= half && Math.abs(l.getZ() - border.centerZ()) <= half;
    }

    public boolean isChest(long pos) {
        return chests.containsKey(pos);
    }

    int scaled(int seconds) {
        return (int) Math.round(seconds * timeScale);
    }

    List<Player> online(Set<UUID> ids) {
        List<Player> list = new ArrayList<>();
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }
}
