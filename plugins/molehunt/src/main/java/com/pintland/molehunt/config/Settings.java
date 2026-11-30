package com.pintland.molehunt.config;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** An immutable snapshot of config.yml. A running game keeps the copy it started with. */
public record Settings(
        int moles,
        double borderSize,
        double spreadDistance,
        boolean endWhenAllMolesDead,
        boolean buildPortalAtStart,
        Skin skin,
        Recipe blazeRod,
        Shrink shrink,
        Messages messages) {

    public enum SkinMode { RANDOM, USERNAME, TEXTURE, NONE }

    public record Skin(SkinMode mode, String username, String value, String signature) {}

    /** A shaped crafting recipe: up to 3 rows of up to 3 letters, each letter mapped to an item. */
    public record Recipe(List<String> shape, Map<Character, Material> key, int amount) {

        /** RRR / OGO / RRR: redstone around a golden carrot with orange dye either side. */
        static final Recipe DEFAULT = new Recipe(
                List.of("RRR", "OGO", "RRR"),
                Map.of('R', Material.REDSTONE, 'O', Material.ORANGE_DYE, 'G', Material.GOLDEN_CARROT),
                1);

        static Recipe load(FileConfiguration c, Logger log) {
            List<String> shape = c.getStringList("blazeRodRecipe.shape");
            ConfigurationSection keys = c.getConfigurationSection("blazeRodRecipe.ingredients");
            String problem = null;
            Map<Character, Material> key = new HashMap<>();
            if (shape.isEmpty() || shape.size() > 3
                    || shape.stream().anyMatch(r -> r.isEmpty() || r.length() > 3 || r.length() != shape.getFirst().length())) {
                problem = "shape must be 1-3 rows of equal length (1-3 characters)";
            } else if (keys == null) {
                problem = "ingredients are missing";
            } else {
                for (String letter : keys.getKeys(false)) {
                    Material m = Material.matchMaterial(keys.getString(letter, ""));
                    if (letter.length() != 1 || m == null || !m.isItem() || m.isAir()) {
                        problem = "bad ingredient '" + letter + ": " + keys.getString(letter) + "'";
                        break;
                    }
                    key.put(letter.charAt(0), m);
                }
                for (String row : shape) {
                    for (char ch : row.toCharArray()) {
                        if (problem == null && ch != ' ' && !key.containsKey(ch)) {
                            problem = "letter '" + ch + "' in the shape has no ingredient";
                        }
                    }
                }
            }
            if (problem != null) {
                log.warning("blazeRodRecipe: " + problem + ". Using the default recipe.");
                return DEFAULT;
            }
            int amount = Math.max(1, Math.min(64, c.getInt("blazeRodRecipe.amount", 1)));
            return new Recipe(List.copyOf(shape), Map.copyOf(key), amount);
        }
    }

    public record Phase(int waitSeconds, double targetSize, int durationSeconds) {}

    public record Shrink(boolean enabled, double minimumSize, double damagePerSecond, double damageBuffer,
                         int warningDistance, List<Phase> phases) {

        /** The same phases with every wait and shrink time multiplied (used by /mh test fast). */
        public Shrink scaled(double factor) {
            if (factor == 1) return this;
            List<Phase> fast = phases.stream().map(p -> new Phase(
                    (int) Math.round(p.waitSeconds() * factor),
                    p.targetSize(),
                    Math.max(1, (int) Math.round(p.durationSeconds() * factor)))).toList();
            return new Shrink(enabled, minimumSize, damagePerSecond, damageBuffer, warningDistance, fast);
        }
    }

    public static Settings load(FileConfiguration c, Logger log) {
        SkinMode mode;
        try {
            mode = SkinMode.valueOf(c.getString("skin.source", "random").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warning("skin.source must be random, username, texture or none. Skins are disabled.");
            mode = SkinMode.NONE;
        }
        Skin skin = new Skin(mode, c.getString("skin.username", ""),
                c.getString("skin.value", ""), c.getString("skin.signature", ""));

        double minimum = Math.max(1, c.getDouble("shrink.minimumSize", 40));
        List<Phase> phases = new ArrayList<>();
        for (Map<?, ?> raw : c.getMapList("shrink.phases")) {
            int wait = Math.max(0, toInt(raw.get("waitSeconds")));
            double target = Math.max(minimum, toDouble(raw.get("targetSize")));
            int duration = Math.max(1, toInt(raw.get("durationSeconds")));
            phases.add(new Phase(wait, target, duration));
        }
        Shrink shrink = new Shrink(
                c.getBoolean("shrink.enabled", true),
                minimum,
                Math.max(0, c.getDouble("shrink.damagePerSecond", 0.2)),
                Math.max(0, c.getDouble("shrink.damageBuffer", 5)),
                Math.max(0, c.getInt("shrink.warningDistance", 10)),
                List.copyOf(phases));

        return new Settings(
                Math.max(1, c.getInt("moles", 1)),
                Math.max(minimum, c.getDouble("borderSize", 1000)),
                Math.max(0, c.getDouble("spreadDistance", 300)),
                c.getBoolean("endWhenAllMolesDead", false),
                c.getBoolean("buildPortalAtStart", false),
                skin,
                Recipe.load(c, log),
                shrink,
                Messages.load(c.getConfigurationSection("messages")));
    }

    private static int toInt(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static double toDouble(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0;
    }
}
