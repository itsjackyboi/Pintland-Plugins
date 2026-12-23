package com.pintland.lastorders;

import com.pintland.lastorders.kit.FightClass;
import com.pintland.lastorders.map.Floor;
import com.pintland.lastorders.map.Layout;
import com.pintland.lastorders.map.Layouts;
import com.pintland.lastorders.map.WalkMap;
import com.pintland.lastorders.match.Game;
import com.pintland.lastorders.voice.TeamVoice;
import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.Spot;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What the hub needs to know about Last Orders. */
final class LastOrders implements Minigame {

    private final Plugin plugin;
    private final Settings settings;
    private final Texts texts;
    private final Layouts layouts;
    private final List<FightClass> classes;
    private final TeamVoice voice;
    private Game running;

    LastOrders(Plugin plugin, Settings settings, Texts texts, Layouts layouts, List<FightClass> classes, TeamVoice voice) {
        this.plugin = plugin;
        this.settings = settings;
        this.texts = texts;
        this.layouts = layouts;
        this.classes = classes;
        this.voice = voice;
    }

    boolean isPlaying(Player p) {
        return running != null && running.has(p);
    }

    @Override
    public String id() {
        return "lastorders";
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public String displayName() {
        return "Last Orders";
    }

    @Override
    public List<String> description() {
        return List.of("Plant the poisoned keg, or stop it.", "One life per round.");
    }

    @Override
    public Material icon() {
        return Material.BARREL;
    }

    @Override
    public int minPlayers() {
        return settings.fewest;
    }

    @Override
    public int maxPlayers() {
        return settings.most;
    }

    @Override
    public int maxMinutes() {
        return settings.minutes();
    }

    @Override
    public Set<GamePlace> places() {
        return EnumSet.of(GamePlace.TOWN);
    }

    /** Only towns with a map. All the maps that could be picked have to be inside. */
    @Override
    public AreaRequest area(MinigameTown town, Map<String, String> options) {
        List<Layout> usable = layouts.usable(town);
        if (usable.isEmpty()) return null;
        return AreaRequest.of(80, 20).covering(usable.stream().flatMap(l -> l.all().stream()).toList());
    }

    @Override
    public String unavailableReason() {
        if (running != null) return "it's still running";
        // Two on a team can't have the same class.
        return classes.size() < (settings.most + 1) / 2 ? "classes.yml has too few classes that work" : null;
    }

    @Override
    public void start(MinigameMatch m) {
        List<Layout> usable = new ArrayList<>(layouts.usable(m.town()));
        usable.removeIf(l -> !l.all().stream().allMatch(m.area()::contains));
        Collections.shuffle(usable);
        Set<Long> spots = new HashSet<>();
        for (long s : m.area().spots()) spots.add(s);
        World w = m.area().world();
        for (Layout l : usable) {
            // The hub's spots also lie behind doors a hand can open. Here those stay shut.
            WalkMap map = l.walk((x, y, z) -> spots.contains(Spot.pack(x, y, z))
                    && Floor.open(w.getBlockAt(x, y, z)) && Floor.open(w.getBlockAt(x, y + 1, z)));
            Layout.Point cutOff = l.cutOff(map);
            if (cutOff != null) {
                layouts.broken(l, "nobody can walk from the attackers' start to " + cutOff.label);
                continue;
            }
            running = new Game(plugin, settings, texts, classes, voice, m, l, map, () -> running = null);
            running.begin();
            return;
        }
        m.abort("no map in " + m.placeName() + " can be used right now");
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
