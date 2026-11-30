package com.pintland.log.server.config;

import java.util.Set;

/** What players may customize, and the caps (the "customization" block). */
public record Customization(Set<String> locks, int maxCustomTabs, int maxWordingLength, boolean allowOwnWording,
                            boolean pigmentsNeedItems, int pressMinutes, boolean pressConsumesItem,
                            boolean allowUploads, int maxImageKb, int imageQuotaMb, boolean photoNotes) {
    /** "events.gm" locks one event; "events" locks them all; "wording", "tabs" lock a whole area. */
    public boolean locked(String what) {
        if (locks.contains(what)) {
            return true;
        }
        int dot = what.indexOf('.');
        return dot > 0 && locks.contains(what.substring(0, dot));
    }
}
