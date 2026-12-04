package com.pintland.gamenight.session;

import com.pintland.gamenight.GameNightPlugin;
import com.pintland.gamenight.api.GameNightGame;
import com.pintland.gamenight.config.Messages;
import com.pintland.gamenight.config.Settings;
import com.pintland.gamenight.stats.StatsStore;
import com.pintland.gamenight.world.City;
import com.pintland.gamenight.world.RandomSpot;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.regex.Pattern;

import static com.pintland.gamenight.config.Messages.tag;

/**
 * The Game Night loop. Everything runs on the main thread, driven by a once-a-second tick plus events:
 *
 * <pre>
 * IDLE -(/gn start)-> WAITING -(enough players)-> GAME_VOTE -> STARTING [-> CITY_VOTE -> STARTING]
 *      -> (random spot + teleport) -> PLAYING -(game reports end/abort)-> INTERMISSION
 *      -> [FINALE every N games] -> WAITING -> ...
 * </pre>
 */
public final class Session {

    public enum Phase { IDLE, WAITING, GAME_VOTE, CITY_VOTE, STARTING, PLAYING, INTERMISSION, FINALE }

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int ABORT_BREAK_SECONDS = 5;
    private static final int STANDINGS_SHOWN = 5;

    private final GameNightPlugin plugin;
    private final StatsStore stats;
    private final Set<UUID> queue = new LinkedHashSet<>();

    private Phase phase = Phase.IDLE;
    private int countdown;
    private Vote vote;
    private GameNightGame chosen;
    private City chosenCity;
    private boolean launching;
    private int launchToken;
    private boolean finaleNext;
    private String forcedNext;
    private String lastGameId;
    private ActiveMatch match;
    private final Map<UUID, Location> returnSpots = new HashMap<>();
    private final Map<UUID, Location> pendingReturns = new HashMap<>();

    public Session(GameNightPlugin plugin, StatsStore stats) {
        this.plugin = plugin;
        this.stats = stats;
    }

    private Settings s() {
        return plugin.settings();
    }

    private Messages m() {
        return plugin.settings().messages();
    }

    public Phase phase() {
        return phase;
    }

    public boolean active() {
        return phase != Phase.IDLE;
    }

    public boolean queued(UUID id) {
        return queue.contains(id);
    }

    public String currentGameName() {
        return match != null ? match.gameName : chosen != null ? name(chosen) : null;
    }

    // =====================================================================================
    // Queue
    // =====================================================================================

    public List<Player> onlineQueue() {
        List<Player> list = new ArrayList<>();
        for (UUID id : queue) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    private Audience queueAudience() {
        return Audience.audience(onlineQueue());
    }

    /** The queue plus anyone in the current match (who may have left the queue mid-game). */
    private Audience everyone() {
        Set<Player> set = new LinkedHashSet<>(onlineQueue());
        if (match != null) set.addAll(match.onlinePlayers());
        return Audience.audience(set);
    }

    public void join(Player p) {
        if (!queue.add(p.getUniqueId())) {
            m().send(p, "already-joined");
            return;
        }
        int count = onlineQueue().size();
        m().send(p, "joined", tag("count", count));
        for (Player other : onlineQueue()) {
            if (!other.equals(p)) m().send(other, "joined-broadcast", tag("player", p.getName()), tag("count", count));
        }
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.6f);
        if (vote != null && !vote.closed) {
            vote.voters.add(p.getUniqueId());
            vote.bossBar.addViewer(p);
            openMenu(p);
        }
    }

    public void leave(Player p) {
        UUID id = p.getUniqueId();
        if (!queue.remove(id)) {
            m().send(p, "not-joined");
            return;
        }
        m().send(p, "left");
        dropVoter(p);
    }

    public void onQuit(Player p) {
        dropVoter(p);
    }

    private void dropVoter(Player p) {
        if (vote == null) return;
        vote.voters.remove(p.getUniqueId());
        vote.votes.remove(p.getUniqueId());
        vote.bossBar.removeViewer(p);
        if (VoteMenu.isOpenFor(p, vote)) p.closeInventory();
        redrawMenus();
    }

