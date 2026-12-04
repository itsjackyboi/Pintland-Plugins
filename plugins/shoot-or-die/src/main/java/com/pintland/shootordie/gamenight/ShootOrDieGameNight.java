package com.pintland.shootordie.gamenight;

import com.pintland.gamenight.api.GameNightGame;
import com.pintland.gamenight.api.GameNightMatch;
import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.arena.Arena;
import com.pintland.shootordie.arena.Pos;
import com.pintland.shootordie.game.GameState;
import com.pintland.shootordie.game.Match;
import com.pintland.shootordie.game.MatchListener;
import com.pintland.shootordie.game.Spots;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;

import java.util.List;
import java.util.UUID;

/**
 * Lets Game Night put Shoot or Die to a vote. Each match gets a temporary arena on the random spot Game Night
 * picked: the trident spawns there, players stand on a ring around it, and the border is
 * game-night.border-size. The arena is never saved and is removed when the match ends.
 * Only loaded when Game Night is installed (see {@link #register}).
 */
public final class ShootOrDieGameNight implements GameNightGame {

    /** Shown in the win broadcast ("won Shoot or Die in Game Night!"). */
    private static final String ARENA = "Game Night";

    private final ShootOrDiePlugin plugin;

    private ShootOrDieGameNight(ShootOrDiePlugin plugin) {
        this.plugin = plugin;
    }

    /** Call only when PintlandGameNight is enabled: this is the first place its classes are touched. */
    public static void register(ShootOrDiePlugin plugin) {
        plugin.getServer().getServicesManager().register(GameNightGame.class, new ShootOrDieGameNight(plugin), plugin,
                ServicePriority.Normal);
        plugin.getLogger().info("Registered with Game Night.");
    }

    @Override
    public String id() {
        return "shootordie";
    }

    @Override
    public String displayName() {
        return "Shoot or Die";
    }

    @Override
    public List<String> description() {
        return List.of("Grab the trident and get a kill", "before the timer runs out.", "Last one standing wins.");
    }

    @Override
    public Material icon() {
        return Material.TRIDENT;
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return plugin.settings().maxPlayers;
    }

    @Override
    public boolean needsRandomLocation() {
        return true;
    }

    @Override
    public String unavailableReason() {
        Match m = plugin.arenas().match(ARENA);
        return m != null && (m.state() != GameState.WAITING || m.playerCount() > 0)
                ? "a Game Night match is already running" : null;
    }

    @Override
    public void start(GameNightMatch gm) {
        Location spot = gm.location();
        if (spot == null || spot.getWorld() == null) {
            gm.abort("no start location");
            return;
        }
        plugin.arenas().removeTemporary(ARENA); // anything left from a match that never cleaned up
        Location center = Spots.findNear(spot, 12);
        Arena arena = new Arena(ARENA, center.getWorld().getName(), true);
        arena.setCenter(Pos.of(center));
        arena.setLobby(Pos.of(center));
        arena.setBorder(center.getX(), center.getZ(), plugin.settings().gameNightBorderSize);
        Match match = plugin.arenas().addTemporary(arena);
        match.setListener(new MatchListener() {
            @Override
            public void eliminated(UUID victim, UUID killer) {
                gm.death(victim, killer);
            }

            @Override
            public void ended(UUID winner, boolean completed) {
                plugin.arenas().removeTemporary(ARENA);
                if (completed) gm.end(winner == null ? List.of() : List.of(winner));
                else gm.abort("the match was stopped");
            }
        });

        for (Player p : gm.onlinePlayers()) {
            if (p.isDead()) continue;
            if (plugin.arenas().matchOf(p) != null) {
                plugin.getLogger().info(p.getName() + " is already in another Shoot or Die arena; left out.");
                continue;
            }
            match.join(p, true);
        }
        String err = match.start(true);
        if (err != null) {
            String why = err.replace('-', ' '); // a message key, e.g. not-enough-players
            match.setListener(null);
            match.forceStop(false);
            plugin.arenas().removeTemporary(ARENA);
            gm.abort("Shoot or Die couldn't start (" + why + ")");
        }
    }

    @Override
    public void stop(GameNightMatch gm) {
        Match match = plugin.arenas().match(ARENA);
        if (match != null) match.forceStop(true);
        plugin.arenas().removeTemporary(ARENA);
    }
}
