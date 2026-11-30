package com.pintland.minigames;

import java.util.List;

/**
 * Phase 2 placeholder. Not implemented and not wired in.
 *
 * Plan: an implementation (e.g. one that polls the games' score backend) would be
 * created in PintlandMinigamesPlugin#onEnable. A sign updater would then call
 * getTopScores(game.id(), n) on a slow async timer and write the results to a sign
 * stored next to each trigger point in games.yml. Keys are always Game#id().
 */
public interface ScoreService {

    List<ScoreEntry> getTopScores(String gameId, int limit);

    void submitScore(String gameId, String playerName, long score);

    record ScoreEntry(String playerName, long score) {
    }
}
