package com.pintland.hungergames.config;

import com.pintland.hungergames.loot.LootTable;
import com.pintland.hungergames.loot.LootTier;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** An immutable snapshot of config.yml. A running round keeps the copy it started with. */
public record Settings(
        double borderSize,
        int countdownSeconds,
        double ringRadius,
        int startingLevels,
        int levelsPerKill,
        int rejoinGraceSeconds,
        List<String> allowedCommands,
        Arena arena,
        Chests chests,
        Shrink shrink,
        Map<LootTier, LootTable> loot,
        Messages messages) {

    /**
     * How the reachability scan walks the city.
     *
     * @param scanBelow  blocks below the start point the walk may go
     * @param scanAbove  blocks above the start point the walk may go
     * @param maxDrop    the furthest a player is assumed to drop down without taking damage
     * @param chunkCache chunk copies kept in memory while scanning
     */
    public record Arena(int scanBelow, int scanAbove, int maxDrop, int chunkCache) {}

    public record SupplyDrops(boolean enabled, int firstAfterSeconds, int everySeconds, int perDrop) {}

    public record Chests(int center, double centerRadius, int random, double minSpacing, int enchantingTables,
                         double middleRing, int refillAfterSeconds, SupplyDrops supplyDrops) {}

    public record Phase(int waitSeconds, double targetSize, int durationSeconds) {}

    public record Shrink(boolean enabled, double minimumSize, double damagePerSecond, double damageBuffer,
                         int warningDistance, List<Phase> phases) {

        /** The same phases with every wait and shrink time multiplied (used by /hg test fast). */
        public Shrink scaled(double factor) {
            if (factor == 1) return this;
            List<Phase> fast = phases.stream().map(p -> new Phase(
                    (int) Math.round(p.waitSeconds() * factor),
                    p.targetSize(),
                    Math.max(1, (int) Math.round(p.durationSeconds() * factor)))).toList();
            return new Shrink(enabled, minimumSize, damagePerSecond, damageBuffer, warningDistance, fast);
        }
    }

    /** The same rules on a smaller arena: the ring and every shrink size keep their share of the border. */
    public Settings forSize(double size) {
        double factor = size / borderSize;
        List<Phase> phases = shrink.phases().stream().map(p -> new Phase(p.waitSeconds(),
                Math.max(shrink.minimumSize(), Math.round(p.targetSize() * factor)), p.durationSeconds())).toList();
        return new Settings(size, countdownSeconds, Math.min(ringRadius, size / 5), startingLevels, levelsPerKill,
                rejoinGraceSeconds, allowedCommands, arena, chests, new Shrink(shrink.enabled(), shrink.minimumSize(),
                shrink.damagePerSecond(), shrink.damageBuffer(), shrink.warningDistance(), phases), loot, messages);
    }

    public static Settings load(FileConfiguration c, Logger log) {
        double minimum = Math.max(5, c.getDouble("shrink.minimumSize", 20));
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
                Math.max(0, c.getDouble("shrink.damagePerSecond", 0.5)),
                Math.max(0, c.getDouble("shrink.damageBuffer", 1)),
                Math.max(0, c.getInt("shrink.warningDistance", 8)),
                List.copyOf(phases));

        Arena arena = new Arena(
                clamp(c.getInt("arena.scanBelow", 16), 0, 128),
                clamp(c.getInt("arena.scanAbove", 48), 2, 256),
                clamp(c.getInt("arena.maxDrop", 3), 1, 16),
                clamp(c.getInt("arena.chunkCache", 512), 64, 8192));

        SupplyDrops drops = new SupplyDrops(
                c.getBoolean("chests.supplyDrops.enabled", true),
                Math.max(0, c.getInt("chests.supplyDrops.firstAfterSeconds", 240)),
                Math.max(10, c.getInt("chests.supplyDrops.everySeconds", 150)),
                clamp(c.getInt("chests.supplyDrops.perDrop", 1), 1, 10));
        Chests chests = new Chests(
                clamp(c.getInt("chests.center", 8), 0, 40),
                Math.max(2, c.getDouble("chests.centerRadius", 5)),
                clamp(c.getInt("chests.random", 30), 0, 500),
                Math.max(2, c.getDouble("chests.minSpacing", 15)),
                clamp(c.getInt("chests.enchantingTables", 3), 0, 20),
                Math.max(0, Math.min(1, c.getDouble("chests.middleRing", 0.55))),
                c.getInt("chests.refillAfterSeconds", 600),
                drops);

        Map<LootTier, LootTable> loot = new EnumMap<>(LootTier.class);
        for (LootTier tier : LootTier.values()) {
            loot.put(tier, LootTable.load(c, "loot." + tier.configKey(), log));
        }

        return new Settings(
                Math.max(minimum, c.getDouble("borderSize", 400)),
                clamp(c.getInt("countdownSeconds", 10), 3, 120),
                Math.max(3, c.getDouble("ringRadius", 10)),
                Math.max(0, c.getInt("startingLevels", 0)),
                Math.max(0, c.getInt("levelsPerKill", 5)),
                Math.max(0, c.getInt("rejoinGraceSeconds", 60)),
                c.getStringList("allowedCommands").stream().map(s -> s.toLowerCase(Locale.ROOT)).toList(),
                arena,
                chests,
                shrink,
                Map.copyOf(loot),
                Messages.load(c.getConfigurationSection("messages")));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int toInt(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static double toDouble(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0;
    }
}
