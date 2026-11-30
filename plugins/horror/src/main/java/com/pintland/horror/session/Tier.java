package com.pintland.horror.session;

/** How close the nearest killer is to a survivor, from no killer in range to Imminent. */
public enum Tier {
    NONE, FAR, MID, CLOSE, IMMINENT;

    public boolean atLeast(Tier other) {
        return ordinal() >= other.ordinal();
    }
}
