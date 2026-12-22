package com.pintland.murdermystery;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.murdermystery.voice.SpectatorVoice;
import org.bukkit.Material;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** What the hub needs to know about Murder Mystery. */
final class MurderMystery implements Minigame {

    private final Plugin plugin;
    private final Settings settings;
    private final Texts texts;
    private final SpectatorVoice voice;
    /** Remembers who had which role, from match to match. */
    private final RolePicker picker;
    private int tests;
    private Match running;

    MurderMystery(Plugin plugin, Settings settings, Texts texts, SpectatorVoice voice) {
        this.plugin = plugin;
        this.settings = settings;
        this.texts = texts;
        this.voice = voice;
        this.picker = new RolePicker(settings.fairness(), new Random());
    }

    @Override
    public String id() {
        return "murdermystery";
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public String displayName() {
        return "Murder Mystery";
    }

    @Override
    public List<String> description() {
        return List.of("One of you is a murderer.", "One has a bow. Trust nobody.");
    }

    @Override
    public Material icon() {
        return Material.IRON_SWORD;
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
        return EnumSet.of(GamePlace.TOWN);
    }

    @Override
    public AreaRequest area(Map<String, String> options) {
        return AreaRequest.of(settings.area(), settings.smallestArea());
    }

    @Override
    public String unavailableReason() {
        return running == null ? null : "it's still running";
    }

    @Override
    public void start(MinigameMatch m) {
        List<UUID> players = m.onlinePlayers().stream().map(org.bukkit.entity.Player::getUniqueId).toList();
        // Trying it alone: a different role every time.
        Map<UUID, Role> roles = m.isTest() && players.size() == 1
                ? Map.of(players.getFirst(), Role.values()[tests++ % 3])
                : picker.pick(players, players.size() >= settings.twoFrom() ? 2 : 1);
        running = new Match(plugin, settings, texts, voice, m, roles, () -> running = null);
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
