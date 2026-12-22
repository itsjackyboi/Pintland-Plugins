package com.pintland.minigameshub.api;

/** Why a player dropped out of a running match. */
public enum LeaveReason {
    /** They typed /minigames leave. */
    LEFT,
    /** They logged off and didn't come back in time. */
    DISCONNECTED
}
