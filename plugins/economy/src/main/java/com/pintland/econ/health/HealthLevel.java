package com.pintland.econ.health;

/** How healthy an account is, worst last. Ordinal order matters: higher = worse. */
public enum HealthLevel {
    HEALTHY, WATCH, WARNING, CRITICAL, BANKRUPT;

    public boolean worseThan(HealthLevel other) {
        return other == null || ordinal() > other.ordinal();
    }
}
