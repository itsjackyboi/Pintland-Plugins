package com.pintland.econ.wage;

import java.util.Locale;
import java.util.UUID;

/**
 * Who pays a wage: a player (by UUID, name kept for display) or a town treasury.
 * Stored in wages.yml as "player:&lt;uuid&gt;" or "town:&lt;id&gt;".
 */
public record Payer(UUID playerId, String playerName, String townId) {

    public static Payer player(UUID id, String name) {
        return new Payer(id, name, null);
    }

    public static Payer town(String townId) {
        return new Payer(null, null, townId.toLowerCase(Locale.ROOT));
    }

    public boolean isTown() {
        return townId != null;
    }

    public String serialize() {
        return isTown() ? "town:" + townId : "player:" + playerId;
    }

    /** Parses the stored form. Returns null if malformed. */
    public static Payer parse(String stored, String nameHint) {
        if (stored == null) {
            return null;
        }
        if (stored.startsWith("town:") && stored.length() > 5) {
            return town(stored.substring(5));
        }
        if (stored.startsWith("player:")) {
            try {
                return player(UUID.fromString(stored.substring(7)), nameHint == null ? "?" : nameHint);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return null;
    }

    public String describe() {
        return isTown() ? "town " + townId : playerName;
    }
}
