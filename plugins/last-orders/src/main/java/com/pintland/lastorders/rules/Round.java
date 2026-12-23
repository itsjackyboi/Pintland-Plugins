package com.pintland.lastorders.rules;

/**
 * Decides who has won a round. Everything that happened in one tick is handed over together, and the first line that
 * applies counts:
 * <ol>
 *   <li>the keg was defused: defenders</li>
 *   <li>the keg went off: attackers</li>
 *   <li>a plant was finished: the round goes on, and the clock no longer matters</li>
 *   <li>every attacker is dead, and there is no plant: defenders</li>
 *   <li>every defender is dead: attackers</li>
 *   <li>the clock ran out, and there is no plant: defenders</li>
 * </ol>
 * No server code.
 */
public final class Round {

    public enum Reason { DEFUSED, WENT_OFF, ATTACKERS_DEAD, DEFENDERS_DEAD, TIME }

    public record Result(Side winner, Reason reason) {}

    /** What happened in a tick, and how things stand after it. */
    public record Moment(boolean defused, boolean wentOff, boolean planted, int attackers, int defenders, boolean timeUp) {}

    private boolean planted;

    public boolean planted() {
        return planted;
    }

    /** @return null while the round goes on */
    public Result settle(Moment m) {
        if (planted && m.defused) return new Result(Side.DEFENDERS, Reason.DEFUSED);
        if (planted && m.wentOff) return new Result(Side.ATTACKERS, Reason.WENT_OFF);
        if (m.planted) planted = true;
        if (!planted && m.attackers == 0) return new Result(Side.DEFENDERS, Reason.ATTACKERS_DEAD);
        if (m.defenders == 0) return new Result(Side.ATTACKERS, Reason.DEFENDERS_DEAD);
        if (!planted && m.timeUp) return new Result(Side.DEFENDERS, Reason.TIME);
        return null;
    }
}
