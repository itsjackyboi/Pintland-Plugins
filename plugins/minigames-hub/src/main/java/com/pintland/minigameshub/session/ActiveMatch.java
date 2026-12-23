package com.pintland.minigameshub.session;

import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.PlayArea;
import com.pintland.minigameshub.area.Area;
import com.pintland.minigameshub.games.GameRegistry;
import com.pintland.minigameshub.rules.Rules;
import com.pintland.minigameshub.world.City;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The match handed to a game. Reports are passed to the session on the main thread. */
final class ActiveMatch implements MinigameMatch {

    final Session session;
    final Plugin plugin;
    final Rules rules;
    final GameRegistry.Installed game;
    final Area area;
    final City city;
    final GamePlace place;
    final Map<String, String> options;
    final boolean test;
    final long startedAt = System.currentTimeMillis();
    final Map<UUID, Integer> kills = new HashMap<>();
    final Map<UUID, Integer> deaths = new HashMap<>();
    final Map<UUID, String> names = new LinkedHashMap<>();
    /** Logged off, but may still come back. */
    final Map<UUID, BukkitTask> away = new HashMap<>();
    List<UUID> players = List.of();
    volatile boolean active = true;
    boolean started;
    /** While the game handles a leaving player, its reports wait so that player's death is counted first. */
    List<Runnable> held;

    ActiveMatch(Session session, Plugin plugin, Rules rules, GameRegistry.Installed game, Area area, City city,
                GamePlace place, Map<String, String> options, boolean test) {
        this.session = session;
        this.plugin = plugin;
        this.rules = rules;
        this.game = game;
        this.area = area;
        this.city = city;
        this.place = place;
        this.options = Map.copyOf(options);
        this.test = test;
    }

    void roster(List<Player> list) {
        List<UUID> ids = new ArrayList<>();
        for (Player p : list) {
            ids.add(p.getUniqueId());
            names.put(p.getUniqueId(), p.getName());
        }
        players = List.copyOf(ids);
    }

    @Override
    public String gameId() {
        return game.id();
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
            if (p != null && rules.playing(id)) list.add(p);
        }
        return list;
    }

    @Override
    public Location location() {
        return area == null ? null : area.center();
    }

    @Override
    public MinigameTown town() {
        return city;
    }

    @Override
    public GamePlace place() {
        return place;
    }

    @Override
    public String placeName() {
        return city != null ? city.displayName() : "The Wild";
    }

    @Override
    public PlayArea area() {
        return area;
    }

    @Override
    public String option(String voteId) {
        return options.get(voteId);
    }

    @Override
    public Map<String, String> options() {
        return options;
    }

    @Override
    public boolean isTest() {
        return test;
    }

    @Override
    public boolean isPlaying(UUID player) {
        return players.contains(player) && rules.playing(player);
    }

    @Override
    public void placeBlock(Block block, BlockData data) {
        if (active) rules.changes().place(block, data);
    }

    @Override
    public void removeBlock(Block block) {
        rules.changes().unplace(block);
    }

    @Override
    public boolean isMatchBlock(Block block) {
        return rules.changes().isPlaced(block);
    }

    @Override
    public <T extends Entity> T track(T entity) {
        if (active) return rules.track(entity);
        entity.remove(); // made just after the match was over
        return entity;
    }

    @Override
    public void openMenu(Player player, Inventory menu) {
        rules.openMenu(player, menu);
    }

    @Override
    public boolean teleport(Player player, Location to) {
        return active && rules.teleport(player, to);
    }

    @Override
    public void setPvp(boolean on) {
        if (active) rules.pvp(on);
    }

    @Override
    public void voiceGroup(UUID player, String name) {
        main(() -> {
            if (active && isPlaying(player)) rules.voiceGroup(player, name);
        });
    }

    @Override
    public void started() {
        main(() -> session.onStarted(this));
    }

    @Override
    public void release(UUID player) {
        main(() -> session.onRelease(this, player));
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
        report(() -> session.onEnd(this, copy));
    }

    @Override
    public void abort(String reason) {
        report(() -> session.onAbort(this, reason == null ? "no reason given" : reason));
    }

    private void report(Runnable r) {
        main(() -> {
            if (held != null) held.add(r);
            else r.run();
        });
    }

    private void main(Runnable r) {
        if (Bukkit.isPrimaryThread()) r.run();
        else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, r);
    }
}
