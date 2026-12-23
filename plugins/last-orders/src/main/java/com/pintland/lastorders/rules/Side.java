package com.pintland.lastorders.rules;

/** What a team does this round. */
public enum Side {
    ATTACKERS, DEFENDERS;

    public Side other() {
        return this == ATTACKERS ? DEFENDERS : ATTACKERS;
    }

    /** For the config's keys. */
    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
