package com.pintland.molehunt.gamenight;

import com.pintland.gamenight.api.GameNightGame;
import com.pintland.gamenight.api.GameNightMatch;
import com.pintland.molehunt.MoleHuntPlugin;
import com.pintland.molehunt.game.ExternalListener;
import com.pintland.molehunt.game.GameManager;
import org.bukkit.Material;
import org.bukkit.plugin.ServicePriority;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lets Game Night put MoleHunt to a vote. Only loaded when Game Night is installed (see {@link #register}),
 * so MoleHunt never needs Game Night to run.
 */
public final class MoleHuntGameNight implements GameNightGame {

    private final GameManager games;

    private MoleHuntGameNight(GameManager games) {
        this.games = games;
    }

    /** Call only when PintlandGameNight is enabled: this is the first place its classes are touched. */
    public static void register(MoleHuntPlugin plugin, GameManager games) {
        plugin.getServer().getServicesManager().register(GameNightGame.class, new MoleHuntGameNight(games), plugin,
                ServicePriority.Normal);
        plugin.getLogger().info("Registered with Game Night.");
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
    public boolean needsRandomLocation() {
        return true;
    }

    @Override
    public String unavailableReason() {
        return games.game() != null ? "a MoleHunt game is already running" : null;
    }

    @Override
    public void start(GameNightMatch match) {
        String error = games.startExternal(match.onlinePlayers(), match.location(), new ExternalListener() {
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
    public void stop(GameNightMatch match) {
        games.stop();
    }
}
