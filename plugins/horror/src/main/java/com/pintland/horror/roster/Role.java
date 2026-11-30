package com.pintland.horror.roster;

import java.util.Locale;

public enum Role {
    /** A survivor. Gets the fear effects. */
    PLAYER,
    /** Gets a class and is never told anything except through hotbar items. */
    KILLER;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Null when the text is not a role. */
    public static Role parse(String text) {
        for (Role role : values()) {
            if (role.key().equalsIgnoreCase(text)) {
                return role;
            }
        }
        return null;
    }
}
