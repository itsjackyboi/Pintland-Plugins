package com.pintland.krunker.rules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Plays a match without Minecraft and writes down what the rules reported. */
final class Recorder implements MatchEvents {

    final List<UUID> players = new ArrayList<>();
    final List<Kill> deaths = new ArrayList<>();
    final List<Outcome> outcomes = new ArrayList<>();
    final List<String> log = new ArrayList<>();
    final Map<UUID, UUID> targets = new HashMap<>();
    final Map<UUID, Integer> levels = new HashMap<>();
    final Set<UUID> hill = new HashSet<>();
    int lastTag = -1;
    final Match match;

    Recorder(ModeType type, int count) {
        this(type, type.defaults(), count, 7);
    }

    Recorder(ModeType type, ModeSettings settings, int count, long seed) {
        for (int i = 1; i <= count; i++) players.add(new UUID(0, i));
        match = new Match(type, settings, 60, players, new Random(seed), this);
        match.start();
    }

    UUID p(int i) {
        return players.get(i);
    }

    UUID on(Side.Team team, int i) {
        return List.copyOf(match.members(team)).get(i);
    }

    void kill(UUID killer, UUID victim) {
        match.killed(new Kill(victim, killer, "iron_sword", true));
    }

    void seconds(int n) {
        for (int i = 0; i < n; i++) match.second();
    }

    Side winner() {
        return match.outcome() == null ? null : match.outcome().side();
    }

    @Override public void over(Outcome outcome) { outcomes.add(outcome); }
    @Override public void died(Kill kill) { deaths.add(kill); }
    @Override public void newTarget(UUID hunter, UUID target) { targets.put(hunter, target); }
    @Override public void weaponLevel(UUID player, int level) { levels.put(player, level); }
    @Override public void tagDropped(int id, UUID victim) { lastTag = id; }
    @Override public void tagTaken(int id, UUID player, boolean denied) { log.add(denied ? "denied" : "tag"); }
    @Override public void arrowEarned(UUID player) { log.add("arrow"); }
    @Override public void eliminated(UUID player) { log.add("out"); }
    @Override public void hillMoved(int number) { log.add("hill " + number); }
    @Override public void suddenDeath(int seconds) { log.add("sudden death"); }
    @Override public void roundStarted(int round) { log.add("round " + round); }
    @Override public void roundOver(int round, Side winner) { log.add("round " + round + " over " + winner); }
    @Override public void flag(Side.Team owner, FlagState state, UUID player) { log.add(owner + " " + state); }
    @Override public Set<UUID> hillOccupants() { return hill; }
}