    public void onJoin(Player p) {
        Location back = pendingReturns.remove(p.getUniqueId());
        if (back != null) {
            // After the game has restored them (games do that on join too).
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && !p.isDead()) p.teleportAsync(back, PlayerTeleportEvent.TeleportCause.PLUGIN);
                else if (p.isOnline()) pendingReturns.put(p.getUniqueId(), back);
            }, 20);
        }
        if (!active()) return;
        if (queue.contains(p.getUniqueId()) && vote != null && !vote.closed) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && vote != null && !vote.closed && queue.contains(p.getUniqueId())) {
                    vote.voters.add(p.getUniqueId());
                    vote.bossBar.addViewer(p);
                    openMenu(p);
                }
            }, 40);
        } else if (!queue.contains(p.getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && active()) m().send(p, "session-started");
            }, 40);
        }
    }

    public void onRespawn(Player p) {
        Location back = pendingReturns.remove(p.getUniqueId());
        if (back == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !p.isDead()) p.teleportAsync(back, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }, 10);
    }

    // =====================================================================================
    // Session start / stop
    // =====================================================================================

    public void start(CommandSender sender) {
        if (active()) {
            sender.sendMessage(Component.text("Game Night is already running.", NamedTextColor.RED));
            return;
        }
        phase = Phase.WAITING;
        Bukkit.getServer().sendMessage(m().get("prefix").append(m().get("session-started")));
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.2f);
        tick();
    }

    public void stop(CommandSender sender) {
        if (!active()) {
            sender.sendMessage(Component.text("Game Night isn't running.", NamedTextColor.RED));
            return;
        }
        if (match != null) stopMatch("Game Night was stopped", false);
        shutdown(true);
    }

    /** Ends the session. Doesn't touch a running match (call stopMatch first). */
    public void shutdown(boolean announce) {
        if (announce) m().send(everyone(), "session-stopped");
        closeVote();
        returnIfLaunching();
        launchToken++;
        launching = false;
        chosen = null;
        chosenCity = null;
        finaleNext = false;
        phase = Phase.IDLE;
        queue.clear();
    }

    /** Plugin disable: stop a running match (if its game is still enabled) and close everything. */
    public void disable() {
        if (match != null) {
            ActiveMatch m = match;
            m.active = false;
            match = null;
            try {
                m.game.stop(m);
            } catch (Throwable t) {
                plugin.getLogger().log(Level.WARNING, "Error stopping " + m.gameId, t);
            }
        }
        shutdown(false);
    }

    // =====================================================================================
    // Tick (once a second)
    // =====================================================================================

    public void tick() {
        switch (phase) {
            case IDLE -> {}
            case WAITING -> tickWaiting();
            case GAME_VOTE, CITY_VOTE -> tickVote();
            case STARTING -> tickStarting();
            case PLAYING -> tickPlaying();
            case INTERMISSION -> {
                if (--countdown > 0) return;
                if (finaleNext) {
                    finaleNext = false;
                    startFinale();
                } else {
                    phase = Phase.WAITING;
                    tickWaiting();
                }
            }
            case FINALE -> {
                if (--countdown > 0) return;
                m().send(everyone(), "round-new", tag("round", stats.round()));
                phase = Phase.WAITING;
                tickWaiting();
            }
        }
    }

    private void tickWaiting() {
        List<Player> online = onlineQueue();
        if (online.size() < s().minPlayers()) {
            m().actionBar(queueAudience(), "waiting-actionbar", tag("count", online.size()), tag("min", s().minPlayers()));
            return;
        }
        openGameVote(online);
    }

    private void tickVote() {
        Vote v = vote;
        if (v == null) {
            phase = Phase.WAITING;
            return;
        }
        if (v.everyoneVoted() && v.secondsLeft > s().hurrySeconds()) v.secondsLeft = s().hurrySeconds();
        v.secondsLeft--;
        updateBossBar(v);
        redrawMenus();
        if (v.secondsLeft > 0 && v.secondsLeft <= 3) {
            for (Player p : onlineQueue()) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.2f);
        }
        if (v.secondsLeft <= 0) resolveVote();
    }

    private void tickStarting() {
        if (launching) return;
        if (--countdown > 0) {
            if (chosen != null && !(chosen.needsCity() && chosenCity == null)) {
                m().actionBar(queueAudience(), "game-start-actionbar", tag("game", name(chosen)), tag("seconds", countdown));
            }
            return;
        }
        if (chosen == null) {
            phase = Phase.WAITING;
            return;
        }
        if (chosen.needsCity() && chosenCity == null) openCityVote();
        else launch();
    }

    private void tickPlaying() {
        ActiveMatch m = match;
        if (m == null) {
            intermission(ABORT_BREAK_SECONDS, false);
            return;
        }
        if (!registered(m.game)) {
            onAbort(m, "its plugin was disabled");
            return;
        }
        int max = s().maxMatchMinutes();
        if (max > 0 && System.currentTimeMillis() - m.startedAt > max * 60_000L) {
            stopMatch("it ran longer than " + max + " minutes", true);
            return;
        }
        for (Player p : onlineQueue()) {
            if (!m.players.contains(p.getUniqueId())) m().actionBar(p, "playing-actionbar", tag("game", m.gameName));
        }
    }

    // =====================================================================================
    // Games
    // =====================================================================================

    /** Every registered game with a valid id, one per id. */
    public List<GameNightGame> games() {
        Map<String, GameNightGame> byId = new LinkedHashMap<>();
        for (RegisteredServiceProvider<GameNightGame> r : Bukkit.getServicesManager().getRegistrations(GameNightGame.class)) {
            GameNightGame g = r.getProvider();
            String id = id(g);
            if (id != null) byId.putIfAbsent(id, g);
        }
        return new ArrayList<>(byId.values());
    }

    public GameNightGame game(String id) {
        for (GameNightGame g : games()) if (id.equalsIgnoreCase(id(g))) return g;
        return null;
    }

    private boolean registered(GameNightGame g) {
        for (RegisteredServiceProvider<GameNightGame> r : Bukkit.getServicesManager().getRegistrations(GameNightGame.class)) {
            if (r.getProvider() == g) return true;
        }
        return false;
    }

    public static String id(GameNightGame g) {
        try {
            String id = g.id();
            return id != null && ID.matcher(id).matches() ? id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static String name(GameNightGame g) {
        try {
            String n = g.displayName();
            return n == null || n.isBlank() ? id(g) : n;
        } catch (Throwable t) {
            return id(g);
        }
    }

    /** Null if the game can be offered to this many players, else why not. */
    public String whyNot(GameNightGame g, int players) {
        String id = id(g);
        if (id == null) return "invalid id";
        if (s().disabledGames().contains(id)) return "disabled in config";
        try {
            String busy = g.unavailableReason();
            if (busy != null) return busy;
            if (players < Math.max(1, g.minPlayers())) return "needs " + g.minPlayers() + "+ players";
            if (g.maxPlayers() > 0 && players > g.maxPlayers()) return "takes at most " + g.maxPlayers() + " players";
            if (g.needsCity() && cities().isEmpty()) return "no cities set up";
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Game " + id + " threw while checking availability", t);
            return "error";
        }
        return null;
    }

    /** Configured cities whose WorldGuard region exists. */
    public List<City> cities() {
        List<City> list = new ArrayList<>();
        for (Settings.CityConfig c : s().cities()) {
            City city = City.resolve(c, plugin.regions());
            if (city != null) list.add(city);
        }
        return list;
    }

    /** /gn next: the next game is this one, without a game vote. */
    public void forceNext(String id) {
        forcedNext = id;
    }

    public String forcedNext() {
        return forcedNext;
    }

    // =====================================================================================
    // Votes
    // =====================================================================================

    private void openGameVote(List<Player> voters) {
        int count = voters.size();
        if (forcedNext != null) {
            GameNightGame g = game(forcedNext);
            forcedNext = null;
            String why = g == null ? "it isn't installed" : whyNot(g, count);
            if (why == null) {
                chooseGame(g, "forced-result-subtitle", 0);
                return;
            }
            m().send(queueAudience(), "game-unavailable", tag("game", g == null ? "That game" : name(g)), tag("reason", why));
        }
        List<GameNightGame> eligible = new ArrayList<>();
        String reason = "no games installed";
        for (GameNightGame g : games()) {
            String why = whyNot(g, count);
            if (why == null) eligible.add(g);
            else reason = name(g) + ": " + why;
        }
        if (eligible.isEmpty()) {
            m().actionBar(queueAudience(), "no-games-actionbar", tag("reason", reason));
            return;
        }
        Collections.shuffle(eligible, ThreadLocalRandom.current());
        if (s().avoidRepeat() && lastGameId != null && eligible.size() > s().voteChoices()) {
            eligible.removeIf(g -> lastGameId.equals(id(g)));
        }
        List<GameNightGame> picks = eligible.subList(0, Math.min(s().voteChoices(), eligible.size()));
        if (picks.size() == 1 && s().skipIfOneChoice()) {
            chooseGame(picks.get(0), "vote-result-only", 0);
            return;
        }
        List<Vote.Option> options = new ArrayList<>();
        for (GameNightGame g : picks) options.add(gameOption(g));
        startVote(Vote.Kind.GAME, options, s().voteSeconds(), voters);
    }

    private Vote.Option gameOption(GameNightGame g) {
        List<Component> lore = new ArrayList<>();
        try {
            for (String line : g.description()) lore.add(VoteMenu.line(line, NamedTextColor.GRAY));
            lore.add(Component.empty());
            String players = g.maxPlayers() > 0 ? g.minPlayers() + "-" + g.maxPlayers() : g.minPlayers() + "+";
            lore.add(VoteMenu.line("Players: ", NamedTextColor.DARK_GRAY).append(VoteMenu.line(players, NamedTextColor.WHITE)));
            if (g.needsRandomLocation()) lore.add(VoteMenu.line("Starts at a random spot in the wild", NamedTextColor.DARK_AQUA));
            if (g.needsCity()) lore.add(VoteMenu.line("You'll also vote on a city", NamedTextColor.DARK_AQUA));
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Game " + id(g) + " threw while building its menu entry", t);
        }
        org.bukkit.Material icon;
        try {
            icon = g.icon() != null && g.icon().isItem() && !g.icon().isAir() ? g.icon() : org.bukkit.Material.PAPER;
        } catch (Throwable t) {
            icon = org.bukkit.Material.PAPER;
        }
        Component name = Component.text(name(g), NamedTextColor.GOLD).decorate(TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false);
        return new Vote.Option(g, name, lore, icon);
    }

    private void openCityVote() {
        List<City> all = cities();
        Collections.shuffle(all, ThreadLocalRandom.current());
        if (all.isEmpty()) {
            m().send(queueAudience(), "game-unavailable", tag("game", name(chosen)), tag("reason", "no cities set up"));
            chosen = null;
            phase = Phase.WAITING;
            return;
        }
        List<City> picks = all.subList(0, Math.min(s().cityChoices(), all.size()));
        if (picks.size() == 1) {
            chooseCity(picks.get(0), 0, false);
            return;
        }
        List<Vote.Option> options = new ArrayList<>();
        for (City c : picks) {
            List<Component> lore = List.of(
                    VoteMenu.line("Play " + name(chosen) + " here", NamedTextColor.GRAY),
                    VoteMenu.line((int) c.bounds().getWidthX() + " x " + (int) c.bounds().getWidthZ() + " blocks",
                            NamedTextColor.DARK_GRAY));
            Component name = Component.text(c.displayName(), NamedTextColor.AQUA).decorate(TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false);
            options.add(new Vote.Option(c, name, lore, c.icon()));
        }
        startVote(Vote.Kind.CITY, options, s().citySeconds(), onlineQueue());
    }

    private void startVote(Vote.Kind kind, List<Vote.Option> options, int seconds, List<Player> voters) {
        closeVote();
        BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.NOTCHED_10);
        Vote v = new Vote(kind, options, seconds, bar);
        vote = v;
        phase = kind == Vote.Kind.GAME ? Phase.GAME_VOTE : Phase.CITY_VOTE;
        updateBossBar(v);
        Audience all = Audience.audience(voters);
        m().title(all, "vote-title", kind == Vote.Kind.GAME ? "vote-subtitle" : "city-vote-subtitle", 5, 30, 10);
        for (Player p : voters) {
            v.voters.add(p.getUniqueId());
            bar.addViewer(p);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.0f);
        }
        // A moment after the title, so the menu doesn't hide it straight away.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (vote != v || v.closed) return;
            for (Player p : onlineQueue()) if (v.voters.contains(p.getUniqueId())) openMenu(p);
        }, 15);
    }

    private void updateBossBar(Vote v) {
        int secs = Math.max(0, v.secondsLeft);
        v.bossBar.name(m().get(v.kind == Vote.Kind.GAME ? "vote-bossbar" : "city-bossbar", tag("seconds", secs)));
        v.bossBar.progress(Math.max(0f, Math.min(1f, secs / (float) v.totalSeconds)));
        v.bossBar.color(secs <= 5 ? BossBar.Color.RED : BossBar.Color.PURPLE);
    }

    /** /gn vote, a join during a vote, or the one automatic reopen. */
    public boolean openMenu(Player p) {
        Vote v = vote;
        if (v == null || v.closed || !queue.contains(p.getUniqueId())) return false;
        if (p.isDead()) return false;
        v.voters.add(p.getUniqueId());
        v.bossBar.addViewer(p);
        p.openInventory(new VoteMenu(v, p.getUniqueId(), m()).getInventory());
        return true;
    }

    public void castVote(Player p, VoteMenu menu, int option) {
        Vote v = menu.vote();
        if (v != vote || v.closed || option < 0 || option >= v.options.size()) return;
        if (!queue.contains(p.getUniqueId())) {
            p.closeInventory();
            return;
        }
        Integer before = v.votes.put(p.getUniqueId(), option);
        if (before == null || before != option) {
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.3f);
            m().send(p, "vote-cast", tag("choice", plainName(v.options.get(option))));
        }
        redrawMenus();
    }

    /** The menu was closed. Reopen it once if they haven't voted, after that just remind them. */
    public void menuClosed(Player p, VoteMenu menu, boolean byPlayer) {
        Vote v = menu.vote();
        if (v != vote || v.closed || !byPlayer) return;
        if (v.votes.containsKey(p.getUniqueId())) return;
        if (v.reopened.add(p.getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                // Only if nothing else has opened a screen for them in the meantime.
                if (p.isOnline() && vote == v && !v.closed && !v.votes.containsKey(p.getUniqueId())
                        && p.getOpenInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
                    openMenu(p);
                }
            }, 2);
        } else {
            m().send(p, "vote-reopen");
        }
    }

    private void redrawMenus() {
        Vote v = vote;
        if (v == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof VoteMenu menu && menu.vote() == v) {
                menu.redraw();
            }
        }
    }

    private void closeVote() {
        Vote v = vote;
        if (v == null) return;
        v.closed = true;
        vote = null;
        for (Player p : Bukkit.getOnlinePlayers()) {
            v.bossBar.removeViewer(p);
            if (VoteMenu.isOpenFor(p, v)) p.closeInventory();
        }
    }

    private void resolveVote() {
        Vote v = vote;
        Vote.Result r = v.result();
        closeVote();
        Object value = v.options.get(r.index()).value();
        if (v.kind == Vote.Kind.GAME) {
            GameNightGame g = (GameNightGame) value;
            String why = whyNot(g, onlineQueue().size());
            if (why != null) {
                m().send(queueAudience(), "game-unavailable", tag("game", name(g)), tag("reason", why));
                phase = Phase.WAITING;
                return;
            }
            chooseGame(g, r.random() ? "vote-result-random" : "vote-result-subtitle", r.votes());
        } else {
            chooseCity((City) value, r.votes(), r.random());
        }
    }

    private void chooseGame(GameNightGame g, String subtitleKey, int votes) {
        chosen = g;
        chosenCity = null;
        lastGameId = id(g);
        Audience all = queueAudience();
        m().title(all, "vote-result-title", subtitleKey, 5, 50, 15, tag("choice", name(g)), tag("votes", votes));
        if (votes > 0) m().send(all, "vote-result-chat", tag("choice", name(g)), tag("votes", votes));
        for (Player p : onlineQueue()) p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.0f);
        phase = Phase.STARTING;
        countdown = s().announceSeconds() + 1;
    }

    private void chooseCity(City city, int votes, boolean random) {
        chosenCity = city;
        Audience all = queueAudience();
        m().title(all, "vote-result-title", random ? "vote-result-random" : "city-result-subtitle", 5, 50, 15,
                tag("choice", city.displayName()), tag("game", name(chosen)), tag("votes", votes));
        if (votes > 0) m().send(all, "vote-result-chat", tag("choice", city.displayName()), tag("votes", votes));
        for (Player p : onlineQueue()) p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.3f);
        phase = Phase.STARTING;
        countdown = s().announceSeconds() + 1;
    }

    private static String plainName(Vote.Option o) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(o.name());
    }

    // =====================================================================================
    // Launch
    // =====================================================================================

    private void launch() {
        GameNightGame g = chosen;
        List<Player> players = new ArrayList<>(onlineQueue().stream().filter(p -> !p.isDead()).toList());
        int max;
        try {
            max = g.maxPlayers();
        } catch (Throwable t) {
            max = 0;
        }
        if (max > 0 && players.size() > max) {
            for (Player out : players.subList(max, players.size())) {
                m().send(out, "sitting-out", tag("game", name(g)), tag("max", max));
            }
            players = new ArrayList<>(players.subList(0, max));
        }
        String why = whyNot(g, players.size());
        if (why != null) {
            m().send(queueAudience(), why.startsWith("needs") ? "not-enough-players" : "game-unavailable",
                    tag("game", name(g)), tag("reason", why));
            chosen = null;
            phase = Phase.WAITING;
            return;
        }

        returnSpots.clear();
        for (Player p : players) returnSpots.put(p.getUniqueId(), p.getLocation());
        launching = true;
        int token = ++launchToken;
        List<Player> roster = players;

        if (g.needsCity()) {
            chosenCity.withCenter().whenComplete((city, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (token != launchToken) return;
                if (city == null) {
                    launchFailed("couldn't load the city");
                    return;
                }
                begin(g, roster, city.center(), city);
            }));
        } else if (g.needsRandomLocation()) {
            m().send(Audience.audience(roster), "finding-spot", tag("game", name(g)));
            RandomSpot.find(plugin, s().randomLocation(), plugin.regions()).whenComplete((spot, ex) ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (token != launchToken) return;
                        if (spot == null) {
                            m().send(queueAudience(), "no-spot");
                            launching = false;
                            chosen = null;
                            phase = Phase.WAITING;
                            return;
                        }
                        teleportAll(roster, spot).thenRun(() -> Bukkit.getScheduler().runTaskLater(plugin, () -> {
                            if (token != launchToken) return;
                            List<Player> arrived = roster.stream().filter(p -> p.isOnline() && !p.isDead()).toList();
                            begin(g, arrived, spot, null);
                        }, 20));
                    }));
        } else {
            begin(g, roster, null, null);
        }
    }

    private CompletableFuture<Void> teleportAll(List<Player> players, Location spot) {
        List<CompletableFuture<Boolean>> all = new ArrayList<>();
        for (Player p : players) {
            if (!p.isOnline()) continue;
            p.closeInventory();
            all.add(p.teleportAsync(spot, PlayerTeleportEvent.TeleportCause.PLUGIN).exceptionally(ex -> false));
        }
        return CompletableFuture.allOf(all.toArray(CompletableFuture[]::new));
    }

    private void launchFailed(String reason) {
        m().send(queueAudience(), "game-unavailable", tag("game", chosen == null ? "The game" : name(chosen)), tag("reason", reason));
        launching = false;
        chosen = null;
        phase = Phase.WAITING;
    }

    private void begin(GameNightGame g, List<Player> players, Location location, City city) {
        launching = false;
        if (players.size() < Math.max(1, safeMin(g))) {
            m().send(queueAudience(), "not-enough-players", tag("game", name(g)));
            returnPlayers(players.stream().map(Player::getUniqueId).toList(), 0);
            chosen = null;
            phase = Phase.WAITING;
            return;
        }
        ActiveMatch m = new ActiveMatch(this, plugin, g, id(g), name(g), players, location, city);
        match = m;
        phase = Phase.PLAYING;
        chosen = null;
        chosenCity = null;
        plugin.getLogger().info("Starting " + m.gameId + " with " + players.size() + " player(s)"
                + (city != null ? " in " + city.id() : "") + ".");
        try {
            g.start(m);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Game " + m.gameId + " failed to start", t);
            if (m.active) {
                try {
                    g.stop(m);
                } catch (Throwable ignored) {
                    // best effort
                }
                onAbort(m, "it failed to start");
            }
        }
    }

    private static int safeMin(GameNightGame g) {
        try {
            return g.minPlayers();
        } catch (Throwable t) {
            return 1;
        }
    }

    // =====================================================================================
    // Match reports
    // =====================================================================================

    void onDeath(ActiveMatch m, UUID victim, UUID killer) {
        if (m != match || !m.active || victim == null || !m.players.contains(victim)) return;
        m.deaths.merge(victim, 1, Integer::sum);
        if (killer != null && !killer.equals(victim) && m.players.contains(killer)) m.kills.merge(killer, 1, Integer::sum);
    }

    void onEnd(ActiveMatch m, List<UUID> winners) {
        if (m != match || !m.active) return;
        m.active = false;
        match = null;
        List<UUID> won = winners.stream().filter(m.players::contains).distinct().toList();
        stats.record(new StatsStore.GameResult(m.gameId, System.currentTimeMillis(), m.players, won,
                Map.copyOf(m.kills), Map.copyOf(m.deaths)), m.names);
        plugin.getLogger().info(m.gameId + " ended. Winners: " + won.stream().map(m.names::get).toList());

        int played = stats.gamesPlayed();
        int total = s().gamesPerRound();
        Audience all = Audience.audience(new LinkedHashSet<>(concat(onlineQueue(), m.onlinePlayers())));
        if (won.isEmpty()) {
            m().send(all, "match-result-none", tag("number", played), tag("total", total), tag("game", m.gameName));
        } else {
            String names = String.join(", ", won.stream().map(m.names::get).toList());
            m().send(all, "match-result", tag("number", played), tag("total", total), tag("game", m.gameName),
                    tag("winners", names));
        }
        sendStandings(all, STANDINGS_SHOWN);
        returnPlayers(m.players, 10);

        boolean roundOver = played >= total;
        if (!active()) return; // session was stopped while the game finished
        if (!roundOver) m().send(all, "next-vote", tag("seconds", s().intermissionSeconds()));
        intermission(roundOver ? 4 : s().intermissionSeconds(), roundOver);
    }

    void onAbort(ActiveMatch m, String reason) {
        if (m != match || !m.active) return;
        m.active = false;
        match = null;
        plugin.getLogger().info(m.gameId + " was aborted: " + reason);
        m().send(Audience.audience(new LinkedHashSet<>(concat(onlineQueue(), m.onlinePlayers()))), "match-aborted",
                tag("game", m.gameName), tag("reason", reason));
        returnPlayers(m.players, 10);
        if (active()) intermission(ABORT_BREAK_SECONDS, false);
    }

    /** Admin /gn skip or /gn stop, or the time limit: stop the game, record nothing. */
    public boolean stopMatch(String reason, boolean continueSession) {
        ActiveMatch m = match;
        if (m == null) return false;
        m.active = false;
        match = null;
        try {
            m.game.stop(m);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Error stopping " + m.gameId, t);
        }
        m().send(Audience.audience(new LinkedHashSet<>(concat(onlineQueue(), m.onlinePlayers()))), "match-aborted",
                tag("game", m.gameName), tag("reason", reason));
        returnPlayers(m.players, 20);
        if (continueSession && active()) intermission(ABORT_BREAK_SECONDS, false);
        return true;
    }

    /** Admin /gn skip outside a match: drop the current vote or start, and vote again. */
    public boolean skipPending() {
        if (phase != Phase.GAME_VOTE && phase != Phase.CITY_VOTE && phase != Phase.STARTING) return false;
        closeVote();
        returnIfLaunching();
        launchToken++;
        launching = false;
        chosen = null;
        chosenCity = null;
        phase = Phase.WAITING;
        return true;
    }

    /** Cancelled mid-launch: players may already be at the random spot, so send them back. */
    private void returnIfLaunching() {
        if (launching && !returnSpots.isEmpty()) returnPlayers(new ArrayList<>(returnSpots.keySet()), 0);
    }

    private void intermission(int seconds, boolean finale) {
        phase = Phase.INTERMISSION;
        countdown = seconds + 1;
        finaleNext = finale;
    }

    private static <T> List<T> concat(List<? extends T> a, List<? extends T> b) {
        List<T> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    /** Sends match players to the hub, or back where they were when the game was picked. */
    private void returnPlayers(List<UUID> ids, long delay) {
        if (Bukkit.isStopping() || !plugin.isEnabled()) return;
        Location hub = s().hub();
        Map<UUID, Location> targets = new HashMap<>();
        for (UUID id : ids) {
            Location back = returnSpots.remove(id);
            Location target = hub != null ? hub : back;
            if (target != null) targets.put(id, target.clone());
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> targets.forEach((id, target) -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !p.isDead()) {
                p.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
            } else {
                pendingReturns.put(id, target);
            }
        }), delay);
    }

    // =====================================================================================
    // Standings and the round finale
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

    /** True if /gn round end may run now (not mid-match or mid-start). */
    public boolean canEndRound() {
        return match == null && !launching && phase != Phase.STARTING && phase != Phase.FINALE;
    }

    public void startFinale() {
        closeVote();
        List<StatsStore.Line> lines = stats.standings();
        List<StatsStore.Line> champions = new ArrayList<>();
        if (!lines.isEmpty() && lines.get(0).wins() > 0) {
            StatsStore.Line best = lines.get(0);
            for (StatsStore.Line l : lines) {
                if (l.wins() == best.wins() && l.kills() == best.kills() && l.deaths() == best.deaths()) champions.add(l);
            }
        }
        List<StatsStore.Line> killers = top(lines, StatsStore.Line::kills);
        List<StatsStore.Line> deaths = top(lines, StatsStore.Line::deaths);
        int round = stats.round();
        int games = stats.gamesPlayed();
        Set<UUID> participants = new LinkedHashSet<>();
        for (StatsStore.GameResult r : stats.games()) participants.addAll(r.players());
        stats.finishRound(champions, killers, deaths);

        String champNames = joinNames(champions);
        Component nobody = m().get("round-broadcast-nobody");
        var server = Bukkit.getServer();
        server.sendMessage(Component.empty());
        server.sendMessage(m().get("round-broadcast-header", tag("round", round), tag("games", games)));
        server.sendMessage(champions.isEmpty()
                ? m().get("round-broadcast-champion", tag("champions", nobody), tag("wins", 0))
                : m().get("round-broadcast-champion", tag("champions", champNames), tag("wins", champions.get(0).wins())));
        server.sendMessage(m().get("round-broadcast-kills",
                killers.isEmpty() ? tag("players", nobody) : tag("players", joinNames(killers)),
                tag("count", killers.isEmpty() ? 0 : killers.get(0).kills())));
        server.sendMessage(m().get("round-broadcast-deaths",
                deaths.isEmpty() ? tag("players", nobody) : tag("players", joinNames(deaths)),
                tag("count", deaths.isEmpty() ? 0 : deaths.get(0).deaths())));
        server.sendMessage(Component.empty());

        Set<Player> audience = new LinkedHashSet<>(onlineQueue());
        for (UUID id : participants) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) audience.add(p);
        }
        Audience all = Audience.audience(audience);
        if (champions.isEmpty()) {
            m().title(all, "round-none-title", null, 10, 80, 20, tag("round", round));
        } else {
            m().title(all, "round-title", "round-subtitle", 10, 100, 20, tag("round", round), tag("champions", champNames));
        }
        for (Player p : audience) p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        celebrate(champions);
        for (StatsStore.Line c : champions) {
            for (String cmd : s().championCommands()) {
                try {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{player}", c.name()));
                } catch (Throwable t) {
                    plugin.getLogger().log(Level.WARNING, "Champion command failed: " + cmd, t);
                }
            }
        }
        plugin.getLogger().info("Round " + round + " finished. Champion(s): " + (champions.isEmpty() ? "none" : champNames));
        phase = active() ? Phase.FINALE : Phase.IDLE;
        countdown = s().finaleSeconds() + 1;
    }

    private static List<StatsStore.Line> top(List<StatsStore.Line> lines, java.util.function.ToIntFunction<StatsStore.Line> f) {
        int best = 0;
        for (StatsStore.Line l : lines) best = Math.max(best, f.applyAsInt(l));
        if (best == 0) return List.of();
        int b = best;
        return lines.stream().filter(l -> f.applyAsInt(l) == b).toList();
    }

    private static String joinNames(List<StatsStore.Line> lines) {
        return String.join(", ", lines.stream().map(StatsStore.Line::name).toList());
    }

    /** Fireworks over each online champion (and the hub) for a few seconds. */
    private void celebrate(List<StatsStore.Line> champions) {
        List<UUID> ids = champions.stream().map(StatsStore.Line::id).toList();
        for (int i = 0; i < 6; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (UUID id : ids) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && !p.isDead()) firework(p.getLocation());
                }
                Location hub = s().hub();
                if (hub != null && hub.isWorldLoaded()) firework(hub);
            }, i * 10L);
        }
    }

    private static void firework(Location at) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location l = at.clone().add(r.nextDouble(-2, 2), 1, r.nextDouble(-2, 2));
        Color[] colors = {Color.PURPLE, Color.AQUA, Color.LIME, Color.YELLOW, Color.ORANGE, Color.FUCHSIA};
        l.getWorld().spawn(l, Firework.class, fw -> {
            var meta = fw.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.values()[r.nextInt(FireworkEffect.Type.values().length)])
                    .withColor(colors[r.nextInt(colors.length)], colors[r.nextInt(colors.length)])
                    .withFade(Color.WHITE).trail(true).flicker(r.nextBoolean()).build());
            meta.setPower(1);
            fw.setFireworkMeta(meta);
        });
    }

    // =====================================================================================
    // Status
    // =====================================================================================

    public List<Component> status() {
        List<Component> out = new ArrayList<>();
        out.add(Component.text("Phase: ", NamedTextColor.GRAY).append(Component.text(phase.name().toLowerCase(Locale.ROOT)
                .replace('_', ' '), NamedTextColor.WHITE)));
        out.add(Component.text("Queue: ", NamedTextColor.GRAY).append(Component.text(onlineQueue().size() + " online ("
                + String.join(", ", onlineQueue().stream().map(Player::getName).toList()) + ")", NamedTextColor.WHITE)));
        out.add(Component.text("Round " + stats.round() + ": ", NamedTextColor.GRAY)
                .append(Component.text(stats.gamesPlayed() + "/" + s().gamesPerRound() + " games played", NamedTextColor.WHITE)));
        if (match != null) {
            long mins = (System.currentTimeMillis() - match.startedAt) / 60_000;
            out.add(Component.text("Playing: ", NamedTextColor.GRAY).append(Component.text(match.gameName + " with "
                    + match.players.size() + " player(s), " + mins + " min", NamedTextColor.WHITE)));
        } else if (currentGameName() != null) {
            out.add(Component.text("Next: ", NamedTextColor.GRAY).append(Component.text(currentGameName()
                    + (chosenCity != null ? " in " + chosenCity.displayName() : ""), NamedTextColor.WHITE)));
        }
        if (forcedNext != null) out.add(Component.text("Forced next game: " + forcedNext, NamedTextColor.YELLOW));
        return out;
    }
}
