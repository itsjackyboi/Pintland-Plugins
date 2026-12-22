package com.pintland.krunker.rules;

import com.pintland.krunker.rules.MatchEvents.FlagState;
import com.pintland.krunker.rules.modes.Bounty;
import com.pintland.krunker.rules.modes.CaptureTheFlag;
import com.pintland.krunker.rules.modes.FreeForAll;
import com.pintland.krunker.rules.modes.GunGame;
import com.pintland.krunker.rules.modes.KillConfirmed;
import com.pintland.krunker.rules.modes.KingOfTheHill;
import com.pintland.krunker.rules.modes.LastTeamStanding;
import com.pintland.krunker.rules.modes.OneInTheChamber;
import com.pintland.krunker.rules.modes.TeamDeathmatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static com.pintland.krunker.rules.Side.Team.BLUE;
import static com.pintland.krunker.rules.Side.Team.RED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModesTest {

    static List<ModeType> all() {
        return ModeCatalog.ALL;
    }

    // ---- every mode ----

    @ParameterizedTest
    @MethodSource("all")
    void endsWhenOnlyOneSideIsLeft(ModeType type) {
        Recorder r = new Recorder(type, 6);
        Side survivor = r.match.side(r.p(0));
        for (UUID id : r.players) {
            if (!r.match.side(id).equals(survivor)) r.match.left(id);
        }
        assertEquals(1, r.outcomes.size());
        assertEquals(survivor, r.winner());
    }

    @ParameterizedTest
    @MethodSource("all")
    void carriesOnAfterOneQuitter(ModeType type) {
        Recorder r = new Recorder(type, type.minPlayers() + 1);
        r.match.left(r.p(0));
        assertTrue(r.match.playing());
        r.match.left(r.p(0));
        assertTrue(r.match.playing(), "leaving twice is harmless");
    }

    @ParameterizedTest
    @MethodSource("all")
    void nobodyScoringIsADraw(ModeType type) {
        Recorder r = new Recorder(type, type.minPlayers());
        r.seconds(3600);
        assertEquals(List.of(Outcome.DRAW), r.outcomes);
        assertEquals(type != LastTeamStanding.TYPE, r.log.contains("sudden death"));
    }

    /** Random play with quitters: always ends exactly once, and nothing happens afterwards. */
    @ParameterizedTest
    @MethodSource("all")
    void randomMatchesAlwaysEndOnce(ModeType type) {
        for (long seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            Recorder r = new Recorder(type, type.defaults(), type.minPlayers() + random.nextInt(13 - type.minPlayers()), seed);
            for (int second = 0; second < 2000; second++) {
                UUID a = r.p(random.nextInt(r.players.size())), b = r.p(random.nextInt(r.players.size()));
                if (random.nextInt(3) == 0) r.match.killed(new Kill(a, random.nextInt(8) == 0 ? null : b, "wooden_sword", random.nextBoolean()));
                if (random.nextInt(4) == 0) r.match.touched(b, new Objective.Tag(r.lastTag));
                if (random.nextInt(4) == 0) r.match.touched(b, new Objective.Flag(random.nextBoolean() ? RED : BLUE));
                if (random.nextInt(4) == 0) r.match.touched(b, new Objective.Base(random.nextBoolean() ? RED : BLUE));
                if (random.nextInt(200) == 0) r.match.left(a);
                r.hill.clear();
                if (random.nextBoolean()) r.hill.add(b);
                r.match.second();
            }
            assertEquals(1, r.outcomes.size(), type.id() + " seed " + seed);
            assertTrue(r.match.active().containsAll(r.outcomes.getFirst().winners()));
            int deaths = r.deaths.size();
            r.kill(r.p(0), r.p(1));
            assertEquals(deaths, r.deaths.size(), "no kills after the end");
        }
    }

    // ---- shared rules ----

    @Test
    void ownAndTeamKillsGiveNoCredit() {
        Recorder ffa = new Recorder(FreeForAll.TYPE, 2);
        ffa.kill(ffa.p(0), ffa.p(0));
        assertNull(ffa.deaths.getFirst().killer());
        assertEquals(0, ffa.match.score(ffa.match.side(ffa.p(0))));

        Recorder tdm = new Recorder(TeamDeathmatch.TYPE, 4);
        tdm.kill(tdm.on(RED, 0), tdm.on(RED, 1));
        assertNull(tdm.deaths.getFirst().killer());
        assertEquals(0, tdm.match.score(RED));
    }

    @Test
    void suddenDeathNextPointWins() {
        Recorder r = new Recorder(FreeForAll.TYPE, 3);
        r.kill(r.p(0), r.p(2));
        r.kill(r.p(1), r.p(2));
        r.seconds(300);
        assertEquals(Match.Phase.SUDDEN_DEATH, r.match.phase());
        r.kill(r.p(2), r.p(0)); // catches up to 1: joins the tie, doesn't win
        assertTrue(r.match.playing());
        r.kill(r.p(1), r.p(0));
        assertEquals(r.match.side(r.p(1)), r.winner());
    }

    @Test
    void leaderWinsOnTime() {
        Recorder r = new Recorder(TeamDeathmatch.TYPE, 5);
        r.kill(r.on(BLUE, 0), r.on(RED, 0));
        r.seconds(299);
        assertTrue(r.match.playing());
        r.seconds(1);
        assertEquals(BLUE, r.winner());
        assertEquals(r.match.members(BLUE), r.match.outcome().winners());
    }

    @Test
    void offersOnlyFittingModes() {
        Random random = new Random(1);
        for (int count = 2; count <= 12; count++) {
            Set<ModeType> seen = new HashSet<>();
            for (int i = 0; i < 200; i++) {
                List<ModeType> offer = ModeCatalog.offer(ModeCatalog.ALL, count, 3, random);
                assertEquals(3, new HashSet<>(offer).size());
                seen.addAll(offer);
            }
            assertEquals(count < 3 ? 4 : count < 4 ? 5 : 9, seen.size());
            for (ModeType t : seen) assertTrue(t.minPlayers() <= count);
        }
    }

    @Test
    void teamsAreEvenAndSmallerTeamRespawnsFaster() {
        for (int count = 4; count <= 12; count++) {
            Recorder r = new Recorder(TeamDeathmatch.TYPE, count);
            assertTrue(Math.abs(r.match.members(RED).size() - r.match.members(BLUE).size()) <= 1);
        }
        assertEquals(80, Teams.respawnTicks(80, 3, 3));
        assertEquals(80, Teams.respawnTicks(80, 3, 2));
        assertEquals(53, Teams.respawnTicks(80, 2, 3));
        assertEquals(40, Teams.respawnTicks(80, 1, 6));
    }

    @Test
    void killCreditExpires() {
        KillCredit credit = new KillCredit(160);
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        credit.hit(a, b, "mace", 100);
        assertEquals(b, credit.take(a, 260).attacker());
        assertNull(credit.take(a, 260), "used up");
        credit.hit(a, b, "mace", 100);
        assertNull(credit.take(a, 261));
        credit.hit(a, b, "mace", 300);
        credit.forget(b);
        assertNull(credit.take(a, 301));
    }

    // ---- one by one ----

    @Test
    void ffaEndsAtTwenty() {
        Recorder r = new Recorder(FreeForAll.TYPE, 2);
        for (int i = 0; i < 20; i++) r.kill(r.p(0), r.p(1));
        assertEquals(Set.of(r.p(0)), r.match.outcome().winners());
        assertEquals(20, r.deaths.size());
    }

    @Test
    void gunGameNeedsAMeleeKillWithTheLastWeapon() {
        Recorder r = new Recorder(GunGame.TYPE, 2);
        for (int i = 0; i < 7; i++) r.kill(r.p(0), r.p(1));
        assertEquals(7, r.levels.get(r.p(0)));
        r.match.killed(new Kill(r.p(1), r.p(0), "trident", false));
        r.match.killed(new Kill(r.p(1), r.p(0), "mace", true));
        assertTrue(r.match.playing());
        r.match.killed(new Kill(r.p(1), r.p(0), "wooden_sword", true));
        assertEquals(r.match.side(r.p(0)), r.winner());
    }

    @Test
    void gunGameFurthestWeaponWinsOnTime() {
        Recorder r = new Recorder(GunGame.TYPE, 3);
        r.kill(r.p(1), r.p(0));
        r.seconds(300);
        assertEquals(r.match.side(r.p(1)), r.winner());
    }

    @Test
    void hillOnlyScoresWhenHeldAlone() {
        Recorder solo = new Recorder(KingOfTheHill.TYPE, 3);
        assertFalse(solo.match.teams());
        solo.hill.add(solo.p(0));
        solo.seconds(5);
        solo.hill.add(solo.p(1));
        solo.seconds(5);
        assertEquals(5, solo.match.score(solo.match.side(solo.p(0))));
        solo.seconds(50);
        assertEquals(List.of("hill 0", "hill 1"), solo.log);

        Recorder teams = new Recorder(KingOfTheHill.TYPE, 4);
        assertTrue(teams.match.teams());
        teams.hill.addAll(teams.match.members(RED));
        teams.seconds(90);
        assertEquals(RED, teams.winner(), "two teammates still score 1 a second");
        assertEquals(90, teams.match.score(RED));
    }

    @Test
    void chamberGivesArrowsAndRemovesPlayersAfterThreeDeaths() {
        Recorder r = new Recorder(OneInTheChamber.TYPE, 3);
        r.kill(r.p(0), r.p(1));
        r.kill(null, r.p(1));
        assertTrue(r.match.canRespawn(r.p(1)));
        r.kill(r.p(0), r.p(1));
        assertFalse(r.match.canRespawn(r.p(1)));
        assertEquals(List.of("arrow", "arrow", "out"), r.log);
        r.kill(r.p(1), r.p(2)); // an arrow still in the air: kills, but p1 stays out
        for (int i = 0; i < 2; i++) r.kill(r.p(0), r.p(2));
        assertEquals(r.match.side(r.p(0)), r.winner());
    }

    @Test
    void chamberTimeUpMostLivesThenKills() {
        Recorder lives = new Recorder(OneInTheChamber.TYPE, 3);
        lives.kill(lives.p(0), lives.p(1));
        lives.kill(lives.p(0), lives.p(1));
        lives.kill(null, lives.p(0));
        lives.seconds(300);
        assertEquals(lives.match.side(lives.p(2)), lives.winner());

        Recorder kills = new Recorder(OneInTheChamber.TYPE, 3);
        kills.kill(kills.p(0), kills.p(1));
        kills.seconds(300);
        assertEquals(kills.match.side(kills.p(0)), kills.winner());
    }

    @Test
    void bountyTargetsAndPoints() {
        Recorder r = new Recorder(Bounty.TYPE, 5);
        assertEquals(5, new HashSet<>(r.targets.values()).size(), "everyone is hunted once at the start");
        r.targets.forEach((hunter, target) -> assertNotEquals(hunter, target));
        UUID hunter = r.p(0), target = r.targets.get(hunter);
        r.kill(hunter, target);
        assertEquals(3, r.match.score(r.match.side(hunter)));
        assertNotEquals(target, r.targets.get(hunter));
        UUID kept = r.targets.get(hunter);
        UUID other = r.players.stream().filter(p -> !p.equals(hunter) && !p.equals(kept)).findFirst().orElseThrow();
        r.kill(hunter, other);
        assertEquals(4, r.match.score(r.match.side(hunter)));
        assertEquals(kept, r.targets.get(hunter));
        r.match.left(kept);
        assertNotEquals(kept, r.targets.get(hunter));
        assertNotEquals(hunter, r.targets.get(hunter));
    }

    @Test
    void tagsScoreOrDenyOnce() {
        Recorder r = new Recorder(KillConfirmed.TYPE, 4);
        UUID red = r.on(RED, 0), blue = r.on(BLUE, 0);
        r.kill(red, blue);
        assertEquals(0, r.match.score(RED));
        r.match.touched(red, new Objective.Tag(r.lastTag));
        r.match.touched(red, new Objective.Tag(r.lastTag));
        assertEquals(1, r.match.score(RED));
        r.kill(red, blue);
        r.match.touched(r.on(BLUE, 1), new Objective.Tag(r.lastTag));
        r.match.touched(red, new Objective.Tag(r.lastTag));
        assertEquals(1, r.match.score(RED));
        assertEquals(List.of("tag", "denied"), r.log);
    }

    @Test
    void flagRules() {
        Recorder r = new Recorder(CaptureTheFlag.TYPE, 4);
        CaptureTheFlag ctf = (CaptureTheFlag) r.match.mode();
        UUID red = r.on(RED, 0), red2 = r.on(RED, 1), blue = r.on(BLUE, 0);
        r.match.touched(red, new Objective.Flag(RED));
        assertEquals(FlagState.HOME, ctf.state(RED), "you can't take your own flag");
        r.match.touched(red, new Objective.Flag(BLUE));
        assertTrue(ctf.isCarrier(red));
        r.match.touched(red2, new Objective.Flag(BLUE));
        assertFalse(ctf.isCarrier(red2));

        r.match.touched(blue, new Objective.Flag(RED));
        r.match.touched(red, new Objective.Base(RED));
        assertEquals(0, r.match.score(RED), "own flag must be home");
        r.kill(red2, blue);
        assertEquals(FlagState.DROPPED, ctf.state(RED));
        r.match.touched(red2, new Objective.Flag(RED));
        assertEquals(FlagState.HOME, ctf.state(RED));
        r.match.touched(red, new Objective.Base(BLUE));
        assertEquals(0, r.match.score(RED), "wrong base");
        r.match.touched(red, new Objective.Base(RED));
        assertEquals(1, r.match.score(RED));
        assertEquals(FlagState.HOME, ctf.state(BLUE));

        r.match.touched(red, new Objective.Flag(BLUE));
        r.match.left(red);
        assertEquals(FlagState.DROPPED, ctf.state(BLUE), "a quitter drops the flag");
        r.seconds(14);
        assertEquals(FlagState.DROPPED, ctf.state(BLUE));
        r.seconds(1);
        assertEquals(FlagState.HOME, ctf.state(BLUE));
    }

    @Test
    void lastTeamStandingRounds() {
        Recorder r = new Recorder(LastTeamStanding.TYPE, 4);
        UUID red = r.on(RED, 0);
        for (int round = 1; round <= 3; round++) {
            r.kill(red, r.on(BLUE, 0));
            assertFalse(r.match.canRespawn(r.on(BLUE, 0)));
            r.kill(red, r.on(BLUE, 1));
            if (round < 3) {
                int deaths = r.deaths.size();
                r.kill(r.on(BLUE, 0), red);
                assertEquals(deaths, r.deaths.size(), "nobody dies between rounds");
                r.seconds(5);
            }
        }
        assertEquals(RED, r.winner());
    }

    @Test
    void lastTeamStandingQuitterEndsTheRoundAndTimeoutsCount() {
        Recorder r = new Recorder(LastTeamStanding.TYPE, 4);
        r.kill(r.on(RED, 0), r.on(BLUE, 0));
        r.match.left(r.on(BLUE, 1));
        assertEquals(1, r.match.score(RED));
        assertTrue(r.match.playing());

        Recorder slow = new Recorder(LastTeamStanding.TYPE, 4);
        slow.kill(slow.on(RED, 0), slow.on(BLUE, 0));
        slow.seconds(120);
        assertEquals(1, slow.match.score(RED));
    }
}
