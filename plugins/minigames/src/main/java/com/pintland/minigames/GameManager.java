package com.pintland.minigames;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Loads, saves and looks up trigger points in plugins/PintlandMinigames/games.yml.
 *
 * games.yml layout (one section per game, keyed by id):
 *   games:
 *     whack-a-mole:
 *       name: Whack-a-Mole
 *       url: https://example.github.io/whack-a-mole/
 *       world: world
 *       x: 100.5
 *       y: 64.0
 *       z: -20.5
 *       radius: 8      # optional, falls back to config default-radius
 *       paid: false    # optional, monetization hook
 *
 * Saving only writes the known keys of games that were created or changed, and removes
 * sections of deleted games. Any other keys in the file are preserved, so newer fields
 * (e.g. a Phase 2 sign location) survive a save by this version.
 *
 * All file I/O happens on command/startup paths. The proximity task only reads the
 * in-memory per-world snapshot.
 */
public final class GameManager {

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final String ROOT = "games";

    private final File file;
    private final Logger log;

    private YamlConfiguration yaml = new YamlConfiguration();
    private final Map<String, Game> games = new LinkedHashMap<>();

    /** Immutable world name -> games snapshot, swapped whenever games change. Read by the proximity task. */
    private volatile Map<String, List<Game>> byWorld = Map.of();

    public GameManager(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "games.yml");
        this.log = log;
    }

    // ---- Load / save --------------------------------------------------------

    /** (Re)reads games.yml. Invalid entries are skipped with a console warning but left in the file. */
    public void load(int defaultRadius) {
        games.clear();
        yaml = YamlConfiguration.loadConfiguration(file); // empty config if the file doesn't exist yet
        yaml.options().setHeader(List.of(
                "Pintland Minigames trigger points. Keyed by game id.",
                "Edit by hand, then run /minigame reload. See README for the fields."));

        ConfigurationSection root = yaml.getConfigurationSection(ROOT);
        if (root != null) {
            for (String rawId : root.getKeys(false)) {
                ConfigurationSection s = root.getConfigurationSection(rawId);
                Game game = s == null ? null : read(rawId, s, defaultRadius);
                if (game != null) {
                    games.put(game.id(), game);
                }
            }
        }
        rebuildIndex();
        log.info("Loaded " + games.size() + " minigame trigger point(s).");
    }

    private Game read(String rawId, ConfigurationSection s, int defaultRadius) {
        String where = "games.yml entry '" + rawId + "'";
        String id = rawId.toLowerCase(Locale.ROOT);
        if (!isValidId(id)) {
            log.warning(where + ": id must be 1-32 characters of a-z, 0-9, - or _. Skipped.");
            return null;
        }
        String urlError = validateUrl(s.getString("url"));
        if (urlError != null) {
            log.warning(where + ": " + urlError + " Skipped.");
            return null;
        }
        String world = s.getString("world");
        if (world == null || world.isBlank()) {
            log.warning(where + ": missing 'world'. Skipped.");
            return null;
        }
        int radius = s.getInt("radius", defaultRadius);
        if (radius < PluginConfig.MIN_RADIUS || radius > PluginConfig.MAX_RADIUS) {
            log.warning(where + ": radius " + radius + " out of range; using " + defaultRadius + ".");
            radius = defaultRadius;
        }
        return new Game(
                id,
                s.getString("name", id),
                s.getString("url"),
                world,
                s.getDouble("x"),
                s.getDouble("y"),
                s.getDouble("z"),
                radius,
                s.getBoolean("paid", false));
    }

    private void write(Game game) {
        ConfigurationSection s = yaml.getConfigurationSection(ROOT + "." + game.id());
        if (s == null) {
            s = yaml.createSection(ROOT + "." + game.id());
        }
        s.set("name", game.displayName());
        s.set("url", game.url());
        s.set("world", game.world());
        s.set("x", game.x());
        s.set("y", game.y());
        s.set("z", game.z());
        s.set("radius", game.radius());
        s.set("paid", game.paid());
    }

    private boolean save() {
        try {
            yaml.save(file);
            return true;
        } catch (IOException e) {
            log.severe("Could not save games.yml: " + e.getMessage());
            return false;
        }
    }

    // ---- Mutations (return false if the file could not be saved) --------------

    public boolean put(Game game) {
        games.put(game.id(), game);
        write(game);
        rebuildIndex();
        return save();
    }

    public boolean remove(String id) {
        games.remove(id);
        yaml.set(ROOT + "." + id, null);
        rebuildIndex();
        return save();
    }

    // ---- Lookup ---------------------------------------------------------------

    public Game get(String id) {
        return id == null ? null : games.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<Game> all() {
        return Collections.unmodifiableCollection(games.values());
    }

    public List<Game> inWorld(String worldName) {
        return byWorld.getOrDefault(worldName, List.of());
    }

    private void rebuildIndex() {
        Map<String, List<Game>> index = new HashMap<>();
        for (Game g : games.values()) {
            index.computeIfAbsent(g.world(), w -> new ArrayList<>()).add(g);
        }
        index.replaceAll((w, list) -> List.copyOf(list));
        byWorld = Map.copyOf(index);
    }

    // ---- Validation (shared with the command) ---------------------------------

    public static boolean isValidId(String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    /** @return null if valid, otherwise a human-readable reason. */
    public static String validateUrl(String url) {
        if (url == null || url.isBlank()) {
            return "URL is missing.";
        }
        if (!url.startsWith("https://")) {
            return "URL must start with https://";
        }
        try {
            URI uri = new URI(url);
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                return "URL has no host (expected something like https://you.github.io/game/).";
            }
        } catch (Exception e) {
            return "URL is not valid: " + e.getMessage();
        }
        return null;
    }
}
