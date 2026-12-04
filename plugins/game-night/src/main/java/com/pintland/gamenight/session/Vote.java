package com.pintland.gamenight.session;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** One open vote: the choices, who may vote, and who voted for what. */
public final class Vote {

    public enum Kind { GAME, CITY }

    /** One choice. {@code value} is the GameNightGame or City it stands for. */
    public record Option(Object value, Component name, List<Component> lore, Material icon) {}

    /** The outcome. {@code random} = nobody voted, so it was picked at random. */
    public record Result(int index, int votes, boolean random) {}

    final Kind kind;
    final List<Option> options;
    final int totalSeconds;
    final BossBar bossBar;
    final Set<UUID> voters = new LinkedHashSet<>();
    final Map<UUID, Integer> votes = new HashMap<>();
    /** Players whose menu was already reopened once after they closed it without voting. */
    final Set<UUID> reopened = new HashSet<>();
    int secondsLeft;
    boolean closed;

    Vote(Kind kind, List<Option> options, int seconds, BossBar bossBar) {
        this.kind = kind;
        this.options = List.copyOf(options);
        this.totalSeconds = seconds;
        this.secondsLeft = seconds;
        this.bossBar = bossBar;
    }

    public Kind kind() {
        return kind;
    }

    public List<Option> options() {
        return options;
    }

    public int secondsLeft() {
        return secondsLeft;
    }

    public int count(int index) {
        int n = 0;
        for (int v : votes.values()) if (v == index) n++;
        return n;
    }

    public Integer choiceOf(UUID voter) {
        return votes.get(voter);
    }

    boolean everyoneVoted() {
        return !voters.isEmpty() && votes.keySet().containsAll(voters);
    }

    /** Most votes wins; a tie is settled at random among the tied choices; no votes = any choice at random. */
    Result result() {
        int best = 0;
        List<Integer> top = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            int c = count(i);
            if (c > best) {
                best = c;
                top.clear();
            }
            if (c == best) top.add(i);
        }
        int pick = top.get(ThreadLocalRandom.current().nextInt(top.size()));
        return new Result(pick, best, best == 0);
    }
}
