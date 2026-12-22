package com.pintland.minigameshub.session;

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

/** One open vote: one or two questions, who may vote, and who voted for what. */
public final class Vote {

    /** One choice. {@code value} is whatever it stands for, {@code picture} may be null. */
    record Choice(Object value, String name, Component title, List<Component> lore, Material icon, Picture picture) {

        Choice(Object value, String name, Component title, List<Component> lore, Material icon) {
            this(value, name, title, lore, icon, null);
        }
    }

    /** The outcome. {@code random} = nobody voted, so it was picked at random. */
    record Result(Choice choice, int votes, boolean random) {}

    static final class Question {
        final String title;
        final List<Choice> choices;
        final Map<UUID, Integer> votes = new HashMap<>();

        Question(String title, List<Choice> choices) {
            this.title = title;
            this.choices = List.copyOf(choices);
        }

        int count(int index) {
            int n = 0;
            for (int v : votes.values()) if (v == index) n++;
            return n;
        }

        /** Most votes wins; a tie is settled at random among the tied choices; no votes = any choice at random. */
        Result result() {
            int best = 0;
            List<Choice> top = new ArrayList<>();
            for (int i = 0; i < choices.size(); i++) {
                int c = count(i);
                if (c > best) {
                    best = c;
                    top.clear();
                }
                if (c == best) top.add(choices.get(i));
            }
            return new Result(top.get(ThreadLocalRandom.current().nextInt(top.size())), best, best == 0);
        }
    }

    private static int count;

    /** Tells clicks on this vote from late ones on an earlier vote. */
    final int number = ++count;
    final String messageKey; // <key>-title, <key>-subtitle and <key>-bossbar
    final List<Question> questions;
    final int totalSeconds;
    final Runnable whenDone;
    final BossBar bossBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
    final Set<UUID> voters = new LinkedHashSet<>();
    /** Players whose menu was already reopened once after they closed it without voting. */
    final Set<UUID> reopened = new HashSet<>();
    /** Players who, as far as the server knows, have the {@link VoteScreen} open. */
    final Set<UUID> screens = new HashSet<>();
    int secondsLeft;
    boolean closed;

    Vote(String messageKey, List<Question> questions, int seconds, Runnable whenDone) {
        this.messageKey = messageKey;
        this.questions = List.copyOf(questions);
        this.totalSeconds = seconds;
        this.secondsLeft = seconds;
        this.whenDone = whenDone;
    }

    boolean hasVoted(UUID id) {
        for (Question q : questions) if (!q.votes.containsKey(id)) return false;
        return true;
    }

    int votedCount() {
        int n = 0;
        for (UUID id : voters) if (hasVoted(id)) n++;
        return n;
    }

    boolean everyoneVoted() {
        return !voters.isEmpty() && votedCount() == voters.size();
    }

    void forget(UUID id) {
        voters.remove(id);
        screens.remove(id);
        for (Question q : questions) q.votes.remove(id);
    }
}
