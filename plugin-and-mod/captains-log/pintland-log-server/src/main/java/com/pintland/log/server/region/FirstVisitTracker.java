package com.pintland.log.server.region;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Works out which regions a player has just walked into for the first time.
 *
 * <p>Pure logic, no WorldGuard or Bukkit types, so it is unit tested. The listener feeds it the
 * set of region ids at the player's position; it returns the ones that are new to that player.
 * The database's {@code seen} table remains the real record (it dedupes again), this class only
 * avoids a database hit on every step.
 */
public final class FirstVisitTracker {

    private final List<Pattern> ignore;
    private final Map<String, String> displayNames;
    private final Map<String, Set<String>> lastRegions = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> seen = new ConcurrentHashMap<>();

    public FirstVisitTracker(List<String> ignorePatterns, Map<String, String> displayNames) {
        this.ignore = ignorePatterns.stream().map(Pattern::compile).toList();
        this.displayNames = displayNames;
    }

    /** Load what the player has already discovered (from the database) when they join. */
    public void loadSeen(String player, Set<String> regionIds) {
        Set<String> set = ConcurrentHashMap.newKeySet();
        set.addAll(regionIds);
        seen.put(player, set);
    }

    public boolean isLoaded(String player) {
        return seen.containsKey(player);
    }

    public void forget(String player) {
        seen.remove(player);
        lastRegions.remove(player);
    }

    /**
     * Called whenever the player's region set may have changed.
     *
     * @return region ids that are both newly entered and never seen before. Each id is returned
     *         at most once per player, even if called again before the database confirms it.
     */
    public Set<String> update(String player, Set<String> regionsHere) {
        return update(player, regionsHere, true);
    }

    /**
     * @param tracked false while the player is in a game mode that does not count as travel
     *                (creative, by default). Nothing is recorded and the player's position is
     *                forgotten, so switching to survival inside a new region counts as arriving
     *                there, and the first visit is never used up by a creative fly-by.
     */
    public Set<String> update(String player, Set<String> regionsHere, boolean tracked) {
        if (!tracked) {
            lastRegions.remove(player);
            return Set.of();
        }
        Set<String> known = seen.get(player);
        Set<String> previous = lastRegions.getOrDefault(player, Set.of());
        Set<String> current = new HashSet<>();
        for (String id : regionsHere) {
            if (!isIgnored(id)) {
                current.add(id);
            }
        }
        if (known == null) {
            // Not loaded yet. Do not remember these regions as "already here", or a player who
            // logged in standing inside a new region would never get its first-visit entry.
            return Set.of();
        }
        lastRegions.put(player, current);
        Set<String> fresh = new HashSet<>();
        for (String id : current) {
            if (!previous.contains(id) && known.add(id)) {
                fresh.add(id);
            }
        }
        return fresh;
    }

    public boolean isIgnored(String regionId) {
        for (Pattern p : ignore) {
            if (p.matcher(regionId).find()) {
                return true;
            }
        }
        return false;
    }

    /** "rum_ridge" becomes "Rum Ridge" unless config gives a name. */
    public String displayName(String regionId) {
        String configured = displayNames.get(regionId);
        if (configured != null) {
            return configured;
        }
        StringBuilder sb = new StringBuilder();
        for (String word : regionId.replace('-', '_').split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
        }
        return sb.isEmpty() ? regionId : sb.toString();
    }
}
