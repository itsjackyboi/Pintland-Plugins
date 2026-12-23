package com.pintland.minigameshub.config;

import com.pintland.minigameshub.kit.Texts;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** Typed, immutable view of config.yml. Rebuilt on /minigames reload. */
public record Settings(
        int minPlayers,
        int gamesPerRound,
        int joinSeconds,
        int gameChoices,
        int voteSeconds,
        int hurrySeconds,
        boolean votePictures,
        int optionChoices,
        int optionSeconds,
        int placeChoices,
        int placeSeconds,
        int againSeconds,
        boolean teamVoice,
        int announceSeconds,
        int resultSeconds,
        int retrySeconds,
        int startTimeoutSeconds,
        int maxMatchMinutes,
        int finaleSeconds,
        List<String> allowedCommands,
        Location hub,
        RandomLocation randomLocation,
        List<CityConfig> cities,
        List<String> championCommands,
        Texts messages) {

    public record RandomLocation(String world, double centerX, double centerZ, double minRadius, double maxRadius,
                                 int attempts, boolean avoidRegions, List<String> avoidBiomes) {}

    public record CityConfig(String id, String name, String region, String world, Material icon) {}

    public static Settings load(FileConfiguration c, Logger log) {
        double minR = Math.max(0, c.getDouble("random-location.min-radius", 300));
        double maxR = Math.max(minR + 16, c.getDouble("random-location.max-radius", 3000));
        List<String> biomes = new ArrayList<>();
        for (String s : c.getStringList("random-location.avoid-biomes")) biomes.add(s.toLowerCase(Locale.ROOT));
        RandomLocation rl = new RandomLocation(
                c.getString("random-location.world", "world"),
                c.getDouble("random-location.center-x", 0),
                c.getDouble("random-location.center-z", 0),
                minR, maxR,
                Math.max(1, c.getInt("random-location.attempts", 40)),
                c.getBoolean("random-location.avoid-regions", true),
                List.copyOf(biomes));

        List<CityConfig> cities = new ArrayList<>();
        ConfigurationSection cs = c.getConfigurationSection("cities");
        if (cs != null) {
            for (String id : cs.getKeys(false)) {
                ConfigurationSection s = cs.getConfigurationSection(id);
                if (s == null) continue;
                String region = s.getString("region", "");
                if (region.isBlank()) {
                    log.warning("City '" + id + "' has no region; skipped.");
                    continue;
                }
                Material icon = Material.matchMaterial(s.getString("icon", "BRICKS"));
                if (icon == null || !icon.isItem() || icon.isAir()) icon = Material.BRICKS;
                cities.add(new CityConfig(id, s.getString("name", id), region, s.getString("world", "world"), icon));
            }
        }

        return new Settings(
                Math.max(2, c.getInt("min-players", 2)),
                Math.max(1, c.getInt("games-per-round", 10)),
                Math.max(3, c.getInt("join.seconds", 15)),
                clamp(c.getInt("vote.choices", 2), 2, 3),
                Math.max(5, c.getInt("vote.seconds", 15)),
                Math.max(1, c.getInt("vote.hurry-seconds", 1)),
                c.getBoolean("vote.pictures", true),
                clamp(c.getInt("option-vote.choices", 3), 2, 3),
                Math.max(5, c.getInt("option-vote.seconds", 15)),
                clamp(c.getInt("place-vote.choices", 3), 2, 3),
                Math.max(5, c.getInt("place-vote.seconds", 15)),
                Math.max(5, c.getInt("play-again.seconds", 15)),
                c.getBoolean("team-voice", true),
                Math.max(1, c.getInt("timing.announce-seconds", 2)),
                Math.max(1, c.getInt("timing.result-seconds", 4)),
                Math.max(1, c.getInt("timing.retry-seconds", 5)),
                Math.max(10, c.getInt("timing.start-timeout-seconds", 120)),
                Math.max(0, c.getInt("timing.max-match-minutes", 120)),
                Math.max(3, c.getInt("timing.finale-seconds", 12)),
                List.copyOf(c.getStringList("allowed-commands")),
                loadHub(c.getConfigurationSection("hub")),
                rl,
                List.copyOf(cities),
                List.copyOf(c.getStringList("champion-commands")),
                Texts.load(c));
    }

    private static Location loadHub(ConfigurationSection s) {
        if (s == null) return null;
        World w = Bukkit.getWorld(s.getString("world", ""));
        if (w == null) return null;
        return new Location(w, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    public static void saveHub(FileConfiguration c, Location l) {
        if (l == null) {
            c.set("hub", null);
            return;
        }
        c.set("hub.world", l.getWorld().getName());
        c.set("hub.x", l.getX());
        c.set("hub.y", l.getY());
        c.set("hub.z", l.getZ());
        c.set("hub.yaw", (double) l.getYaw());
        c.set("hub.pitch", (double) l.getPitch());
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
