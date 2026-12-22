package com.pintland.krunker.rules;

/** The style players vote on together with the mode. */
public enum Style {
    NORMAL, ENHANCED;

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
