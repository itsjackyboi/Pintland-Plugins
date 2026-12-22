package com.pintland.minigameshub.api;

/** A stand-in with the name and the two methods of the minigames hub's own class, so the hub isn't needed for the test. */
public interface Minigame {
    String id();

    String displayName();
}
