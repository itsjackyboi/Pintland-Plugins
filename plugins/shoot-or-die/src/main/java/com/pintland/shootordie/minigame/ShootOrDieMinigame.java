package com.pintland.shootordie.minigame;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.arena.Arena;
import com.pintland.shootordie.arena.Pos;
import com.pintland.shootordie.game.GameState;
import com.pintland.shootordie.game.ItemFactory;
import com.pintland.shootordie.game.LeaveMode;
import com.pintland.shootordie.game.Match;
import com.pintland.shootordie.game.MatchListener;
import com.pintland.shootordie.game.Spots;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.ServicePriority;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lets the minigames hub put Shoot or Die to a vote. Each match gets a temporary arena on the random spot the minigames hub
 * picked: the trident spawns there, players stand on a ring around it, and the border is
 * minigames.border-size. The arena is never saved and is removed when the match ends.
 * Only loaded when the minigames hub is installed (see {@link #register}).
 */
public final class ShootOrDieMinigame implements Minigame {

    /** Shown in the win broadcast ("won Shoot or Die in the minigames!"). */
    private static final String ARENA = "the minigames";

    private final ShootOrDiePlugin plugin;

    private ShootOrDieMinigame(ShootOrDiePlugin plugin) {
        this.plugin = plugin;
    }

    /** Call only when PintlandMinigamesHub is enabled: this is the first place its classes are touched. */
    public static void register(ShootOrDiePlugin plugin) {
        plugin.getServer().getServicesManager().register(Minigame.class, new ShootOrDieMinigame(plugin), plugin,
                ServicePriority.Normal);
        plugin.getLogger().info("Registered with the minigames hub.");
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
    public int apiVersion() {
        return 2;
    }

    @Override
    public Set<GamePlace> places() {
        return EnumSet.of(GamePlace.WILD);
    }

    /** The match has its own border, which shrinks and eliminates. */
    @Override
    public AreaRequest area(Map<String, String> options) {
        return AreaRequest.open((int) Math.ceil(plugin.settings().minigameBorderSize));
    }

    /** Cobwebs and wool are the only blocks anyone can place. They disappear by themselves. */
    @Override
    public boolean mayPlace(MinigameMatch gm, Player player, Block block, ItemStack item) {
        Match m = plugin.arenas().matchOf(player);
        return m != null && m.canPlace(player, ItemFactory.supportType(item), block.getLocation());
    }

    /** Spectators vote for the next drops with /sod vote. */
    @Override
    public List<String> commands() {
        return List.of("sod");
    }

    @Override
    public boolean playerLeft(MinigameMatch gm, UUID player, LeaveReason reason) {
        Match m = plugin.arenas().matchOf(player);
        Player p = Bukkit.getPlayer(player);
        if (m == null || p == null || !ARENA.equals(m.arena().name())) return false;
        boolean wasIn = m.isAlive(p) && m.state() != GameState.ENDED;
        m.leave(p, LeaveMode.QUIT);
        return wasIn;
    }

    @Override
    public String unavailableReason() {
        Match m = plugin.arenas().match(ARENA);
        return m != null && (m.state() != GameState.WAITING || m.playerCount() > 0)
                ? "a minigames match is already running" : null;
    }

    @Override
    public void start(MinigameMatch gm) {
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
        arena.setBorder(center.getX(), center.getZ(), plugin.settings().minigameBorderSize);
        Match match = plugin.arenas().addTemporary(arena);
        match.host(new MatchListener() {
            @Override
            public boolean teleport(Player player, Location to) {
                return gm.teleport(player, to);
            }

            @Override
            public void track(Entity entity) {
                gm.track(entity);
            }

            @Override
            public void removeBlock(Block block) {
                gm.removeBlock(block);
            }

            @Override
            public void started() {
                gm.started();
            }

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
        }, gm.isTest());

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
    public void stop(MinigameMatch gm) {
        Match match = plugin.arenas().match(ARENA);
        if (match != null) match.forceStop(true);
        plugin.arenas().removeTemporary(ARENA);
    }
}
