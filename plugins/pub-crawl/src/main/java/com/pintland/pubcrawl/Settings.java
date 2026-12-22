package com.pintland.pubcrawl;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;

/** The numbers in config.yml, kept within limits that can't break a race. */
record Settings(int fewest, int most, int area, int smallestArea, int fewestPubs, int mostPubs, boolean openingDrink,
                double reach, float drinkSeconds, int lastCall, int limit, int waterSeconds, int shoveTicks, double shove,
                Every sway, double swayPush, Every hiccup, double hop, Every wobble, int wobbleTicks,
                Every stumble, int slowTicks, double lurch, double stronger, Every chat, List<String> lines) {

    /** A random time between two, in ticks. */
    record Every(int from, int to) {}

    static Settings load(FileConfiguration c) {
        int fewest = Math.max(2, c.getInt("players.fewest"));
        int smallest = Math.max(16, c.getInt("area.smallest"));
        int fewestPubs = Math.max(2, c.getInt("race.fewest-pubs"));
        return new Settings(
                fewest, Math.max(fewest, c.getInt("players.most")), Math.max(smallest, c.getInt("area.size")), smallest,
                fewestPubs, Math.max(fewestPubs, c.getInt("race.most-pubs")), c.getBoolean("race.opening-drink"),
                Math.clamp(c.getDouble("race.reach"), 1.5, 10), (float) Math.clamp(c.getDouble("race.drink-seconds"), 0.2, 30),
                Math.max(1, c.getInt("race.last-call-seconds")), Math.max(60, (int) (c.getDouble("race.limit-minutes") * 60)),
                Math.max(0, c.getInt("water.seconds")),
                Math.max(0, (int) (c.getDouble("shove.cooldown-seconds") * 20)), Math.clamp(c.getDouble("shove.strength"), 0, 1.5),
                every(c, "drunk.sway"), Math.clamp(c.getDouble("drunk.sway.strength"), 0, 1),
                every(c, "drunk.hiccup"), Math.clamp(c.getDouble("drunk.hiccup.strength"), 0, 0.6),
                every(c, "drunk.wobble"), Math.max(1, (int) (c.getDouble("drunk.wobble.seconds") * 20)),
                every(c, "drunk.stumble"), Math.max(1, (int) (c.getDouble("drunk.stumble.seconds") * 20)),
                Math.clamp(c.getDouble("drunk.stumble.strength"), 0, 1.5),
                Math.clamp(c.getDouble("drunk.stronger"), 1, 3), every(c, "drunk.chat"), List.copyOf(c.getStringList("drunk-lines")));
    }

    private static Every every(FileConfiguration c, String path) {
        int from = Math.max(5, (int) (c.getDouble(path + ".from") * 20));
        return new Every(from, Math.max(from, (int) (c.getDouble(path + ".to") * 20)));
    }
}
