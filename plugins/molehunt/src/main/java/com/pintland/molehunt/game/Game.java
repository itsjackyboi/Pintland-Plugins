package com.pintland.molehunt.game;

import com.pintland.molehunt.border.GameBorder;
import com.pintland.molehunt.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** One game in progress. Sets are concurrent because the chat listener reads them off the main thread. */
public final class Game {

    /** STARTING = spreading players; RUNNING = live; ENDING = winner shown, restore in a few seconds. */
    public enum State { STARTING, RUNNING, ENDING }

    final Settings settings;
    /** Forced role for a solo /mh test game; null in a normal game. */
    final Role testRole;
    final UUID worldId;
    final Location center;
    final GameBorder border;
    final Set<UUID> roster = ConcurrentHashMap.newKeySet();
    final Set<UUID> teleported = ConcurrentHashMap.newKeySet();
    final Set<UUID> moles = ConcurrentHashMap.newKeySet();
    final Set<UUID> alive = ConcurrentHashMap.newKeySet();
    final Map<UUID, String> names = new ConcurrentHashMap<>();
    final Map<UUID, Location> deathSpots = new ConcurrentHashMap<>();
    volatile State state = State.STARTING;
    BukkitTask task;
    /** Set when another plugin (the minigames hub) started this game; null for /mh start and /mh test. */
    ExternalListener external;
    /** Started far out (always, except for /mh test): there's a portal to build and everyone goes home afterwards. */
    boolean far;
    /** Where the End portal was built, or null. */
    Location portal;
    /** Hosted games: the scoreboard team each player was in before. */
    final Map<UUID, String> teams = new ConcurrentHashMap<>();
    /** The winning side, once the game has been won. */
    Role winner;

    /** @param timeScale multiplies every phase's wait and shrink time (1 = as configured) */
    Game(Settings settings, Location center, Role testRole, double timeScale) {
        this.settings = settings;
        this.testRole = testRole;
        this.worldId = center.getWorld().getUID();
        this.center = center.clone();
        this.border = new GameBorder(center, settings.borderSize(), settings.shrink().scaled(timeScale));
    }

    public State state() {
        return state;
    }

    public boolean hosted() {
        return external != null;
    }

    public boolean inRoster(UUID id) {
        return roster.contains(id);
    }

    public boolean isAlive(UUID id) {
        return alive.contains(id);
    }

    public UUID worldId() {
        return worldId;
    }

    public World world() {
        return Bukkit.getWorld(worldId);
    }

    public long aliveMoles() {
        return alive.stream().filter(moles::contains).count();
    }

    public long aliveRunners() {
        return alive.stream().filter(id -> !moles.contains(id)).count();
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
