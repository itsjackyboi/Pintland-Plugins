package com.pintland.zonewars;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.Material;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Rounds with the same gear for everyone, in a zone that shrinks and moves. What the hub needs to know about it. */
final class ZoneWars implements Minigame {

    private final Plugin plugin;
    private final Settings settings;
    private final Texts texts;
    /** Goes on from match to match, so the next one starts with loadouts that weren't used yet. */
    private final Deck<Loadout> loadouts;
    private final boolean ready;
    private Match running;

    ZoneWars(Plugin plugin, Settings settings, Texts texts, List<Loadout> loadouts) {
        this.plugin = plugin;
        this.settings = settings;
        this.texts = texts;
        this.ready = !loadouts.isEmpty();
        this.loadouts = new Deck<>(loadouts, new Random());
    }

    @Override
    public String id() {
        return "zonewars";
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public String displayName() {
        return "Zone Wars";
    }

    @Override
    public List<String> description() {
        return List.of("Same gear, tiny zone.", "Last one standing. First to " + settings.roundsToWin() + " rounds wins.");
    }

    @Override
    public Material icon() {
        return Material.TRIDENT;
    }

    @Override
    public int minPlayers() {
        return settings.fewest();
    }

    @Override
    public int maxPlayers() {
        return settings.most();
    }

    @Override
    public Set<GamePlace> places() {
        return EnumSet.of(GamePlace.TOWN, GamePlace.WILD);
    }

    @Override
    public AreaRequest area(Map<String, String> options) {
        return AreaRequest.of(settings.area(), settings.smallestArea());
    }

    @Override
    public String unavailableReason() {
        if (!ready) return "its config has no loadouts that work";
        return running == null ? null : "it's still running";
    }

    @Override
    public void start(MinigameMatch m) {
        running = new Match(plugin, settings, texts, loadouts, m, () -> running = null);
        running.begin();
    }

    @Override
    public void stop(MinigameMatch m) {
        if (running != null && running.is(m)) running.close();
    }

    @Override
    public boolean playerLeft(MinigameMatch m, UUID player, LeaveReason reason) {
        return running != null && running.is(m) && running.left(player);
    }
}
