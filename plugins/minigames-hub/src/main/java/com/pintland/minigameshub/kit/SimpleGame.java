package com.pintland.minigameshub.kit;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The easy way to make a minigame. Say what it is in the constructor, override {@link #onStart} and whatever else you
 * need, and call {@link #win} when somebody has won. Everything has a sensible default:
 *
 * <ul>
 *   <li>players start spread out and frozen for a five second countdown;</li>
 *   <li>nobody really dies. Kills and deaths are reported for you; someone who is out watches, or is back after
 *       {@link #respawnAfter} seconds;</li>
 *   <li>the last player standing wins, unless you decide otherwise;</li>
 *   <li>people who leave are taken out, and everything is cleaned up.</li>
 * </ul>
 * Hunger and fall damage are on, unless you call {@link Toolkit#noHungerOrFallDamage} in {@link #onStart}.
 *
 * <p>Protection needs no code at all: The minigames hub's shared rules cover every match. A game object is used for one match
 * after another, so set your own fields in {@link #onStart}.
 */
public abstract class SimpleGame implements Minigame {

    protected final Plugin plugin;
    private final String id, name;
    private final Material icon;
    private final List<String> description;

    private int minPlayers = 2, maxPlayers = 0;
    private Set<GamePlace> places = EnumSet.allOf(GamePlace.class);
    private AreaRequest area = AreaRequest.of(80, 30);
    private int countdown = 5, respawnSeconds = -1, timeLimitSeconds = 15 * 60;

    /** The running match and its toolkit. Null between matches. */
    protected MinigameMatch match;
    protected Toolkit tools;
    private final Set<UUID> alive = new HashSet<>();
    private final Map<UUID, Integer> scores = new LinkedHashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private List<MatchTeam> teams = List.of();
    private Sidebar sidebar;
    private boolean over;

    protected SimpleGame(Plugin plugin, String id, String name, Material icon, String... description) {
        this.plugin = plugin;
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.description = List.of(description);
    }

    /** Puts the game in the vote. Call it once from your plugin's onEnable. */
    public final void register() {
        Bukkit.getServicesManager().register(Minigame.class, this, plugin, ServicePriority.Normal);
    }

    // ------------------------------------------------------------------ settings (call these in the constructor)

    /** Fewest and most players. Most = 0 means no limit. Default: 2 and no limit. */
    protected final void players(int fewest, int most) {
        minPlayers = fewest;
        maxPlayers = most;
    }

    /** Where it can be played. Default: towns and the wild. */
    protected final void places(GamePlace... where) {
        places = EnumSet.copyOf(Arrays.asList(where));
    }

    /** Side of the play area in blocks, and the smallest that still works. Default: 80 and 30. */
    protected final void area(int size, int smallest) {
        area = AreaRequest.of(size, smallest);
    }

    /** Seconds of countdown before play begins. Default: 5. */
    protected final void countdown(int seconds) {
        countdown = seconds;
    }

    /** Seconds until someone who died is back. Default: -1, they're out. */
    protected final void respawnAfter(int seconds) {
        respawnSeconds = seconds;
    }

    /** Longest match in seconds, shown as a boss bar. Then {@link #onTimeUp}. Default: 15 minutes. 0 = no limit. */
    protected final void timeLimit(int seconds) {
        timeLimitSeconds = seconds;
    }

    // ------------------------------------------------------------------ what happens (override these)

    /**
     * What this player has to do, in one line. Shown to them alone, under the game's name, during the countdown. Asked
     * once per player, before {@link #onStart}, so a game with secret roles deals them out on the first call. Null for
     * everyone = a plain countdown.
     */
    protected Component goal(Player player) {
        return null;
    }

    /** Play begins. Everyone stands on their own spot. {@link #onSpawn} has been called for each of them. */
    protected abstract void onStart();

    /** A player enters play, at the start and after each respawn. Give them their things here. */
    protected void onSpawn(Player player) {}

    /** Someone got a kill. */
    protected void onKill(Player killer, Player victim) {}

    /** Someone died, whoever did it (killer may be null). Called before {@link #onKill}. */
    protected void onDeath(Player victim, Player killer) {}

    /**
     * Someone who was still in the game left it. They're out already ({@link #alive} doesn't have them), but still stand
     * where they were and keep their score and team. The last-one-standing check comes right after this.
     *
     * @param player null if they're no longer online
     */
    protected void onLeave(UUID id, Player player) {}

    /** Once a second while play is on. */
    protected void onSecond() {}

    /** Time's up. By default whoever has the highest score wins; if nobody scored, everyone still in it. */
    protected void onTimeUp() {
        win(leaders());
    }

    /** The match is over or was stopped. Tasks, listeners and players are taken care of; let go of the rest here. */
    protected void onFinish() {}

    // ------------------------------------------------------------------ during a match

    /** Everyone still in it, spectators left out. Players waiting to respawn count. */
    protected final List<Player> alive() {
        return match.onlinePlayers().stream().filter(p -> alive.contains(p.getUniqueId())).toList();
    }

    protected final boolean isAlive(Player p) {
        return alive.contains(p.getUniqueId());
    }

    /** Out for good. They watch the rest. Happens by itself on a death unless {@link #respawnAfter} is set. */
    protected final void eliminate(Player p) {
        if (!alive.remove(p.getUniqueId())) return;
        tools.spectate(p);
        tools.title(List.of(p), Component.text("You're out", NamedTextColor.RED), Component.empty(), 2);
        checkLastStanding();
    }

    protected final int score(Player p) {
        return scores.getOrDefault(p.getUniqueId(), 0);
    }

    /** Changes a score and shows it on the sidebar, which appears with the first point. */
    protected final void addScore(Player p, int points) {
        scores.merge(p.getUniqueId(), points, Integer::sum);
        drawScores();
    }

    /** Splits everyone into random teams. Team mates can't hurt each other, and win together. */
    protected final List<MatchTeam> makeTeams(int count) {
        drawScores();
        teams = tools.teams(count);
        return teams;
    }

    protected final MatchTeam teamOf(Player p) {
        for (MatchTeam t : teams) if (t.has(p)) return t;
        return null;
    }

    /** These players won. The match ends after a short celebration. */
    protected final void win(Collection<Player> winners) {
        if (over || match == null) return;
        over = true;
        match.setPvp(false);
        MinigameMatch m = match;
        List<UUID> ids = winners.stream().map(Player::getUniqueId).toList();
        Component who = winners.isEmpty() ? Component.text("Nobody won", NamedTextColor.GRAY)
                : Component.text(String.join(", ", winners.stream().map(Player::getName).toList()), NamedTextColor.GOLD)
                .decorate(TextDecoration.BOLD);
        tools.title(tools.everyone(), who, winners.isEmpty() ? Component.empty() : Component.text(winners.size() == 1 ? "wins!" : "win!",
                NamedTextColor.YELLOW), 3);
        tools.sound(tools.everyone(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        tools.later(70, () -> {
            finish();
            m.end(ids);
        });
    }

    protected final void win(Player... winners) {
        win(Arrays.asList(winners));
    }

    // ------------------------------------------------------------------ how it works inside

    private List<Player> leaders() {
        int best = scores.values().stream().mapToInt(i -> i).max().orElse(0);
        if (best <= 0) return alive();
        return tools.everyone().stream().filter(p -> score(p) == best).toList();
    }

    private void drawScores() {
        if (sidebar == null) sidebar = tools.sidebar(Component.text(name, NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
        List<Component> lines = new ArrayList<>();
        scores.entrySet().stream().sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed()).forEach(e -> {
            Player p = Bukkit.getPlayer(e.getKey());
            MatchTeam t = p == null ? null : teamOf(p);
            lines.add(Component.text(names.get(e.getKey()) + "  ", t == null ? NamedTextColor.WHITE : t.colour())
                    .append(Component.text(e.getValue(), NamedTextColor.YELLOW)));
        });
        sidebar.lines(lines);
    }

    private void checkLastStanding() {
        if (over || match.isTest()) return; // a solo test goes on until it's stopped
        List<Player> left = alive();
        if (teams.isEmpty() ? left.size() <= 1 : left.stream().map(this::teamOf).distinct().count() <= 1) {
            win(teams.isEmpty() || left.isEmpty() ? left : teamOf(left.getFirst()).online());
        }
    }

    private void died(Player victim, Player killer) {
        if (over || !isAlive(victim)) return;
        match.death(victim.getUniqueId(), killer == null ? null : killer.getUniqueId());
        tools.say(killer == null ? Component.text(victim.getName() + " died", NamedTextColor.GRAY)
                : Component.text(killer.getName(), NamedTextColor.WHITE).append(Component.text(" killed ", NamedTextColor.GRAY))
                .append(Component.text(victim.getName(), NamedTextColor.WHITE)));
        onDeath(victim, killer);
        if (killer != null && !over) onKill(killer, victim);
        if (over) {
            tools.spectate(victim);
        } else if (respawnSeconds < 0) {
            eliminate(victim);
        } else if (isAlive(victim)) {
            tools.respawn(victim, respawnSeconds, () -> onSpawn(victim));
        }
    }

    @Override
    public final void start(MinigameMatch m) {
        match = m;
        tools = new Toolkit(plugin, m);
        over = false;
        alive.clear();
        scores.clear();
        names.clear();
        teams = List.of();
        sidebar = null;
        for (Player p : m.onlinePlayers()) {
            alive.add(p.getUniqueId());
            names.put(p.getUniqueId(), p.getName());
            scores.put(p.getUniqueId(), 0);
        }
        tools.spread();
        tools.onKnockout(this::died);
        tools.listen(new TeamFire());
        Map<UUID, Component> goals = new HashMap<>();
        for (Player p : alive()) {
            Component goal = goal(p);
            if (goal != null) goals.put(p.getUniqueId(), goal);
        }
        Runnable go = () -> {
            m.started();
            for (Player p : alive()) onSpawn(p);
            onStart();
            if (timeLimitSeconds > 0) {
                Toolkit.Handle[] bar = {null};
                bar[0] = tools.timer(timeLimitSeconds, null, () -> {
                    if (over) return;
                    bar[0].stop(); // a game that goes on can show a new one
                    onTimeUp();
                });
            }
            tools.every(20, () -> {
                if (!over) onSecond();
            });
        };
        if (goals.isEmpty()) tools.countdown(countdown, go);
        else tools.countdown(countdown, Component.text(name, NamedTextColor.GOLD).decorate(TextDecoration.BOLD),
                p -> goals.get(p.getUniqueId()), go);
    }

    /** Team mates don't hurt each other. */
    private final class TeamFire implements Listener {
        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onHit(EntityDamageByEntityEvent e) {
            if (teams.isEmpty() || !(e.getEntity() instanceof Player victim)) return;
            if (e.getDamageSource().getCausingEntity() instanceof Player p && !p.equals(victim) && teamOf(p) != null
                    && teamOf(p) == teamOf(victim)) e.setCancelled(true);
        }
    }

    private void finish() {
        if (match == null) return;
        try {
            onFinish();
        } finally {
            tools.close();
            match = null;
        }
    }

    @Override
    public final void stop(MinigameMatch m) {
        if (m == match) finish();
    }

    @Override
    public final boolean playerLeft(MinigameMatch m, UUID player, LeaveReason reason) {
        if (m != match) return false;
        Player p = Bukkit.getPlayer(player);
        boolean wasIn = alive.remove(player) && !over;
        if (wasIn) onLeave(player, p);
        if (p != null) tools.forget(p);
        scores.remove(player);
        if (sidebar != null) drawScores();
        if (wasIn) checkLastStanding();
        return wasIn;
    }

    @Override
    public final String id() {
        return id;
    }

    @Override
    public final int apiVersion() {
        return 2;
    }

    @Override
    public final String displayName() {
        return name;
    }

    @Override
    public final List<String> description() {
        return description;
    }

    @Override
    public final Material icon() {
        return icon;
    }

    @Override
    public final int minPlayers() {
        return minPlayers;
    }

    @Override
    public final int maxPlayers() {
        return maxPlayers;
    }

    @Override
    public final Set<GamePlace> places() {
        return places;
    }

    @Override
    public AreaRequest area(Map<String, String> options) {
        return area;
    }

    /** One match at a time. */
    @Override
    public String unavailableReason() {
        return match == null ? null : "it's still running";
    }
}
