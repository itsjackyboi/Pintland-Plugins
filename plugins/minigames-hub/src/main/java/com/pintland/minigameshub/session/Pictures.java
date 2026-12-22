package com.pintland.minigameshub.session;

import com.pintland.minigameshub.games.GameRegistry.Installed;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Finds the picture for a game or a place. First the hub's own folder (pictures/game-ID.yml, pictures/town-ID.yml and
 * pictures/wild.yml, for admins who want another one), then vote-picture.yml in the game's jar, then a general one.
 * Pictures are read once, when they are first needed.
 */
final class Pictures {

    private static final int TOWNS = 3;

    private final Plugin plugin;
    private final Map<String, Picture> known = new HashMap<>();

    Pictures(Plugin plugin) {
        this.plugin = plugin;
    }

    /** After /minigames reload. */
    void forget() {
        known.clear();
    }

    Picture game(Installed game) {
        return known.computeIfAbsent("game-" + game.id(), k -> find(k, game.plugin(), "vote-picture.yml", "game"));
    }

    /** @param number the town's place in the list, so towns without their own picture don't all look the same */
    Picture town(String id, int number) {
        return known.computeIfAbsent("town-" + id, k -> find(k, null, null, "town" + (Math.max(0, number) % TOWNS + 1)));
    }

    Picture wild() {
        return known.computeIfAbsent("wild", k -> find(k, null, null, "wild"));
    }

    private Picture find(String name, Plugin owner, String inJar, String general) {
        File own = new File(plugin.getDataFolder(), "pictures/" + name + ".yml");
        if (own.isFile()) {
            try {
                YamlConfiguration file = new YamlConfiguration();
                file.load(own);
                return Picture.read(file);
            } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
                plugin.getLogger().warning("Can't use the picture " + own.getName() + ": " + e.getMessage());
            }
        }
        Picture theirs = owner == null ? null : fromJar(owner, inJar);
        return theirs != null ? theirs : fromJar(plugin, "pictures/" + general + ".yml");
    }

    private Picture fromJar(Plugin owner, String path) {
        try (InputStream in = owner.getResource(path)) {
            if (in == null) return null;
            YamlConfiguration file = new YamlConfiguration();
            file.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return Picture.read(file);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            plugin.getLogger().warning("Can't use " + path + " from " + owner.getName() + ": " + e.getMessage());
            return null;
        }
    }
}
