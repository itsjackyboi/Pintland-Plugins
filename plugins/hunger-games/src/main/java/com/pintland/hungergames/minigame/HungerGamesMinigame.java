package com.pintland.hungergames.minigame;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.hungergames.HungerGamesPlugin;
import com.pintland.hungergames.arena.ArenaScan;
import com.pintland.hungergames.arena.Pos;
import com.pintland.hungergames.game.GameManager;
import com.pintland.hungergames.game.RoundHost;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lets the minigames hub put Hunger Games to a vote, in the town players pick. The border starts as the largest square that
 * fits in the town (up to borderSize) and the shrink phases are scaled to it. Only loaded when the minigames hub is
 * installed (see {@link #register}).
 */
public final class HungerGamesMinigame implements Minigame {

    /** Towns where not even a square this size fits aren't offered. */
    private static final int SMALLEST = 60;
    private static final double OFF_CENTRE = 10;

    private final HungerGamesPlugin plugin;
    private final GameManager games;

    private HungerGamesMinigame(HungerGamesPlugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
    }

    /** Call only when PintlandMinigamesHub is enabled: this is the first place its classes are touched. */
    public static void register(HungerGamesPlugin plugin, GameManager games) {
        plugin.getServer().getServicesManager().register(Minigame.class, new HungerGamesMinigame(plugin, games),
                plugin, ServicePriority.Normal);
        plugin.getLogger().info("Registered with the minigames hub.");
    }

    @Override
    public String id() {
        return "hungergames";
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public String displayName() {
        return "Hunger Games";
    }

    @Override
    public List<String> description() {
        return List.of("Loot the town's chests, watch the border", "and be the last one standing.");
    }

    @Override
    public Material icon() {
        return Material.GOLDEN_SWORD;
    }

    @Override
    public Set<GamePlace> places() {
        return EnumSet.of(GamePlace.TOWN);
    }

    @Override
    public AreaRequest area(Map<String, String> options) {
        return new AreaRequest((int) plugin.settings().borderSize(), SMALLEST, 120, true, true);
    }

    @Override
    public int rejoinSeconds() {
        return plugin.settings().rejoinGraceSeconds();
    }

    @Override
    public String unavailableReason() {
        return games.game() != null ? "a Hunger Games round is already running" : null;
    }

    @Override
    public void start(MinigameMatch match) {
        Location center = match.area().center();
        double reach = plugin.settings().ringRadius() + 4;
        long[] near = java.util.Arrays.stream(match.area().spots()).filter(s -> {
            double dx = Pos.x(s) + 0.5 - center.getX(), dz = Pos.z(s) + 0.5 - center.getZ();
            return dx * dx + dz * dz <= reach * reach;
        }).toArray();
        var arena = new ArenaScan.Result(match.area().openSpots(), near,
                Pos.pack(center.getBlockX(), center.getBlockY(), center.getBlockZ()), match.area().spots().length);
        var box = match.area().bounds();
        double x = box.getCenterX(), z = box.getCenterZ(), size = match.area().size();
        if (Math.hypot(center.getX() - x, center.getZ() - z) > OFF_CENTRE) {
            // A drawn play area whose ground isn't in the middle of its box: close in on the ground instead.
            x = center.getX();
            z = center.getZ();
            size = 2 * Math.max(Math.max(x - box.getMinX(), box.getMaxX() - x), Math.max(z - box.getMinZ(), box.getMaxZ() - z));
        }
        String error = games.startHosted(match.onlinePlayers(), center, x, z, size, arena, match.isTest(), new Host(match));
        if (error != null) match.abort(error);
    }

    @Override
    public boolean playerLeft(MinigameMatch match, UUID player, LeaveReason reason) {
        return games.leaveHosted(player);
    }

    @Override
    public void playerBack(MinigameMatch match, Player player) {
        games.backHosted(player);
    }

    @Override
    public void stop(MinigameMatch match) {
        games.stop();
    }

    private record Host(MinigameMatch match) implements RoundHost {
        @Override
        public void place(Block block, BlockData data) {
            match.placeBlock(block, data);
        }

        @Override
        public void track(Entity entity) {
            match.track(entity);
        }

        @Override
        public boolean teleport(Player player, Location to) {
            return match.teleport(player, to);
        }

        @Override
        public void started() {
            match.started();
        }

        @Override
        public void death(UUID victim, UUID killer) {
            match.death(victim, killer);
        }

        @Override
        public void ended(UUID winner) {
            match.end(winner == null ? List.of() : List.of(winner));
        }

        @Override
        public void failed(String reason) {
            match.abort(reason);
        }
    }
}
