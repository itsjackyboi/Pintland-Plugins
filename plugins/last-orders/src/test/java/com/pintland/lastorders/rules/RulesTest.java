package com.pintland.lastorders.rules;

import com.pintland.lastorders.rules.Round.Moment;
import com.pintland.lastorders.rules.Round.Reason;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RulesTest {

    private static Round planted() {
        Round r = new Round();
        assertNull(r.settle(new Moment(false, false, true, 2, 2, false)));
        assertTrue(r.planted());
        return r;
    }

    private static void ends(Round r, Moment m, Side winner, Reason why) {
        assertEquals(new Round.Result(winner, why), r.settle(m));
    }

    @Test
    void everyWayToWin() {
        ends(planted(), new Moment(true, false, false, 2, 2, false), Side.DEFENDERS, Reason.DEFUSED);
        ends(planted(), new Moment(false, true, false, 2, 2, false), Side.ATTACKERS, Reason.WENT_OFF);
        ends(new Round(), new Moment(false, false, false, 0, 1, false), Side.DEFENDERS, Reason.ATTACKERS_DEAD);
        ends(new Round(), new Moment(false, false, false, 1, 0, false), Side.ATTACKERS, Reason.DEFENDERS_DEAD);
        ends(new Round(), new Moment(false, false, false, 1, 1, true), Side.DEFENDERS, Reason.TIME);
        ends(planted(), new Moment(false, false, false, 1, 0, false), Side.ATTACKERS, Reason.DEFENDERS_DEAD);
    }

    @Test
    void deadAttackersStillWinAfterAPlant() {
        Round r = planted();
        assertNull(r.settle(new Moment(false, false, false, 0, 2, true)), "neither the clock nor their death counts now");
        ends(r, new Moment(false, true, false, 0, 2, true), Side.ATTACKERS, Reason.WENT_OFF);
    }

    @Test
    void sameMoment() {
        ends(planted(), new Moment(true, true, false, 0, 0, true), Side.DEFENDERS, Reason.DEFUSED);
        ends(planted(), new Moment(false, true, false, 0, 0, true), Side.ATTACKERS, Reason.WENT_OFF);
        Round lastSecond = new Round();
        assertNull(lastSecond.settle(new Moment(false, false, true, 1, 1, true)), "a plant beats the clock");
        Round lastBreath = new Round();
        assertNull(lastBreath.settle(new Moment(false, false, true, 0, 1, false)), "and the planter's own death");
        ends(new Round(), new Moment(false, false, false, 0, 0, true), Side.DEFENDERS, Reason.ATTACKERS_DEAD);
        ends(new Round(), new Moment(false, false, false, 1, 0, true), Side.ATTACKERS, Reason.DEFENDERS_DEAD);
    }

    @Test
    void sidesSwapOnceAndTheDeciderIsDrawn() {
        int[] attackedLast = new int[2];
        for (int seed = 0; seed < 200; seed++) {
            Score s = new Score(5, 4, new Random(seed));
            int first = -1;
            for (int i = 1; i <= 8; i++) {
                s.nextRound();
                assertFalse(s.decider());
                if (i == 1) first = s.team(Side.ATTACKERS);
                assertEquals(i <= 4 ? first : 1 - first, s.team(Side.ATTACKERS));
                assertEquals(i == 5, s.justSwapped());
                s.win(i % 2);
                assertEquals(-1, s.winner());
            }
            s.nextRound();
            assertTrue(s.decider());
            attackedLast[s.team(Side.ATTACKERS)]++;
            s.win(1);
            assertEquals(1, s.winner());
        }
        assertTrue(attackedLast[0] > 60 && attackedLast[1] > 60);
    }

    @Test
    void alertsDontRepeatWithinTheQuietTime() {
        Alert a = new Alert(60);
        UUID p = UUID.randomUUID(), q = UUID.randomUUID();
        assertTrue(a.busy(p, 0));
        assertFalse(a.busy(p, 1), "it's on the screen already");
        assertTrue(a.stopped(p));
        assertFalse(a.stopped(p));
        assertFalse(a.busy(p, 20), "again so soon");
        assertTrue(a.busy(q, 25), "somebody else is news");
        assertTrue(a.stopped(q));
        assertTrue(a.busy(p, 60), "still at it after the quiet time: that's a real one");
    }

    @Test
    void bestPlayer() {
        Tally a = new Tally("a"), b = new Tally("b"), c = new Tally("c");
        Tally.Points points = new Tally.Points(2, 2, 3);
        assertNull(Tally.best(List.of(a, b), points));
        a.kills = 3;
        b.kills = 1;
        b.defuses = 2;
        assertSame(b, Tally.best(List.of(a, b, c), points));
        a.kills = 4;
        b.deaths = 2;
        a.deaths = 3;
        assertSame(b, Tally.best(List.of(a, b), points), "as many points, fewer deaths");
    }
}
