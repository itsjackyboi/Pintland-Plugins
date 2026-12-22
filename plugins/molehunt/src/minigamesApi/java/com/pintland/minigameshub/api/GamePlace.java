package com.pintland.minigameshub.api;

/** The kinds of place a match can be played in. */
public enum GamePlace {
    /** A town from the minigames hub's config. Nothing in it can be built, broken or opened, and nobody can leave it. */
    TOWN,
    /** A random spot in the wild. */
    WILD
}
