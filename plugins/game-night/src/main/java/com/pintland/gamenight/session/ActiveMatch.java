package com.pintland.gamenight.session;

import com.pintland.gamenight.api.GameNightCity;
import com.pintland.gamenight.api.GameNightGame;
import com.pintland.gamenight.api.GameNightMatch;
import com.pintland.gamenight.world.City;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The match handed to a game. Reports are passed to the session on the main thread. */
final class ActiveMatch implements GameNightMatch {

    final Session session;
    final Plugin plugin;
    final GameNightGame game;
    final String gameId;
    final String gameName;
    final List<UUID> players;
    final Map<UUID, String> names = new LinkedHashMap<>();
    final Location location;
    final City city;
    final long startedAt = System.currentTimeMillis();
    final Map<UUID, Integer> kills = new HashMap<>();
    final Map<UUID, Integer> deaths = new HashMap<>();
    volatile boolean active = true;

    ActiveMatch(Session session, Plugin plugin, GameNightGame game, String gameId, String gameName,
                List<Player> players, Location location, City city) {
        this.session = session;
        this.plugin = plugin;
        this.game = game;
        this.gameId = gameId;
        this.gameName = gameName;
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
            names.put(p.getUniqueId(), p.getName());
        }
        this.players = List.copyOf(ids);
        this.location = location == null ? null : location.clone();
        this.city = city;
    }

    @Override
    public String gameId() {
        return gameId;
    }

    @Override
    public List<UUID> players() {
        return players;
    }

    @Override
    public List<Player> onlinePlayers() {
        List<Player> list = new ArrayList<>();
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    @Override
    public Location location() {
        return location == null ? null : location.clone();
    }

    @Override
    public GameNightCity city() {
        return city;
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public void death(UUID victim, UUID killer) {
        main(() -> session.onDeath(this, victim, killer));
    }

    @Override
    public void end(Collection<UUID> winners) {
        List<UUID> copy = winners == null ? List.of() : List.copyOf(winners);
        main(() -> session.onEnd(this, copy));
    }

    @Override
    public void abort(String reason) {
        main(() -> session.onAbort(this, reason == null ? "no reason given" : reason));
    }

    private void main(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, r);
        }
    }
}
