package com.pintland.minigameshub.session;

import com.pintland.minigameshub.MinigamesHubPlugin;
import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.OptionVote;
import com.pintland.minigameshub.api.WildRequest;
import com.pintland.minigameshub.area.Area;
import com.pintland.minigameshub.area.AreaFinder;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.config.Settings;
import com.pintland.minigameshub.games.GameRegistry;
import com.pintland.minigameshub.games.GameRegistry.Installed;
import com.pintland.minigameshub.rules.RuleSet;
import com.pintland.minigameshub.rules.Rules;
import com.pintland.minigameshub.stats.StatsStore;
import com.pintland.minigameshub.world.Arenas;
import com.pintland.minigameshub.world.City;
import com.pintland.minigameshub.world.RandomSpot;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.logging.Level;

import static com.pintland.minigameshub.kit.Texts.tag;

/**
 * One evening of minigames. Everything runs on the main thread, driven by a once-a-second tick plus events:
 *
 * <pre>
 * /minigames start -> JOINING -> vote on a game -> [vote on its options] -> [vote on a place]
 *      -> PREPARING (find the play area) -> PLAYING -> results -> [round finale] -> play again? -> vote on a game ...
 * </pre>
 * The shared rules ({@link Rules}) go on right before a game starts and come off right after it ends, whichever
 * way it ends.
 */
public final class Session {

    /** A place where no play area was found: this request, on this version of the place. */
    private record Bad(AreaRequest want, Object version) {}

    public enum Phase { IDLE, JOINING, VOTING, PAUSE, PREPARING, PLAYING }

    /** How long a match waits when every player still in it is offline. */
    private static final int EVERYONE_GONE_SECONDS = 120;

    private static final int STANDINGS_SHOWN = 5;
    private static final int PREPARE_LIMIT = 180;
    private static final int WILD_TRIES = 4;
    private static final Object WILD = new Object();

    private final MinigamesHubPlugin plugin;
    private final StatsStore stats;
    private final Rules rules;
    private final GameRegistry games;
    private final AreaFinder finder;

    /** Everyone in the session, also while offline for a moment. */
    private final Set<UUID> members = new LinkedHashSet<>();
    /** Where each of them stood before the session. */
    private final Map<UUID, Location> homes = new HashMap<>();

    private Phase phase = Phase.IDLE;
    private int countdown;
    private Runnable next;
    private Vote vote;
    private boolean askingAgain;
    private BossBar joinBar;
    private int token;
    private boolean testing;

    private Installed chosen;
    private City chosenCity;
    private AreaRequest asked;
    private final Map<String, String> options = new LinkedHashMap<>();
    private String forcedNext;
    /** What was picked last time, per question, so votes offer something else when they can. */
    private final Map<String, Object> lastPicks = new HashMap<>();
    /**
     * game|town pairs where no play area was found, until the next restart, and what was asked for. If the game asks for
     * something else, such as spots an admin has moved, the town gets another chance.
     */
    private final Pictures pictures;
    private final Map<String, Bad> badPlaces = new HashMap<>();

    private ActiveMatch match;
    private boolean launched;
    private int emptySeconds;

    public Session(MinigamesHubPlugin plugin, StatsStore stats, Rules rules, GameRegistry games) {
        this.plugin = plugin;
        this.stats = stats;
        this.rules = rules;
        this.games = games;
        this.finder = new AreaFinder(plugin);
        this.pictures = new Pictures(plugin);
    }

    /** After /minigames reload. */
    public void reloaded() {
        pictures.forget();
    }

    private Settings s() {
        return plugin.settings();
    }

    private Texts m() {
        return plugin.settings().messages();
    }

    public boolean active() {
        return phase != Phase.IDLE;
    }

    public boolean isMember(UUID id) {
        return members.contains(id);
    }

    // =====================================================================================
    // Who's in
    // =====================================================================================

    public List<Player> online() {
        List<Player> list = new ArrayList<>();
        for (UUID id : members) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    private Audience all() {
        return Audience.audience(online());
    }

    private List<Player> outsiders() {
        List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
        list.removeIf(p -> members.contains(p.getUniqueId()) || !p.hasPermission("minigames.play"));
        return list;
    }

    private int fewest() {
        return testing ? 1 : s().minPlayers();
    }

    private void add(Player p) {
        members.add(p.getUniqueId());
        homes.putIfAbsent(p.getUniqueId(), p.getLocation());
    }

    public void join(Player p) {
        if (!members.contains(p.getUniqueId()) && testing) {
            m().send(p, "test-running");
            return;
        }
        if (members.contains(p.getUniqueId())) {
            m().send(p, "already-joined");
            return;
        }
        if (phase == Phase.IDLE) {
            m().send(p, "no-session");
            return;
        }
        add(p);
        int count = online().size();
        m().send(p, match != null ? "joined-next" : "joined", tag("count", count));
        for (Player other : online()) {
            if (!other.equals(p) && !rules.playing(other.getUniqueId())) {
                m().send(other, "joined-broadcast", tag("player", p.getName()), tag("count", count));
            }
        }
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.6f);
        if (vote == null) return;
        if (askingAgain) { // joining now is the same as "play again"
            vote.voters.add(p.getUniqueId());
            vote.questions.getFirst().votes.put(p.getUniqueId(), 0);
            vote.bossBar.addViewer(p);
            redrawMenus();
        } else {
            openMenu(p);
        }
    }

    public void leave(Player p) {
        UUID id = p.getUniqueId();
        boolean playing = match != null && rules.playing(id);
        if (!members.contains(id) && !playing) {
            m().send(p, "not-joined");
            return;
        }
        if (testing) {
            if (match != null) stopMatch("the test was stopped");
            else end("test-over");
            return;
        }
        if (playing) leaveMatch(match, id, LeaveReason.LEFT);
        forget(p);
        m().send(p, "left");
    }

    private void forget(Player p) {
        members.remove(p.getUniqueId());
        homes.remove(p.getUniqueId());
        dropVoter(p);
    }

