package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Side;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * No respawns within a round. The match has no clock of its own; instead a round that drags on goes to the
 * team with more players alive, and a match that keeps drawing rounds stops after {@code max-rounds}.
 */
public final class LastTeamStanding implements Mode {

    public static final ModeType TYPE = new ModeType("lts", "Last Team Standing",
            "No respawns. Wipe out the other team.", 4, ModeType.TEAMS, true,
            ModeSettings.of(0, 3).with("round-seconds", 120).with("break-seconds", 5).with("max-rounds", 9),
            LastTeamStanding::new);

    private final Set<UUID> alive = new HashSet<>();
    private Match match;
    private int round;
    private int roundLeft;
    private int breakLeft;

    @Override
    public void start(Match match) {
        this.match = match;
        startRound();
    }

    private void startRound() {
        round++;
        roundLeft = match.settings().get("round-seconds");
        alive.clear();
        alive.addAll(match.active());
        match.events().roundStarted(round);
    }

    @Override
    public void killed(Kill kill) {
        alive.remove(kill.victim());
        checkWiped();
    }

    @Override
    public void left(UUID player, Side side) {
        alive.remove(player);
        // If the whole team is gone, Match ends it. Otherwise the round may now be over.
        if (breakLeft == 0 && !match.members(side).isEmpty()) checkWiped();
    }

    @Override
    public void second() {
        if (breakLeft > 0) {
            if (--breakLeft == 0) startRound();
        } else if (--roundLeft <= 0) {
            int red = living(Side.Team.RED), blue = living(Side.Team.BLUE);
            endRound(red == blue ? null : red > blue ? Side.Team.RED : Side.Team.BLUE);
        }
    }

    private void checkWiped() {
        for (Side.Team t : Side.Team.values()) {
            if (living(t) == 0) {
                endRound(t.other());
                return;
            }
        }
    }

    private void endRound(Side.Team winner) {
        match.events().roundOver(round, winner);
        breakLeft = Math.max(1, match.settings().get("break-seconds"));
        if (winner != null) match.award(winner, null, 1);
        if (match.playing() && round >= match.settings().get("max-rounds")) {
            var leaders = match.leaders();
            match.finish(leaders.size() == 1 ? leaders.getFirst() : null);
        }
    }

    private int living(Side.Team team) {
        return (int) alive.stream().filter(id -> match.side(id) == team).count();
    }

    public boolean alive(UUID player) {
        return alive.contains(player);
    }

    public int round() {
        return round;
    }

    @Override
    public boolean killsCount() {
        return breakLeft == 0;
    }

    @Override
    public boolean canRespawn(UUID player) {
        return false; // everyone comes back together through roundStarted
    }
}
