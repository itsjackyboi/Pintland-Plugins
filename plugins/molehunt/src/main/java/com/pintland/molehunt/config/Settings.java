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
        boolean buildPortalAtStart,
        double startDistance,
        Skin skin,
        Recipe blazeRod,
        Recipe enderPearl,
        Shrink shrink,
        Messages messages) {

    public enum SkinMode { RANDOM, USERNAME, TEXTURE, NONE }

    public record Skin(SkinMode mode, String username, String value, String signature) {}

    /**
     * A crafting recipe. {@code shape} is up to 3 rows of up to 3 letters (space = empty slot) and {@code key}
     * maps each letter to an item. Shaped recipes need that layout; shapeless ones only need the items.
     */
    public record Recipe(boolean shapeless, List<String> shape, Map<Character, Material> key, int amount) {

        /** RRR / OAO / RRR: redstone around an apple with orange dye either side. */
        public static final Recipe BLAZE_ROD = new Recipe(false,
                List.of("RRR", "OAO", "RRR"),
                Map.of('R', Material.REDSTONE, 'O', Material.ORANGE_DYE, 'A', Material.APPLE),
                1);

        /** One gold ingot (semi-rare) + one coal (common), anywhere in the grid. Both are mined in every biome. */
        public static final Recipe ENDER_PEARL = new Recipe(true,
                List.of("GC"),
                Map.of('G', Material.GOLD_INGOT, 'C', Material.COAL),
                1);

        /** The items in the order they appear in the shape (repeats included), for shapeless recipes. */
        public List<Material> items() {
            List<Material> items = new ArrayList<>();
            for (String row : shape) {
                for (char ch : row.toCharArray()) {
                    if (ch != ' ') items.add(key.get(ch));
                }
            }
            return items;
        }

        static Recipe load(FileConfiguration c, String path, Recipe fallback, Logger log) {
            if (!c.isSet(path)) return fallback; // config.yml from an older version
            int amount = Math.max(1, Math.min(64, c.getInt(path + ".amount", fallback.amount())));
            String problem = null;
            List<String> shape = new ArrayList<>();
            Map<Character, Material> key = new HashMap<>();
            boolean shapeless;

            if (c.isList(path + ".ingredients")) {
                // 1.3-1.4 format: a plain list of items, always shapeless.
                shapeless = true;
                List<String> names = c.getStringList(path + ".ingredients");
                if (names.isEmpty() || names.size() > 9) problem = "ingredients must list 1-9 items";
                StringBuilder row = new StringBuilder();
                char letter = 'A';
                for (String name : names) {
                    Material m = Material.matchMaterial(name);
                    if (problem == null && !usable(m)) problem = "bad ingredient '" + name + "'";
                    key.put(letter, m);
                    row.append(letter++);
                    if (row.length() == 3) { shape.add(row.toString()); row.setLength(0); }
                }
                if (!row.isEmpty()) shape.add(row.toString());
            } else {
                shapeless = c.getBoolean(path + ".shapeless", fallback.shapeless());
                shape.addAll(c.getStringList(path + ".shape"));
                ConfigurationSection keys = c.getConfigurationSection(path + ".ingredients");
                if (shape.isEmpty() || shape.size() > 3
                        || shape.stream().anyMatch(r -> r.isEmpty() || r.length() > 3 || r.length() != shape.getFirst().length())) {
                    problem = "shape must be 1-3 rows of equal length (1-3 characters)";
                } else if (keys == null) {
                    problem = "ingredients are missing";
                } else {
                    for (String letter : keys.getKeys(false)) {
                        Material m = Material.matchMaterial(keys.getString(letter, ""));
                        if (letter.length() != 1 || !usable(m)) {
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
                    if (problem == null && shape.stream().allMatch(String::isBlank)) problem = "the shape is empty";
                }
            }
            if (problem != null) {
                log.warning(path + ": " + problem + ". Using the default recipe.");
                return fallback;
            }
            return new Recipe(shapeless, List.copyOf(shape), Map.copyOf(key), amount);
        }

        private static boolean usable(Material m) {
            return m != null && m.isItem() && !m.isAir();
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
                c.getBoolean("buildPortalAtStart", false),
                Math.max(0, c.getDouble("startDistance", 5_000_000)),
                skin,
                Recipe.load(c, "blazeRodRecipe", Recipe.BLAZE_ROD, log),
                Recipe.load(c, "enderPearlRecipe", Recipe.ENDER_PEARL, log),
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
