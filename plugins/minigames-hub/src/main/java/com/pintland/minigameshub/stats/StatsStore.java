package com.pintland.minigameshub.stats;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * stats.yml on the server: the current round's finished games, and a summary of every past round.
 * A round carries on across sessions and restarts until it reaches games-per-round.
 */
public final class StatsStore {

    /** One finished game. */
    public record GameResult(String game, long time, List<UUID> players, List<UUID> winners,
                             Map<UUID, Integer> kills, Map<UUID, Integer> deaths) {}

    /** One player's totals in a round. */
    public record Line(UUID id, String name, int played, int wins, int kills, int deaths) {}

    /** A finished round. */
    public record RoundSummary(int round, long finished, int games, List<String> champions, int wins,
                               List<String> topKillers, int kills, List<String> mostDeaths, int deaths) {}

    /** Wins first, then kills, then fewest deaths. */
    public static final Comparator<Line> RANKING = Comparator.comparingInt(Line::wins).reversed()
            .thenComparing(Comparator.comparingInt(Line::kills).reversed())
            .thenComparingInt(Line::deaths)
            .thenComparing(Line::name, String.CASE_INSENSITIVE_ORDER);

    private final File file;
    private final Logger log;
    private int round = 1;
    private final List<GameResult> games = new ArrayList<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final List<RoundSummary> history = new ArrayList<>();

    public StatsStore(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "stats.yml");
        this.log = log;
        load();
    }

    public int round() {
        return round;
    }

    public int gamesPlayed() {
        return games.size();
    }

    public List<GameResult> games() {
        return List.copyOf(games);
    }

    public List<RoundSummary> history() {
        return List.copyOf(history);
    }

    public String name(UUID id) {
        return names.getOrDefault(id, id.toString().substring(0, 8));
    }

    public void record(GameResult result, Map<UUID, String> playerNames) {
        games.add(result);
        names.putAll(playerNames);
        save();
    }

    /** Totals per player for the current round, best first. */
    public List<Line> standings() {
        Map<UUID, int[]> t = new LinkedHashMap<>(); // played, wins, kills, deaths
        for (GameResult g : games) {
            for (UUID id : g.players()) t.computeIfAbsent(id, k -> new int[4])[0]++;
            for (UUID id : g.winners()) t.computeIfAbsent(id, k -> new int[4])[1]++;
            g.kills().forEach((id, n) -> t.computeIfAbsent(id, k -> new int[4])[2] += n);
            g.deaths().forEach((id, n) -> t.computeIfAbsent(id, k -> new int[4])[3] += n);
        }
        List<Line> lines = new ArrayList<>();
        t.forEach((id, v) -> lines.add(new Line(id, name(id), v[0], v[1], v[2], v[3])));
        lines.sort(RANKING);
        return lines;
    }

    /** Closes the current round, stores its summary and starts the next one. */
    public RoundSummary finishRound(List<Line> champions, List<Line> topKillers, List<Line> mostDeaths) {
        RoundSummary s = new RoundSummary(round, System.currentTimeMillis(), games.size(),
                names(champions), champions.isEmpty() ? 0 : champions.get(0).wins(),
                names(topKillers), topKillers.isEmpty() ? 0 : topKillers.get(0).kills(),
                names(mostDeaths), mostDeaths.isEmpty() ? 0 : mostDeaths.get(0).deaths());
        history.add(s);
        round++;
        games.clear();
        save();
        return s;
    }

    /** Throws the current round's games away (round number stays). */
    public void resetRound() {
        games.clear();
        save();
    }

    private static List<String> names(Collection<Line> lines) {
        return lines.stream().map(Line::name).toList();
    }

    // ------------------------------------------------------------------ file

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        round = Math.max(1, y.getInt("round", 1));
        ConfigurationSection n = y.getConfigurationSection("names");
        if (n != null) for (String k : n.getKeys(false)) {
            UUID id = uuid(k);
            if (id != null) names.put(id, n.getString(k));
        }
        for (Map<?, ?> m : y.getMapList("games")) {
            try {
                games.add(new GameResult(String.valueOf(m.get("game")), ((Number) m.get("time")).longValue(),
                        uuids(m.get("players")), uuids(m.get("winners")), counts(m.get("kills")), counts(m.get("deaths"))));
            } catch (RuntimeException e) {
                log.warning("Skipped a broken game entry in stats.yml: " + e);
            }
        }
        for (Map<?, ?> m : y.getMapList("history")) {
            try {
                history.add(new RoundSummary(num(m.get("round")), ((Number) m.get("finished")).longValue(),
                        num(m.get("games")), strings(m.get("champions")), num(m.get("wins")),
                        strings(m.get("top-killers")), num(m.get("kills")),
                        strings(m.get("most-deaths")), num(m.get("deaths"))));
            } catch (RuntimeException e) {
                log.warning("Skipped a broken history entry in stats.yml: " + e);
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Minigame stats. Written by the plugin; edit only while the server is off."));
        y.set("round", round);
        List<Map<String, Object>> g = new ArrayList<>();
        for (GameResult r : games) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("game", r.game());
            m.put("time", r.time());
            m.put("players", strs(r.players()));
            m.put("winners", strs(r.winners()));
            m.put("kills", strMap(r.kills()));
            m.put("deaths", strMap(r.deaths()));
            g.add(m);
        }
        y.set("games", g);
        List<Map<String, Object>> h = new ArrayList<>();
        for (RoundSummary s : history) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("round", s.round());
            m.put("finished", s.finished());
            m.put("games", s.games());
            m.put("champions", s.champions());
            m.put("wins", s.wins());
            m.put("top-killers", s.topKillers());
            m.put("kills", s.kills());
            m.put("most-deaths", s.mostDeaths());
            m.put("deaths", s.deaths());
            h.add(m);
        }
        y.set("history", h);
        names.forEach((id, name) -> y.set("names." + id, name));
        try {
            y.save(file);
        } catch (IOException e) {
            log.log(Level.SEVERE, "Couldn't save stats.yml", e);
        }
    }

    private static List<String> strs(List<UUID> ids) {
        return ids.stream().map(UUID::toString).toList();
    }

    private static Map<String, Integer> strMap(Map<UUID, Integer> m) {
        Map<String, Integer> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k.toString(), v));
        return out;
    }

    private static UUID uuid(Object o) {
        try {
            return UUID.fromString(String.valueOf(o));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<UUID> uuids(Object o) {
        List<UUID> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) {
            UUID id = uuid(x);
            if (id != null) out.add(id);
        }
        return out;
    }

    private static Map<UUID, Integer> counts(Object o) {
        Map<UUID, Integer> out = new HashMap<>();
        if (o instanceof Map<?, ?> m) m.forEach((k, v) -> {
            UUID id = uuid(k);
            if (id != null && v instanceof Number n) out.put(id, n.intValue());
        });
        if (o instanceof ConfigurationSection s) for (String k : s.getKeys(false)) {
            UUID id = uuid(k);
            if (id != null) out.put(id, s.getInt(k));
        }
        return out;
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) out.add(String.valueOf(x));
        return out;
    }

    private static int num(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }
}
