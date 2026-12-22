package com.pintland.murdermystery;

import org.bukkit.configuration.file.FileConfiguration;

/** The numbers in config.yml, kept within limits that can't break a match. */
record Settings(int fewest, int most, int twoFrom, int area, int smallestArea,
                int seconds, int spreadSeconds, int hintSeconds,
                int throwTicks, double knifeSpeed, double knifeRange, int arrowTicks,
                int price, int goldTicks, int mostGold, double goldApart, double fairness) {

    static Settings load(FileConfiguration c) {
        int fewest = Math.max(3, c.getInt("players.fewest"));
        int smallest = Math.max(20, c.getInt("area.smallest"));
        int seconds = Math.max(60, (int) (c.getDouble("match.minutes") * 60));
        return new Settings(
                fewest, Math.max(fewest, c.getInt("players.most")), Math.max(5, c.getInt("players.two-murderers-from")),
                Math.max(smallest, c.getInt("area.size")), smallest,
                seconds, Math.clamp(c.getInt("match.spread-seconds"), 0, seconds / 2), Math.clamp(c.getInt("match.hint-seconds"), 0, seconds),
                Math.max(0, (int) (c.getDouble("knife.throw-seconds") * 20)),
                Math.clamp(c.getDouble("knife.speed"), 5, 100) / 20, Math.clamp(c.getDouble("knife.range"), 3, 100),
                Math.max(1, (int) (c.getDouble("sheriff.arrow-seconds") * 20)),
                Math.clamp(c.getInt("gold.price"), 1, 64), Math.max(1, (int) (c.getDouble("gold.every-seconds") * 20)),
                Math.clamp(c.getInt("gold.most"), 0, 200), Math.max(0, c.getDouble("gold.apart")),
                Math.max(0, c.getDouble("fair-roles")));
    }
}
