package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.PlayArea;
import com.pintland.minigameshub.api.Spot;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** What the hub needs to know about Pub Crawl. */
final class PubCrawl implements Minigame {

    private final Plugin plugin;
    private final Settings settings;
    private final Texts texts;
    private final PubList pubs;
    private final Comfort comfort;
    private final Random random = new Random();
    private Race running;

    PubCrawl(Plugin plugin, Settings settings, Texts texts, PubList pubs, Comfort comfort) {
        this.plugin = plugin;
        this.settings = settings;
        this.texts = texts;
        this.pubs = pubs;
        this.comfort = comfort;
    }

    Settings settings() {
        return settings;
    }

    boolean isRacing(Player p) {
        return running != null && running.has(p);
    }

    @Override
    public String id() {
        return "pubcrawl";
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public String displayName() {
        return "Pub Crawl";
    }

    @Override
    public List<String> description() {
        return List.of("One drink at every pub.", "Try to stay upright.");
    }

    @Override
    public Material icon() {
        return Material.HONEY_BOTTLE;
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
    public int maxMinutes() {
        return settings.limit() / 60 + settings.lastCall() / 60 + 3;
    }

    @Override
    public Set<GamePlace> places() {
        return EnumSet.of(GamePlace.TOWN);
    }

    /** For {@code /pubcrawl comfort}. */
    @Override
    public List<String> commands() {
        return List.of("pubcrawl");
    }

    @Override
    public AreaRequest area(MinigameTown town, Map<String, String> options) {
        List<Pub> usable = pubs.usable(town);
        if (usable.size() < settings.fewestPubs()) return null;
        return AreaRequest.of(settings.area(), settings.smallestArea()).covering(usable.stream().map(Pub::location).toList());
    }

    @Override
    public String unavailableReason() {
        return running == null ? null : "it's still running";
    }

    @Override
    public void start(MinigameMatch m) {
        List<Pub> open = pubs.in(m.town().id()).stream()
                .filter(p -> p.location() != null && m.area().contains(p.location())).filter(this::open).filter(p -> {
                    boolean ok = canWalkTo(m.area(), p);
                    if (!ok) pubs.unreachable(p);
                    return ok;
                }).toList();
        if (open.size() < settings.fewestPubs()) {
            m.abort("too few pubs in " + m.placeName() + " can be used right now");
            return;
        }
        Route<Pub> route = Route.pick(open, settings.fewestPubs(), settings.mostPubs(), settings.openingDrink(), random);
        running = new Race(plugin, settings, texts, comfort, m, route, () -> running = null);
        running.begin();
    }

    private boolean open(Pub p) {
        return pubs.check(p) && pubs.problem(p) == null;
    }

    /** The hub has walked the whole area already, through doors a hand can open. */
    private static boolean canWalkTo(PlayArea area, Pub p) {
        for (long s : area.spots()) {
            if (Math.abs(Spot.x(s) + 0.5 - p.x()) <= 2 && Math.abs(Spot.z(s) + 0.5 - p.z()) <= 2 && Math.abs(Spot.y(s) - p.y()) <= 1.6) return true;
        }
        return false;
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