    private void dropVoter(Player p) {
        if (vote == null) return;
        if (vote.screens.contains(p.getUniqueId())) p.closeDialog();
        vote.forget(p.getUniqueId());
        vote.bossBar.removeViewer(p);
        if (VoteMenu.isOpenFor(p, vote)) p.closeInventory();
        redrawMenus();
    }

    // =====================================================================================
    // Start and stop
    // =====================================================================================

    public void start(CommandSender sender) {
        if (active()) {
            m().send(sender, testing ? "test-running" : "already-running");
            return;
        }
        phase = Phase.JOINING;
        countdown = s().joinSeconds();
        if (sender instanceof Player p) add(p);
        joinBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        String who = sender instanceof Player p ? p.getName() : "The server";
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean in = members.contains(p.getUniqueId());
            if (!in && !p.hasPermission("minigames.play")) continue;
            m().send(p, in ? "session-started-you" : "session-started", tag("player", who), tag("seconds", countdown));
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.2f);
            p.showBossBar(joinBar);
        }
        updateJoinBar();
    }

    private void updateJoinBar() {
        int count = online().size();
        joinBar.name(m().get("join-bossbar", tag("seconds", Math.max(0, countdown)), tag("count", count)));
        joinBar.progress(Math.clamp(countdown / (float) s().joinSeconds(), 0f, 1f));
    }

    private void tickJoining() {
        countdown--;
        int count = online().size();
        updateJoinBar();
        if (countdown > 0 && !(outsiders().isEmpty() && count >= fewest())) return;
        if (joinBar != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(joinBar);
        joinBar = null;
        if (count < fewest()) end("too-few-joined");
        else nextGame();
    }

    /** /minigames stop. */
    public void stop(CommandSender sender) {
        if (!active()) {
            m().send(sender, "no-session");
            return;
        }
        if (match != null) stopMatch("it was stopped");
        end("session-stopped");
    }

    /** Ends the session. A running match must be closed first. */
    private void end(String messageKey) {
        if (messageKey != null) m().send(all(), messageKey, tag("min", fewest()));
        closeVote();
        if (joinBar != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(joinBar);
        joinBar = null;
        finder.cancel();
        token++;
        next = null;
        chosen = null;
        chosenCity = null;
        options.clear();
        testing = false;
        phase = Phase.IDLE;
        members.clear();
        homes.clear();
    }

    /** Plugin disable: stop a running match and give everyone their things back, all in this tick. */
    public void disable() {
        if (match != null) stopMatch("the server is stopping");
        end(null);
    }

    // =====================================================================================
    // Tick (once a second)
    // =====================================================================================

    public void tick() {
        switch (phase) {
            case IDLE -> { }
            case JOINING -> tickJoining();
            case VOTING -> tickVote();
            case PAUSE -> {
                if (--countdown > 0) return;
                Runnable r = next;
                next = null;
                if (r != null) r.run();
                else nextGame();
            }
            case PREPARING -> {
                m().actionBar(all(), "preparing-actionbar", tag("game", chosen.name()), tag("place", placeName()));
                if (--countdown <= 0) {
                    finder.cancel();
                    placeFailed("it took too long");
                }
            }
            case PLAYING -> tickPlaying();
        }
    }

    private void pause(int seconds, Runnable then) {
        phase = Phase.PAUSE;
        countdown = seconds;
        next = then;
    }

    /** Too few people left to go on? Then the session is over. */
    private boolean tooFew() {
        if (online().size() >= fewest()) return false;
        end("not-enough-players");
        return true;
    }

    // =====================================================================================
    // Which games can be played
    // =====================================================================================

    /** Null if the game can be offered to this many players, else why not. */
    public String whyNot(Installed g, int players) {
        if (games.isOff(g.id())) return "switched off";
        if (!testing) {
            if (players < g.minPlayers()) return "needs " + g.minPlayers() + " or more players";
            if (g.maxPlayers() > 0 && players > g.maxPlayers()) return "takes at most " + g.maxPlayers() + " players";
        }
        try {
            String busy = g.game().unavailableReason();
            if (busy != null) return busy;
            if (!places(g, Map.of(), players).isEmpty()) return null;
            if (g.places().contains(GamePlace.WILD)) return RandomSpot.whyNot(s().randomLocation(), g.game().wild());
            return whyNoTown(g, players);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, g.name() + " threw while checking if it can be played", t);
            return "it broke while being checked";
        }
    }

    private String whyNoTown(Installed g, int players) {
        List<City> towns = towns();
        if (towns.isEmpty()) return "no towns set up";
        towns = towns.stream().filter(c -> c.allows(g.id())).toList();
        if (towns.isEmpty()) return "no play area is ticked for it";
        List<AreaRequest> wants = towns.stream().map(c -> request(g, c, Map.of(), players)).filter(Objects::nonNull).toList();
        if (wants.isEmpty()) return "no town is set up for this game yet";
        return wants.stream().allMatch(w -> w.mustContain().isEmpty()) ? "no town has enough room for it"
                : "the spots set up for it don't fit inside any town";
    }

    /** Where games can be played: the drawn play areas, or if there are none, the towns from the config. */
    public List<City> towns() {
        List<City> drawn = Arenas.all(plugin.getLogger());
        if (drawn != null) return drawn.stream().filter(City::usable).toList();
        List<City> list = new ArrayList<>();
        for (Settings.CityConfig c : s().cities()) {
            City city = City.resolve(c, plugin.regions());
            if (city != null) list.add(city);
        }
        return list;
    }

    /** The towns and, maybe, {@link #WILD} this game can be played in with these options. */
    private List<Object> places(Installed g, Map<String, String> opts, int players) {
        List<Object> list = new ArrayList<>();
        if (g.places().contains(GamePlace.TOWN)) {
            for (City c : towns()) {
                if (!c.allows(g.id())) continue;
                AreaRequest want = request(g, c, opts, players);
                if (want != null && !new Bad(want, c.version()).equals(badPlaces.get(g.id() + "|" + c.id())) && c.whyNot(want) == null && roomForOptions(g, c, want, players)) list.add(c);
            }
        }
        if (g.places().contains(GamePlace.WILD) && RandomSpot.whyNot(s().randomLocation(), g.game().wild()) == null) list.add(WILD);
        return list;
    }

    /**
     * Ticking a game for a small play area overrules the size it usually needs. But what was voted for may need more
     * than the game itself, like two flags that have to be far apart, and that still counts.
     */
    private boolean roomForOptions(Installed g, City c, AreaRequest want, int players) {
        if (c.ticked() == null) return true; // measured already
        AreaRequest usual = request(g, c, Map.of(), players);
        return usual == null || want.minSize() <= usual.minSize() || c.columns() >= (double) want.minSize() * want.minSize();
    }

    /** The room a game wants in this town (null in the wild). Null if the town isn't set up for it. */
    private AreaRequest request(Installed g, City town, Map<String, String> opts, int players) {
        int going = g.maxPlayers() > 0 ? Math.min(players, g.maxPlayers()) : players; // the rest sit it out
        return g.game().area(town, opts, testing ? 1 : going);
    }

    /** /minigames next: the next game is this one, without a game vote. */
    public void forceNext(String id) {
        forcedNext = id;
    }

    public String forcedNext() {
        return forcedNext;
    }

    // =====================================================================================
    // Choosing: the game, its options, the place
    // =====================================================================================

    private void nextGame() {
        chosen = null;
        chosenCity = null;
        options.clear();
        if (tooFew()) return;
        int count = online().size();
        if (forcedNext != null) {
            Installed g = games.get(forcedNext);
            forcedNext = null;
            String why = g == null ? "it isn't installed" : whyNot(g, count);
            if (why == null) {
                gameChosen(g, "forced-result-subtitle", 0);
                return;
            }
            m().send(all(), "game-unavailable", tag("game", g == null ? "That game" : g.name()), tag("reason", why));
        }
        List<Installed> can = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        for (Installed g : games.installed()) {
            String why = whyNot(g, count);
            if (why == null) can.add(g);
            else reasons.add(g.name() + ": " + why);
        }
        if (can.isEmpty()) {
            m().send(all(), "no-games", tag("reason", reasons.isEmpty() ? "none are installed" : String.join("; ", reasons)));
            end(null);
            return;
        }
        List<Installed> picks = draw("game", can, s().gameChoices(), Installed::id);
        if (picks.size() == 1) {
            gameChosen(picks.getFirst(), "vote-result-only", 0);
            return;
        }
        Vote.Question q = new Vote.Question("Game", picks.stream().map(this::gameChoice).toList());
        startVote(new Vote("vote", List.of(q), s().voteSeconds(), () -> {
            Vote.Result r = q.result();
            Installed g = (Installed) r.choice().value();
            String why = whyNot(g, online().size());
            if (why != null) {
                m().send(all(), "game-unavailable", tag("game", g.name()), tag("reason", why));
                nextGame();
                return;
            }
            gameChosen(g, r.random() ? "vote-result-random" : "vote-result-subtitle", r.votes());
        }), online());
    }

    /**
     * Up to {@code count} random picks, in their original order. What was played last is left out if there are
     * enough others.
     */
    private <T> List<T> draw(String question, List<T> from, int count, Function<T, Object> key) {
        List<T> pool = new ArrayList<>(from);
        Collections.shuffle(pool, ThreadLocalRandom.current());
        Object last = lastPicks.get(question);
        if (last != null && pool.size() > count) pool.removeIf(t -> last.equals(key.apply(t)));
        List<T> picks = new ArrayList<>(pool.subList(0, Math.min(count, pool.size())));
        picks.sort(java.util.Comparator.comparingInt(from::indexOf));
        return picks;
    }

    private Vote.Choice gameChoice(Installed g) {
        List<Component> lore = new ArrayList<>();
        for (String line : g.description()) lore.add(VoteMenu.line(line, NamedTextColor.GRAY));
        if (g.places().contains(GamePlace.TOWN)) {
            lore.add(VoteMenu.line(g.places().contains(GamePlace.WILD) ? "In a town or the wild" : "In a town", NamedTextColor.DARK_AQUA));
        } else if (g.places().contains(GamePlace.WILD)) {
            lore.add(VoteMenu.line("In the wild", NamedTextColor.DARK_AQUA));
        }
        return new Vote.Choice(g, g.name(), VoteMenu.heading(g.name(), NamedTextColor.GOLD), lore, g.icon(), pictures.game(g));
    }

    private void gameChosen(Installed g, String subtitleKey, int votes) {
        chosen = g;
        lastPicks.put("game", g.id());
        announce(g.name(), subtitleKey, votes);
        List<List<OptionVote>> popups = new ArrayList<>();
        try {
            Map<Integer, List<OptionVote>> byPopup = new TreeMap<>();
            for (OptionVote o : g.game().optionVotes()) {
                if (!o.choices().isEmpty()) byPopup.computeIfAbsent(o.popup(), k -> new ArrayList<>()).add(o);
            }
            // Two to a pop-up at most.
            for (List<OptionVote> l : byPopup.values()) {
                for (int i = 0; i < l.size(); i += 2) popups.add(l.subList(i, Math.min(l.size(), i + 2)));
            }
        } catch (Throwable t) {
            gameBroke(g, "it couldn't list its options", t);
            return;
        }
        pause(s().announceSeconds(), () -> askOptions(popups));
    }

    private void announce(String choice, String subtitleKey, int votes) {
        m().title(all(), "vote-result-title", subtitleKey, 3, 40, 10, tag("choice", choice), tag("votes", votes));
        m().send(all(), votes > 0 ? "vote-result-chat" : "vote-result-chat-only", tag("choice", choice), tag("votes", votes));
        for (Player p : online()) p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.0f);
    }

    private void askOptions(List<List<OptionVote>> popups) {
        if (tooFew()) return;
        if (popups.isEmpty()) {
            askPlace();
            return;
        }
        List<List<OptionVote>> rest = popups.subList(1, popups.size());
        Map<OptionVote, Vote.Question> open = new LinkedHashMap<>();
        int count = online().size();
        for (OptionVote o : popups.getFirst()) {
            List<OptionVote.Choice> can = o.choices().stream().filter(c -> count >= c.minPlayers()).toList();
            if (can.isEmpty()) can = List.of(o.choices().getFirst());
            List<OptionVote.Choice> picks = draw(chosen.id() + ":" + o.id(), can, s().optionChoices(), OptionVote.Choice::id);
            if (picks.size() == 1 || testing) {
                OptionVote.Choice only = picks.get(ThreadLocalRandom.current().nextInt(picks.size()));
                optionChosen(o, only);
                m().send(all(), "option-only", tag("option", o.title()), tag("choice", only.name()));
                continue;
            }
            open.put(o, new Vote.Question(o.title(), picks.stream().map(c -> new Vote.Choice(c, c.name(),
                    VoteMenu.heading(c.name(), NamedTextColor.GOLD),
                    c.description().stream().map(l -> VoteMenu.line(l, NamedTextColor.GRAY)).toList(),
                    c.icon() == null || !c.icon().isItem() || c.icon().isAir() ? Material.PAPER : c.icon())).toList()));
        }
        if (open.isEmpty()) {
            askOptions(rest);
            return;
        }
        startVote(new Vote("option", List.copyOf(open.values()), s().optionSeconds(), () -> {
            List<String> names = new ArrayList<>();
            open.forEach((o, q) -> {
                OptionVote.Choice c = (OptionVote.Choice) q.result().choice().value();
                optionChosen(o, c);
                names.add(c.name());
            });
            announce(String.join(" + ", names), "option-result-subtitle", 0);
            pause(s().announceSeconds(), () -> askOptions(rest));
        }), online());
    }

    private void optionChosen(OptionVote o, OptionVote.Choice c) {
        options.put(o.id(), c.id());
        lastPicks.put(chosen.id() + ":" + o.id(), c.id());
    }

    private void askPlace() {
        if (tooFew()) return;
        List<Object> can;
        try {
            can = places(chosen, options, online().size());
        } catch (Throwable t) {
            gameBroke(chosen, "it couldn't say how much room it needs", t);
            return;
        }
        if (can.isEmpty()) {
            m().send(all(), "game-unavailable", tag("game", chosen.name()), tag("reason", "there's nowhere to play it"));
            pause(s().retrySeconds(), this::nextGame);
            return;
        }
        List<Object> picks = draw("place", can, s().placeChoices(), Session::placeKey);
        if (picks.size() == 1) {
            placeChosen(picks.getFirst(), "place-result-only", 0);
            return;
        }
        Vote.Question q = new Vote.Question("Place", picks.stream().map(this::placeChoice).toList());
        startVote(new Vote("place", List.of(q), s().placeSeconds(), () -> {
            Vote.Result r = q.result();
            placeChosen(r.choice().value(), r.random() ? "vote-result-random" : "place-result-subtitle", r.votes());
        }), online());
    }

    private static Object placeKey(Object place) {
        return place instanceof City c ? c.id() : WILD;
    }

    private Vote.Choice placeChoice(Object place) {
        if (place instanceof City c) {
            return new Vote.Choice(c, c.displayName(), VoteMenu.heading(c.displayName(), NamedTextColor.AQUA),
                    where(c), c.icon(), pictures.town(c.id(), towns().stream().map(City::id).toList().indexOf(c.id())));
        }
        return new Vote.Choice(WILD, "The Wild", VoteMenu.heading("The Wild", NamedTextColor.GREEN),
                List.of(VoteMenu.line("A random spot far from any town", NamedTextColor.GRAY)), Material.GRASS_BLOCK, pictures.wild());
    }

    private List<Component> where(City c) {
        List<Component> lines = new ArrayList<>(List.of(VoteMenu.line("Play " + chosen.name() + " here", NamedTextColor.GRAY)));
        if (c.fullTown()) lines.add(VoteMenu.line("The whole town", NamedTextColor.DARK_GRAY));
        else if (c.town() != null) lines.add(VoteMenu.line("Part of " + c.town(), NamedTextColor.DARK_GRAY));
        return lines;
    }

    private void placeChosen(Object place, String subtitleKey, int votes) {
        chosenCity = place instanceof City c ? c : null;
        lastPicks.put("place", placeKey(place));
        announce(placeName(), subtitleKey, votes);
        pause(s().announceSeconds(), this::prepare);
    }

    private String placeName() {
        return chosenCity != null ? chosenCity.displayName() : "The Wild";
    }

    // =====================================================================================
    // Votes
    // =====================================================================================

    private void startVote(Vote v, List<Player> voters) {
        closeVote();
        vote = v;
        phase = Phase.VOTING;
        updateBossBar(v);
        m().title(Audience.audience(voters), v.messageKey + "-title", v.messageKey + "-subtitle", 3, 20, 5,
                tag("game", chosen == null ? "" : chosen.name()));
        for (Player p : voters) {
            v.voters.add(p.getUniqueId());
            v.bossBar.addViewer(p);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.0f);
        }
        // A moment after the title, so the pop-up doesn't hide it straight away.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (vote != v || v.closed) return;
            for (Player p : online()) if (v.voters.contains(p.getUniqueId())) openMenu(p);
        }, 10);
    }

    private void tickVote() {
        Vote v = vote;
        if (v == null) {
            nextGame();
            return;
        }
        if (!askingAgain && tooFew()) return;
        if (v.everyoneVoted() && v.secondsLeft > s().hurrySeconds()) v.secondsLeft = s().hurrySeconds();
        v.secondsLeft--;
        updateBossBar(v);
        redrawMenus();
        if (v.secondsLeft > 0 && v.secondsLeft <= 3) {
            for (Player p : online()) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.2f);
        }
        if (v.secondsLeft > 0) return;
        closeVote();
        v.whenDone.run();
    }

    private void updateBossBar(Vote v) {
        int secs = Math.max(0, v.secondsLeft);
        v.bossBar.name(m().get(v.messageKey + "-bossbar", tag("seconds", secs)));
        v.bossBar.progress(Math.clamp(secs / (float) v.totalSeconds, 0f, 1f));
        v.bossBar.color(secs <= 5 ? BossBar.Color.RED : BossBar.Color.PURPLE);
    }

    /** /minigames vote, a join during a vote, or the one automatic reopen. */
    public boolean openMenu(Player p) {
        Vote v = vote;
        if (v == null || v.closed || p.isDead() || !members.contains(p.getUniqueId())) return false;
        v.voters.add(p.getUniqueId());
        v.bossBar.addViewer(p);
        if (s().votePictures() && VoteScreen.suits(v)) {
            v.screens.add(p.getUniqueId());
            v.bossBar.removeViewer(p); // the screen has its own clock
            VoteScreen.show(p, v, menuTitle(v));
        } else {
            p.openInventory(new VoteMenu(v, p.getUniqueId(), menuTitle(v)).getInventory());
        }
        return true;
    }

    private Component menuTitle(Vote v) {
        return m().get(v.messageKey + "-menu-title", tag("game", chosen == null ? "" : chosen.name()));
    }

    /** A click in a {@link VoteScreen}. */
    void screenClicked(Player p, net.kyori.adventure.key.Key key) {
        Vote v = vote;
        if (v == null || v.closed || !v.screens.contains(p.getUniqueId())) return;
        Integer choice = VoteScreen.clicked(v, key);
        if (choice == null) return;
        if (choice >= 0) {
            castVote(p, v, 0, choice);
            return;
        }
        v.screens.remove(p.getUniqueId());
        v.bossBar.addViewer(p);
        p.closeDialog();
        menuClosed(p, v, true);
    }

    void castVote(Player p, Vote v, int question, int choice) {
        if (v != vote || v.closed || !v.voters.contains(p.getUniqueId())) return;
        Integer before = v.questions.get(question).votes.put(p.getUniqueId(), choice);
        if (before == null || before != choice) p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.3f);
        redrawMenus();
    }

    /** The menu was closed. Reopen it once if they haven't voted; after that a chat link will do. */
    void menuClosed(Player p, Vote v, boolean byPlayer) {
        if (v != vote || v.closed || !byPlayer || v.hasVoted(p.getUniqueId())) return;
        if (v.reopened.add(p.getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                // Only if nothing else has opened a screen for them in the meantime.
                InventoryType open = p.getOpenInventory().getType();
                if (p.isOnline() && vote == v && !v.closed && !v.hasVoted(p.getUniqueId())
                        && (open == InventoryType.CRAFTING || open == InventoryType.CREATIVE)) openMenu(p);
            }, 2);
        } else {
            m().send(p, "vote-reopen");
        }
    }

    private void redrawMenus() {
        if (vote == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (vote.screens.contains(p.getUniqueId())) VoteScreen.show(p, vote, menuTitle(vote));
            else if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof VoteMenu menu && menu.vote() == vote) menu.redraw();
        }
    }

    private void closeVote() {
        Vote v = vote;
        askingAgain = false;
        if (v == null) return;
        v.closed = true;
        vote = null;
        for (Player p : Bukkit.getOnlinePlayers()) {
            v.bossBar.removeViewer(p);
            if (v.screens.contains(p.getUniqueId())) p.closeDialog();
            if (VoteMenu.isOpenFor(p, v)) p.closeInventory();
        }
    }

    // =====================================================================================
    // Getting ready: find the play area, then put everyone under the rules
    // =====================================================================================

    private void prepare() {
        if (tooFew()) return;
        Installed g = chosen;
        String why = whyNot(g, online().size());
        if (why != null) {
            m().send(all(), "game-unavailable", tag("game", g.name()), tag("reason", why));
            pause(s().retrySeconds(), this::nextGame);
            return;
        }
        phase = Phase.PREPARING;
        countdown = PREPARE_LIMIT;
        int t = ++token;
        CompletableFuture<Area> found;
        asked = null;
        try {
            asked = request(g, chosenCity, options, online().size());
            if (g.places().isEmpty()) found = CompletableFuture.completedFuture(null);
            else if (chosenCity != null) found = asked == null ? CompletableFuture.failedFuture(
                    new IllegalStateException("it isn't set up for this game any more")) : finder.town(chosenCity, asked);
            else found = wild(g.game().wild(), asked, WILD_TRIES);
        } catch (Throwable ex) {
            gameBroke(g, "it couldn't say how much room it needs", ex);
            return;
        }
        found.whenComplete((area, ex) -> {
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (t != token || phase != Phase.PREPARING) return;
                if (ex != null) placeFailed(reason(ex));
                else begin(g, area);
            });
        });
    }

    private CompletableFuture<Area> wild(WildRequest want, AreaRequest room, int tries) {
        return RandomSpot.find(plugin, s().randomLocation(), want, room.size(), plugin.regions()).thenCompose(spot -> {
            if (spot == null) return CompletableFuture.failedFuture(new IllegalStateException("no safe spot was found in the wild"));
            return finder.wild(spot, room);
        }).handle((area, ex) -> {
            if (ex == null) return CompletableFuture.completedFuture(area);
            if (tries <= 1 || !plugin.isEnabled()) return CompletableFuture.<Area>failedFuture(ex);
            CompletableFuture<Area> again = new CompletableFuture<>();
            Bukkit.getScheduler().runTask(plugin, () -> wild(want, room, tries - 1).whenComplete((a, e) -> {
                if (e != null) again.completeExceptionally(e);
                else again.complete(a);
            }));
            return again;
        }).thenCompose(f -> f);
    }

    private static String reason(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    /** No play area. A town like that isn't offered for this game again until it's redrawn or the server restarts. */
    private void placeFailed(String why) {
        token++;
        plugin.getLogger().warning("No play area for " + chosen.name() + " in " + placeName() + ": " + why);
        m().send(all(), "place-failed", tag("place", placeName()), tag("reason", why));
        if (testing) {
            end(null);
            return;
        }
        if (chosenCity != null) badPlaces.put(chosen.id() + "|" + chosenCity.id(), new Bad(asked, chosenCity.version()));
        else countFailure(chosen, "no play area in the wild (" + why + ")");
        pause(s().retrySeconds(), this::nextGame);
    }

    private void begin(Installed g, Area area) {
        List<Player> going = new ArrayList<>();
        for (Player p : online()) {
            if (p.isDead()) p.spigot().respawn();
            if (!p.isDead()) going.add(p);
        }
        if (g.maxPlayers() > 0 && going.size() > g.maxPlayers()) {
            Collections.shuffle(going, ThreadLocalRandom.current());
            for (Player out : going.subList(g.maxPlayers(), going.size())) {
                m().send(out, "sitting-out", tag("game", g.name()), tag("max", g.maxPlayers()));
            }
            going = new ArrayList<>(going.subList(0, g.maxPlayers()));
        }
        if (chosenCity != null && area != null) chosenCity.center(area.center());
        GamePlace place = chosenCity != null ? GamePlace.TOWN : GamePlace.WILD;
        ActiveMatch m = new ActiveMatch(this, plugin, rules, g, area, chosenCity, place, options, testing);
        boolean build, edge;
        try {
            build = g.game().buildInWild();
            edge = place == GamePlace.WILD && asked.keepInside();
        } catch (Throwable t) {
            gameBroke(g, "it couldn't say which rules it wants", t);
            return;
        }
        rules.begin(new RuleSet(m, g.game(), area, place == GamePlace.TOWN, edge, build));
        match = m;
        launched = false;
        emptySeconds = 0;
        phase = Phase.PLAYING;
        List<Player> in = new ArrayList<>();
        for (Player p : going) {
            Location hub = s().hub();
            if (!rules.enter(p, hub != null ? hub : homes.getOrDefault(p.getUniqueId(), p.getLocation()))) {
                m().send(p, "save-failed");
                continue;
            }
            in.add(p);
            if (area != null) rules.teleport(p, area.faceMiddle(area.center()));
            rules.showEdge(p);
        }
        m.roster(in);
        chosen = null;
        chosenCity = null;
        plugin.getLogger().info("Starting " + m.gameId() + " with " + in.size() + " player(s) in " + m.placeName()
                + (m.options.isEmpty() ? "" : " " + m.options) + (testing ? " (test)" : "") + ".");
        // A second to arrive before the game takes over.
        Bukkit.getScheduler().runTaskLater(plugin, () -> launch(m), 20);
    }

    private void launch(ActiveMatch m) {
        if (m != match || !m.active) return;
        if (m.onlinePlayers().size() < (testing ? 1 : m.game.minPlayers())) {
            close(m);
            m().send(all(), "not-enough-to-start", tag("game", m.game.name()));
            again(s().retrySeconds());
            return;
        }
        launched = true;
        try {
            m.game.game().start(m);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, m.game.name() + " (from " + m.game.plugin().getName() + ") failed to start", t);
            broke(m, "it failed to start");
        }
    }

    // =====================================================================================
    // While a match is on
    // =====================================================================================

    private void tickPlaying() {
        ActiveMatch m = match;
        if (m == null) {
            pause(s().retrySeconds(), this::nextGame);
            return;
        }
        if (!m.active) return; // over, cleaned up next tick
        if (!m.game.plugin().isEnabled() || games.get(m.gameId()) != m.game) {
            broke(m, "its plugin was switched off");
            return;
        }
        long seconds = (System.currentTimeMillis() - m.startedAt) / 1000;
        if (launched && !m.started && seconds > s().startTimeoutSeconds()) {
            broke(m, "it never got going");
            return;
        }
        int max = s().maxMatchMinutes();
        try {
            if (m.game.game().maxMinutes() > 0) max = m.game.game().maxMinutes();
        } catch (Throwable ignored) {
            // The minigames hub's own limit then
        }
        if (max > 0 && seconds > max * 60L) {
            broke(m, "it was still going after " + max + " minutes");
            return;
        }
        emptySeconds = m.onlinePlayers().isEmpty() && m.away.isEmpty() ? emptySeconds + 1 : 0;
        if (emptySeconds > 0) {
            // Offline players the game keeps a place for, like when the internet goes out: that's nobody's fault.
            boolean mayReturn = m.players.stream().anyMatch(rules::playing);
            if (mayReturn && emptySeconds > EVERYONE_GONE_SECONDS) {
                stopMatch("everyone lost their connection");
                return;
            }
            if (!mayReturn && emptySeconds > 15) {
                broke(m, "it didn't end after everyone left");
                return;
            }
        }
        for (Player p : online()) {
            if (!rules.playing(p.getUniqueId())) m().actionBar(p, "playing-actionbar", tag("game", m.game.name()));
        }
    }

    void onStarted(ActiveMatch m) {
        if (m != match || !m.active || m.started) return;
        m.started = true;
        rules.live();
    }

    void onDeath(ActiveMatch m, UUID victim, UUID killer) {
        if (m != match || !m.active || victim == null || !m.players.contains(victim)) return;
        m.deaths.merge(victim, 1, Integer::sum);
        if (killer != null && !killer.equals(victim) && m.players.contains(killer)) m.kills.merge(killer, 1, Integer::sum);
    }

    void onRelease(ActiveMatch m, UUID id) {
        if (m != match || !m.active) return;
        stopWaiting(m, id);
        rules.release(id);
    }

    private static void stopWaiting(ActiveMatch m, UUID id) {
        var timer = m.away.remove(id);
        if (timer != null) timer.cancel();
    }

    /** Someone is out for good: the game hears it, one death is counted, and they get their things back. */
    private void leaveMatch(ActiveMatch m, UUID id, LeaveReason reason) {
        stopWaiting(m, id);
        if (!launched) {
            rules.release(id, reason != LeaveReason.DISCONNECTED);
            m.players = m.players.stream().filter(p -> !p.equals(id)).toList();
            return;
        }
        m.held = new ArrayList<>();
        Throwable error = null;
        boolean stillIn = true;
        try {
            stillIn = m.game.game().playerLeft(m, id, reason);
        } catch (Throwable t) {
            error = t;
        }
        List<Runnable> held = m.held;
        m.held = null;
        if (stillIn) onDeath(m, id, null);
        rules.release(id, reason != LeaveReason.DISCONNECTED);
        if (error != null) {
            plugin.getLogger().log(Level.SEVERE, m.game.name() + " failed when a player left", error);
            broke(m, "it couldn't handle a player leaving");
            return;
        }
        held.forEach(Runnable::run);
    }

    public void onQuit(Player p) {
        dropVoter(p);
        ActiveMatch m = match;
        UUID id = p.getUniqueId();
        if (m == null || !m.active || !rules.playing(id)) return;
        int grace = 0;
        try {
            grace = launched ? m.game.game().rejoinSeconds() : 0;
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, m.game.name() + " failed in rejoinSeconds", t);
        }
        if (grace == 0) {
            leaveMatch(m, id, LeaveReason.DISCONNECTED);
        } else if (grace > 0) {
            m.away.put(id, Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (m == match && m.active) leaveMatch(m, id, LeaveReason.DISCONNECTED);
            }, grace * 20L));
        }
    }

    public void onJoin(Player p) {
        UUID id = p.getUniqueId();
        ActiveMatch m = match;
        if (m != null && m.active && rules.playing(id)) {
            stopWaiting(m, id);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (m != match || !m.active || !p.isOnline() || !rules.playing(id)) return;
                rules.showEdge(p);
                try {
                    m.game.game().playerBack(m, p);
                } catch (Throwable t) {
                    plugin.getLogger().log(Level.SEVERE, m.game.name() + " failed when a player came back", t);
                    broke(m, "it couldn't handle a player coming back");
                }
            });
            return;
        }
        if (!active() || testing) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || !active()) return;
            if (!members.contains(id)) m().send(p, "session-running");
            else if (vote != null && !askingAgain) openMenu(p);
        }, 40);
    }

    // =====================================================================================
    // How a match ends
    // =====================================================================================

    void onEnd(ActiveMatch m, List<UUID> winners) {
        if (m != match || !m.active) return;
        m.active = false;
        rules.over();
        // Next tick: the game may be in the middle of a death event right now.
        later(() -> finished(m, winners.stream().filter(m.players::contains).distinct().toList()));
    }

    void onAbort(ActiveMatch m, String reason) {
        if (m != match || !m.active) return;
        m.active = false;
        rules.over();
        plugin.getLogger().warning(m.game.name() + " (from " + m.game.plugin().getName() + ") gave up: " + reason);
        later(() -> cancelled(m, reason, true));
    }

    private void later(Runnable r) {
        if (plugin.isEnabled() && !Bukkit.isStopping()) Bukkit.getScheduler().runTask(plugin, r);
        else r.run();
    }

    /** The hub's side of things: a match that threw, hung or lost its plugin. */
    private void broke(ActiveMatch m, String reason) {
        if (m != match || !m.active) return;
        m.active = false;
        rules.over();
        plugin.getLogger().warning(m.game.name() + " (from " + m.game.plugin().getName() + ") was stopped: " + reason);
        stopGame(m);
        later(() -> cancelled(m, reason, true));
    }

    private void stopGame(ActiveMatch m) {
        if (!launched) return;
        try {
            m.game.game().stop(m);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, m.game.name() + " failed while stopping", t);
        }
    }

    /** /minigames skip, stop, or the server stopping: nothing is recorded and it isn't the game's fault. */
    private void stopMatch(String reason) {
        ActiveMatch m = match;
        if (m == null) return;
        boolean wasActive = m.active;
        m.active = false;
        rules.over();
        if (wasActive) stopGame(m);
        cancelled(m, reason, false);
    }

    /** Everyone out and restored, the world back as it was, the rules off. Whatever happened, this always runs. */
    private void close(ActiveMatch m) {
        m.active = false;
        m.away.values().forEach(t -> t.cancel());
        m.away.clear();
        match = null;
        try {
            rules.end();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Cleaning up after " + m.game.name() + " failed", t);
        }
    }

    private void cancelled(ActiveMatch m, String reason, boolean itsFault) {
        if (m != match) return;
        close(m);
        m().send(all(), "match-aborted", tag("game", m.game.name()), tag("reason", reason));
        if (itsFault && !testing) countFailure(m.game, reason);
        again(s().retrySeconds());
    }

    private void countFailure(Installed g, String reason) {
        if (!games.failed(g.id(), reason)) return;
        plugin.getLogger().warning(g.name() + " failed twice in a row and is now switched off. Turn it back on with /minigames games.");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("minigames.admin")) m().send(p, "game-switched-off", tag("game", g.name()), tag("reason", reason));
        }
    }

    /** The game threw before there was a match. */
    private void gameBroke(Installed g, String what, Throwable t) {
        plugin.getLogger().log(Level.SEVERE, g.name() + " (from " + g.plugin().getName() + "): " + what, t);
        m().send(all(), "game-unavailable", tag("game", g.name()), tag("reason", what));
        if (!testing) countFailure(g, what);
        again(s().retrySeconds());
    }

    private void again(int seconds) {
        if (testing) end("test-over");
        else pause(seconds, this::nextGame);
    }

    private void finished(ActiveMatch m, List<UUID> won) {
        if (m != match) return;
        close(m);
        games.worked(m.gameId());
        plugin.getLogger().info(m.gameId() + " ended. Winners: " + won.stream().map(m.names::get).toList());
        String names = String.join(", ", won.stream().map(m.names::get).toList());
        if (testing) {
            m().send(all(), "test-result", tag("game", m.game.name()), tag("winners", won.isEmpty() ? "nobody" : names));
            end("test-over");
            return;
        }
        stats.record(new StatsStore.GameResult(m.gameId(), System.currentTimeMillis(), m.players, won,
                Map.copyOf(m.kills), Map.copyOf(m.deaths)), m.names);
        int played = stats.gamesPlayed(), total = s().gamesPerRound();
        Set<Player> who = new LinkedHashSet<>(online());
        for (UUID id : m.players) if (Bukkit.getPlayer(id) != null) who.add(Bukkit.getPlayer(id));
        Audience audience = Audience.audience(who);
        m().send(audience, won.isEmpty() ? "match-result-none" : "match-result", tag("number", played), tag("total", total),
                tag("game", m.game.name()), tag("winners", names));
        sendStandings(audience, STANDINGS_SHOWN);
        if (played < total) {
            pause(s().resultSeconds(), () -> askAgain(m));
        } else {
            pause(s().resultSeconds(), () -> {
                Finale.run(plugin, online());
                m().send(all(), "round-new", tag("round", stats.round()));
                pause(s().finaleSeconds(), () -> askAgain(m));
            });
        }
    }

    // =====================================================================================
    // Play again?
    // =====================================================================================

    private void askAgain(ActiveMatch m) {
        Vote.Question q = new Vote.Question("Play again?", List.of(
                new Vote.Choice(true, "Play again", VoteMenu.heading("Play again", NamedTextColor.GREEN),
                        List.of(VoteMenu.line("Vote on the next game", NamedTextColor.GRAY)), Material.LIME_CONCRETE),
                new Vote.Choice(false, "Leave", VoteMenu.heading("Leave", NamedTextColor.RED),
                        List.of(VoteMenu.line("Thanks for playing!", NamedTextColor.GRAY)), Material.RED_CONCRETE)));
        // Whoever joined during the match has already said yes.
        for (Player p : online()) if (!m.players.contains(p.getUniqueId())) q.votes.put(p.getUniqueId(), 0);
        startVote(new Vote("again", List.of(q), s().againSeconds(), () -> {
            for (UUID id : List.copyOf(members)) {
                if (Objects.equals(q.votes.get(id), 0)) continue;
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    m().send(p, "left");
                    forget(p);
                } else {
                    members.remove(id);
                    homes.remove(id);
                }
            }
            if (online().size() < fewest()) end("session-over");
            else nextGame();
        }), online());
        askingAgain = true;
        for (Player p : outsiders()) m().send(p, "again-join", tag("seconds", s().againSeconds()));
    }

    // =====================================================================================
    // Admin
    // =====================================================================================

    /** /minigames skip. */
    public boolean skip() {
        if (match != null) {
            stopMatch("an admin skipped it");
            return true;
        }
        if (phase != Phase.VOTING && phase != Phase.PAUSE && phase != Phase.PREPARING) return false;
        closeVote();
        finder.cancel();
        token++;
        again(1);
        return true;
    }

    /** /minigames test: one player, all shared rules on, nothing recorded. Null if it's starting, else why not. */
    public String test(Player p, String gameId, String placeId) {
        if (active()) return "Something is already running. /minigames stop first.";
        Installed g = games.get(gameId);
        if (g == null) return "No game with id '" + gameId + "'. See /minigames games.";
        testing = true;
        String why = games.isOff(g.id()) ? null : whyNot(g, 1);
        List<Object> can = why == null && !g.places().isEmpty() ? places(g, Map.of(), 1) : List.of();
        Object place = null;
        for (Object o : can) if (placeId == null || (o instanceof City c ? c.id() : "wild").equalsIgnoreCase(placeId)) place = o;
        if (why == null && place == null && !g.places().isEmpty()) {
            why = placeId == null ? "there's nowhere to play it" : "it can't be played in '" + placeId + "'";
        }
        if (why != null) {
            testing = false;
            return g.name() + ": " + why + ".";
        }
        add(p);
        chosen = g;
        Object where = place;
        List<List<OptionVote>> popups = new ArrayList<>();
        try {
            for (OptionVote o : g.game().optionVotes()) if (!o.choices().isEmpty()) popups.add(List.of(o));
        } catch (Throwable t) {
            end(null);
            plugin.getLogger().log(Level.SEVERE, g.name() + " couldn't list its options", t);
            return g.name() + " couldn't list its options. See the console.";
        }
        m().send(p, "test-started", tag("game", g.name()));
        for (List<OptionVote> popup : popups) {
            OptionVote o = popup.getFirst();
            OptionVote.Choice c = o.choices().get(ThreadLocalRandom.current().nextInt(o.choices().size()));
            optionChosen(o, c);
            m().send(p, "option-only", tag("option", o.title()), tag("choice", c.name()));
        }
        chosenCity = where instanceof City c ? c : null;
        prepare();
        return null;
    }

    // =====================================================================================
    // Standings and status
    // =====================================================================================

    public void sendStandings(Audience to, int limit) {
        List<StatsStore.Line> lines = stats.standings();
        if (lines.isEmpty()) {
            m().send(to, "standings-empty", tag("round", stats.round()));
            return;
        }
        m().send(to, "standings-header", tag("round", stats.round()), tag("played", stats.gamesPlayed()),
                tag("total", s().gamesPerRound()));
        int rank = 0;
        for (StatsStore.Line l : lines) {
            if (++rank > limit) break;
            to.sendMessage(m().get("standings-line", tag("rank", rank), tag("player", l.name()), tag("wins", l.wins()),
                    tag("kills", l.kills()), tag("deaths", l.deaths())));
        }
    }

    /** /minigames round end. False while a match is on or about to start. */
    public boolean endRound() {
        if (match != null || phase == Phase.PREPARING) return false;
        Finale.run(plugin, online());
        return true;
    }

    public List<Component> status() {
        List<Component> out = new ArrayList<>();
        out.add(line("Now", testing ? "testing a game" : phase.name().toLowerCase(Locale.ROOT)));
        out.add(line("In the session", online().size() + " (" + String.join(", ", online().stream().map(Player::getName).toList()) + ")"));
        out.add(line("Round " + stats.round(), stats.gamesPlayed() + "/" + s().gamesPerRound() + " games played"));
        if (match != null) {
            long mins = (System.currentTimeMillis() - match.startedAt) / 60_000;
            out.add(line("Playing", match.game.name() + " in " + match.placeName() + " with " + match.onlinePlayers().size()
                    + " player(s), " + mins + " min"));
        } else if (chosen != null) {
            out.add(line("Next", chosen.name()));
        }
        if (forcedNext != null) out.add(line("Next game picked by an admin", forcedNext));
        return out;
    }

    private static Component line(String key, String value) {
        return Component.text(key + ": ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE));
    }
}
