package com.pintland.titles.server.card;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Which places each player has had the full card for this session, and when each card last showed.
 *
 * <p>Kept in memory only and cleared when the player leaves, so the first entry of every session shows
 * the full card and later entries that session show the re-entry card. Only players with the mod are
 * ever tracked.
 */
public final class Visits {

    private final Map<UUID, Set<String>> seen = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> lastShown = new ConcurrentHashMap<>();

    public Visits(Plugin plugin) {
    }

    public boolean hasSeen(Player p, String place) {
        return seen.getOrDefault(p.getUniqueId(), Set.of()).contains(place);
    }

    public void markSeen(Player p, String place) {
        seen.computeIfAbsent(p.getUniqueId(), u -> ConcurrentHashMap.newKeySet()).add(place);
    }

    /** Start this player's session over, so the next entry to each place shows the full card again. */
    public void reset(Player p) {
        seen.remove(p.getUniqueId());
        lastShown.remove(p.getUniqueId());
    }

    /** True when a card for this place showed less than {@code seconds} ago. */
    public boolean coolingDown(Player p, String place, int seconds, long now) {
        Long t = lastShown.getOrDefault(p.getUniqueId(), Map.of()).get(place);
        return t != null && now - t < seconds * 1000L;
    }

    public void shown(Player p, String place, long now) {
        lastShown.computeIfAbsent(p.getUniqueId(), u -> new ConcurrentHashMap<>()).put(place, now);
    }

    /** The player left: their session is over. */
    public void forget(Player p) {
        reset(p);
    }
}
