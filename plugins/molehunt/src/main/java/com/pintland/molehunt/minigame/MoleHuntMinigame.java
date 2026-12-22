package com.pintland.molehunt.minigame;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.WildRequest;
import com.pintland.molehunt.MoleHuntPlugin;
import com.pintland.molehunt.game.ExternalListener;
import com.pintland.molehunt.game.GameManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lets the minigames hub put MoleHunt to a vote. Only loaded when the minigames hub is installed (see {@link #register}),
 * so MoleHunt never needs the minigames hub to run.
 */
public final class MoleHuntMinigame implements Minigame {

    private final MoleHuntPlugin plugin;
    private final GameManager games;

    private MoleHuntMinigame(MoleHuntPlugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
    }

    /** Call only when PintlandMinigamesHub is enabled: this is the first place its classes are touched. */
    public static void register(MoleHuntPlugin plugin, GameManager games) {
        plugin.getServer().getServicesManager().register(Minigame.class, new MoleHuntMinigame(plugin, games), plugin,
                ServicePriority.Normal);
        plugin.getLogger().info("Registered with the minigames hub.");
    }

    @Override
    public String id() {
        return "molehunt";
    }

    @Override
    public String displayName() {
        return "MoleHunt";
    }

    @Override
    public List<String> description() {
        return List.of("Kill the Ender Dragon before the", "hidden mole(s) take you out.", "Trust no one.");
    }

    @Override
    public Material icon() {
        return Material.IRON_SHOVEL;
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public Set<GamePlace> places() {
        return EnumSet.of(GamePlace.WILD);
    }

    /** New land, far from anything anyone has built. */
    @Override
    public WildRequest wild() {
        double distance = plugin.settings().startDistance();
        return distance > 0 ? new WildRequest(distance, true) : WildRequest.NORMAL;
    }

    /** MoleHunt has its own shrinking border and spreads the players itself. */
    @Override
    public AreaRequest area(Map<String, String> options) {
        return AreaRequest.open((int) plugin.settings().borderSize());
    }

    @Override
    public boolean buildInWild() {
        return true;
    }

    /** Someone who logs off is still in the game and can come back any time, as in /mh start. */
    @Override
    public int rejoinSeconds() {
        return -1;
    }

    @Override
    public boolean playerLeft(MinigameMatch match, UUID player, LeaveReason reason) {
        return games.leaveHosted(player);
    }

    @Override
    public String unavailableReason() {
        return games.busy() ? "a MoleHunt game is already running" : games.impersonating();
    }

    @Override
    public void start(MinigameMatch match) {
        String error = games.startExternal(match.onlinePlayers(), match.location(), match.isTest(), new ExternalListener() {
            @Override
            public boolean teleport(Player player, Location to) {
                return match.teleport(player, to);
            }

            @Override
            public void started() {
                match.started();
            }

            @Override
            public void release(UUID player) {
                match.release(player);
            }

            @Override
            public void death(UUID victim, UUID killer) {
                match.death(victim, killer);
            }

            @Override
            public void finished(Set<UUID> winners) {
                match.end(winners);
            }

            @Override
            public void aborted(String reason) {
                match.abort(reason);
            }
        });
        if (error != null) match.abort(error);
    }

    @Override
    public void stop(MinigameMatch match) {
        games.stop();
    }
}
