package com.pintland.hottrident.game;

public enum LeaveMode {
    /** /ht leave: restore and send back to where they were before joining. */
    COMMAND,
    /** Disconnect: restore (player data is saved after the quit event). */
    QUIT,
    /** Another plugin/command teleported them away: restore but keep their new location. */
    EXTERNAL
}
