package com.pintland.krunker.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * One match: clock, sides, scores, sudden death and quitters. Contains no Minecraft code, so every mode can
 * be tested without a server. Not thread-safe; use it from the main thread.
 */
public final class Match {

    public enum Phase { READY, PLAYING, SUDDEN_DEATH, OVER }

    /** A player's line on the end screen. */
    public record Line(UUID player, Side side, int kills, int deaths, int objectives, int score) {}

    private static final class Stats {
        int kills, deaths, objectives, streak;
    }

    private final ModeType type;
    private final Mode mode;
    private final ModeSettings settings;
    private final int suddenDeathSeconds;
    private final Random random;
    private final MatchEvents events;
    private final Map<UUID, Side> sides;
    private final Map<Side, Integer> scores = new LinkedHashMap<>();
    private final Set<UUID> active = new LinkedHashSet<>();
    private final Map<UUID, Stats> stats = new LinkedHashMap<>();

    private Phase phase = Phase.READY;
    private int secondsLeft;
    private Outcome outcome;
    private boolean practice;

    public Match(ModeType type, ModeSettings settings, int suddenDeathSeconds, Collection<UUID> players,
                 Random random, MatchEvents events) {
        this.type = type;
        this.mode = type.create().get();
        this.settings = settings;
        this.suddenDeathSeconds = suddenDeathSeconds;
        this.random = random;
        this.events = events;
        if (type.teams().test(players.size())) {
            this.sides = Teams.split(players, random);
            for (Side.Team t : Side.Team.values()) scores.put(t, 0);
        } else {
            this.sides = new LinkedHashMap<>();
            for (UUID id : players) {
                Side side = new Side.Solo(id);
                sides.put(id, side);
                scores.put(side, 0);
            }
        }
        for (UUID id : players) {
            active.add(id);
            stats.put(id, new Stats());
        }
    }

    // ---- what the game tells the match ----

    /** For trying a mode alone: the match goes on with one side left. */
    public void practice() {
        practice = true;
    }

    public void start() {
        if (phase != Phase.READY) throw new IllegalStateException("Match already started");
        phase = Phase.PLAYING;
        secondsLeft = settings.seconds();
        mode.start(this);
        settle();
    }

    public void killed(Kill kill) {
        if (!playing() || !active.contains(kill.victim()) || !mode.killsCount() || !mode.inPlay(kill.victim())) return;
        if (kill.killer() != null && (!active.contains(kill.killer()) || !enemies(kill.killer(), kill.victim()))) {
            kill = new Kill(kill.victim(), null, kill.weapon(), kill.melee());
        }
        Stats victim = stats.get(kill.victim());
        victim.deaths++;
        victim.streak = 0;
        events.died(kill);
        if (kill.killer() != null) {
            Stats killer = stats.get(kill.killer());
            killer.kills++;
            killer.streak++;
            events.streak(kill.killer(), killer.streak);
        }
        mode.killed(kill);
        settle();
    }

    public void touched(UUID player, Objective objective) {
        if (!playing() || !active.contains(player) || !mode.inPlay(player)) return;
        mode.touched(player, objective);
        settle();
    }

    /** A player quit or was taken out. Reporting the death is up to the minigames hub, so it isn't counted here. */
    public void left(UUID player) {
        if (phase == Phase.OVER || !active.remove(player)) return;
        if (phase == Phase.READY) return;
        mode.left(player, sides.get(player));
        settle();
    }

    /** Call once a second after {@link #start}. */
    public void second() {
        if (!playing()) return;
        mode.second();
        settle();
        if (!playing()) return;
        if (phase == Phase.PLAYING && settings.seconds() == 0) return;
        if (--secondsLeft > 0) return;
        if (phase == Phase.SUDDEN_DEATH) {
            finish(null);
            return;
        }
        List<Side> leaders = leaders();
        if (leaders.size() == 1) {
            finish(leaders.getFirst());
        } else {
            phase = Phase.SUDDEN_DEATH;
            secondsLeft = suddenDeathSeconds;
            events.suddenDeath(suddenDeathSeconds);
            if (suddenDeathSeconds <= 0) finish(null);
        }
    }

