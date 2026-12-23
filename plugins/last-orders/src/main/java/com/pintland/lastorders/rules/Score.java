package com.pintland.lastorders.rules;

import java.util.Random;

/** Rounds won by the two teams (0 and 1), and who attacks when. No server code. */
public final class Score {

    private final int toWin, switchAfter;
    private final int firstAttacker;
    private final Random random;
    private final int[] won = new int[2];
    private int round, attacker;

    /** @param switchAfter the teams swap sides once, after this round */
    public Score(int toWin, int switchAfter, Random random) {
        this.toWin = toWin;
        this.switchAfter = switchAfter;
        this.random = random;
        this.firstAttacker = random.nextInt(2);
    }

    /** The next round. In a last deciding round the sides are drawn. */
    public void nextRound() {
        round++;
        attacker = decider() ? random.nextInt(2) : round <= switchAfter ? firstAttacker : 1 - firstAttacker;
    }

    public boolean decider() {
        return won[0] == toWin - 1 && won[1] == toWin - 1;
    }

    /** Is this the first round after the swap? */
    public boolean justSwapped() {
        return round == switchAfter + 1 && !decider();
    }

    public int round() {
        return round;
    }

    public Side side(int team) {
        return team == attacker ? Side.ATTACKERS : Side.DEFENDERS;
    }

    public int team(Side side) {
        return side == Side.ATTACKERS ? attacker : 1 - attacker;
    }

    public void win(int team) {
        won[team]++;
    }

    public int won(int team) {
        return won[team];
    }

    /** The team that has won the match, or -1. */
    public int winner() {
        return won[0] >= toWin ? 0 : won[1] >= toWin ? 1 : -1;
    }
}
