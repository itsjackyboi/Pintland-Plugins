package com.pintland.log.server.scrap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The achievements read from achievements.yml. Pure data (no Bukkit), so it is unit-tested.
 *
 * <p>{@code count} in the file is a number, {@code all} or {@code half}; "all" and "half" are
 * turned into a number later, once the size of the thing being counted is known (every sketch
 * look, every flower, every place on the server...).
 */
public final class AchievementDefs {

    public enum Tier { EASY, MEDIUM, HARD, DEDICATED }

    /** One achievement. {@code count} is -1 for "all", -2 for "half", else the number. */
    public record Def(String id, Tier tier, String cat, String name, String how, String reward, String type, int count,
                      String arg, List<String> unlocks, boolean yours) {

        /** The number needed, given how many there are to collect (for "all" and "half"). */
        public int need(int total) {
            if (count == -1) {
                return Math.max(1, total);
            }
            if (count == -2) {
                return Math.max(1, (total + 1) / 2);
            }
            return Math.max(1, count);
        }
    }

    private final List<Def> all;

    private AchievementDefs(List<Def> all) {
        this.all = List.copyOf(all);
    }

    public List<Def> all() {
        return all;
    }

    public Def get(String id) {
        for (Def d : all) {
            if (d.id().equals(id)) {
                return d;
            }
        }
        return null;
    }

    /** Parse the YAML tree ({@code achievements:} list of maps). Bad rows are skipped and reported. */
    public static AchievementDefs parse(Object yaml, List<String> problems) {
        List<Def> out = new ArrayList<>();
        Object list = yaml instanceof Map<?, ?> m ? m.get("achievements") : null;
        if (!(list instanceof List<?> rows)) {
            problems.add("achievements.yml has no 'achievements:' list");
            return new AchievementDefs(out);
        }
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> r)) {
                continue;
            }
            String id = str(r.get("id"));
            if (id.isEmpty() || out.stream().anyMatch(d -> d.id().equals(id))) {
                problems.add("skipped an achievement with a missing or repeated id: " + id);
                continue;
            }
            Tier tier;
            try {
                tier = Tier.valueOf(str(r.get("tier")).toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                tier = Tier.MEDIUM;
            }
            Map<?, ?> trig = r.get("trigger") instanceof Map<?, ?> t ? t : Map.of();
            String type = str(trig.get("type"));
            if (type.isEmpty()) {
                problems.add(id + ": no trigger type");
                continue;
            }
            Object c = trig.get("count");
            int count = c instanceof Number n ? n.intValue() : "all".equals(str(c)) ? -1 : "half".equals(str(c)) ? -2 : 1;
            String arg = str(trig.containsKey("category") ? trig.get("category")
                    : trig.containsKey("section") ? trig.get("section") : trig.get("flag"));
            List<String> unlocks = new ArrayList<>();
            if (r.get("unlocks") instanceof List<?> u) {
                u.forEach(x -> unlocks.add(str(x)));
            }
            out.add(new Def(id, tier, str(r.get("cat")), str(r.get("name")).isEmpty() ? id : str(r.get("name")), str(r.get("how")),
                    str(r.get("reward")), type, count, arg, unlocks, Boolean.TRUE.equals(r.get("yours"))));
        }
        return new AchievementDefs(out);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    /** Longest run of consecutive ISO dates (yyyy-mm-dd) in a set: the "days in a row" streak. */
    public static int longestStreak(java.util.Collection<String> isoDays) {
        List<java.time.LocalDate> days = new ArrayList<>();
        for (String s : isoDays) {
            try {
                days.add(java.time.LocalDate.parse(s));
            } catch (java.time.format.DateTimeParseException ignored) {
                // not a date key
            }
        }
        days.sort(null);
        int best = 0, run = 0;
        java.time.LocalDate prev = null;
        for (java.time.LocalDate d : days) {
            run = prev != null && prev.plusDays(1).equals(d) ? run + 1 : prev != null && prev.equals(d) ? run : 1;
            best = Math.max(best, run);
            prev = d;
        }
        return best;
    }

    /** Which unlock groups a player has: the free starter set plus everything their achievements unlock. */
    public Map<String, String> unlockedGroups(java.util.Set<String> earned) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("starter", "");
        for (Def d : all) {
            if (earned.contains(d.id())) {
                d.unlocks().forEach(g -> out.putIfAbsent(g, d.id()));
            }
        }
        return out;
    }
}