    // ---- what modes use ----

    /** Gives points. Reaching the target wins at once. {@code player} may be null. */
    public void award(Side side, UUID player, int points) {
        if (!playing()) return;
        int total = scores.merge(side, points, Integer::sum);
        events.scored(side, player, points, total);
        if (settings.target() > 0 && total >= settings.target()) finish(side);
    }

    public void countObjective(UUID player) {
        stats.get(player).objectives++;
    }

    /** Ends the match now. Null = a draw. */
    public void finish(Side winner) {
        if (!playing()) return;
        phase = Phase.OVER;
        outcome = winner == null ? Outcome.DRAW : new Outcome(winner, Collections.unmodifiableSet(members(winner)));
        events.over(outcome);
    }

    /** Ends the match when only one side is left, or when sudden death has a single leader. */
    private void settle() {
        if (!playing()) return;
        Set<Side> left = sidesInPlay();
        if (left.size() < (practice ? 1 : 2)) {
            finish(left.isEmpty() ? null : left.iterator().next());
            return;
        }
        if (phase == Phase.SUDDEN_DEATH && !practice) {
            List<Side> leaders = leaders();
            if (leaders.size() == 1) finish(leaders.getFirst());
        }
    }

    // ---- questions ----

    public List<Side> leaders() {
        long best = Long.MIN_VALUE;
        List<Side> leaders = new ArrayList<>();
        for (Side side : sidesInPlay()) {
            long standing = mode.standing(side, score(side));
            if (standing > best) {
                best = standing;
                leaders.clear();
            }
            if (standing == best) leaders.add(side);
        }
        return leaders;
    }

    private Set<Side> sidesInPlay() {
        Set<Side> left = new LinkedHashSet<>();
        for (UUID id : active) {
            if (mode.inPlay(id)) left.add(sides.get(id));
        }
        return left;
    }

    /** Players still in the match on this side. */
    public Set<UUID> members(Side side) {
        Set<UUID> members = new LinkedHashSet<>();
        for (UUID id : active) {
            if (sides.get(id).equals(side)) members.add(id);
        }
        return members;
    }

    public boolean enemies(UUID a, UUID b) {
        Side sa = sides.get(a), sb = sides.get(b);
        return sa != null && sb != null && !sa.equals(sb);
    }

    public boolean canRespawn(UUID player) {
        return playing() && active.contains(player) && mode.canRespawn(player);
    }

    /** Best first: by the mode's standing, then kills, then fewest deaths. Players who left come last. */
    public List<Line> ranking() {
        List<Line> lines = new ArrayList<>();
        stats.forEach((id, s) -> lines.add(new Line(id, sides.get(id), s.kills, s.deaths, s.objectives, score(sides.get(id)))));
        lines.sort(Comparator.comparing((Line l) -> !active.contains(l.player()))
                .thenComparingLong(l -> -mode.standing(l.side(), l.score()))
                .thenComparingInt(l -> -l.kills()).thenComparingInt(Line::deaths));
        return lines;
    }

    public boolean playing() {
        return phase == Phase.PLAYING || phase == Phase.SUDDEN_DEATH;
    }

    public int score(Side side) {
        return scores.getOrDefault(side, 0);
    }

    public int kills(UUID player) {
        return stats.get(player).kills;
    }

    public Side side(UUID player) {
        return sides.get(player);
    }

    public Set<UUID> active() {
        return Collections.unmodifiableSet(active);
    }

    public boolean teams() {
        return scores.containsKey(Side.Team.RED);
    }

    public Phase phase() {
        return phase;
    }

    /** Seconds left, or 0 when there is no time limit. */
    public int secondsLeft() {
        return secondsLeft;
    }

    public Outcome outcome() {
        return outcome;
    }

    public ModeType type() {
        return type;
    }

    public Mode mode() {
        return mode;
    }

    public ModeSettings settings() {
        return settings;
    }

    public Random random() {
        return random;
    }

    public MatchEvents events() {
        return events;
    }
}
