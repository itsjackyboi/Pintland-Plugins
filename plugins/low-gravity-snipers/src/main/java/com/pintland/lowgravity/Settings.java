package com.pintland.lowgravity;

import org.bukkit.Color;
import org.bukkit.configuration.file.FileConfiguration;

/** The numbers in config.yml, kept within limits that can't break a match. */
record Settings(int fewest, int most, int area, int smallestArea, int heightLimit,
                double jumpHeight, double gravity,
                double fullDraw, double weakDamage, boolean healing, double arrowSpeed, boolean arrowDrop, int arrowSeconds,
                double push, double lift,
                int pointsToWin, int seconds, int suddenDeathSeconds,
                int respawnSeconds, double protectionSeconds,
                double campDistance, int campSeconds, int campMoveSeconds,
                Color trailColour, float trailSize) {

    static Settings load(FileConfiguration c) {
        int fewest = Math.max(2, c.getInt("players.fewest"));
        int smallest = Math.max(20, c.getInt("area.smallest"));
        return new Settings(
                fewest, Math.max(fewest, c.getInt("players.most")),
                Math.max(smallest, c.getInt("area.size")), smallest, Math.max(10, c.getInt("area.height-limit")),
                clamp(c.getDouble("movement.jump-height"), 1, 40), clamp(c.getDouble("movement.gravity"), 0.005, 0.08),
                clamp(c.getDouble("bow.full-draw"), 0.1, 1), Math.max(0, c.getDouble("bow.weak-damage")),
                c.getBoolean("bow.healing"),
                clamp(c.getDouble("bow.arrow-speed"), 1, 10), c.getBoolean("bow.arrow-drop"),
                Math.max(1, c.getInt("bow.arrow-seconds")),
                clamp(c.getDouble("punch.push"), 0, 4), clamp(c.getDouble("punch.lift"), 0, 2),
                Math.max(1, c.getInt("match.points-to-win")), Math.max(30, (int) (c.getDouble("match.minutes") * 60)),
                Math.max(10, c.getInt("match.sudden-death-seconds")),
                Math.max(0, c.getInt("respawn.seconds")), Math.max(0, c.getDouble("respawn.protection-seconds")),
                Math.max(2, c.getDouble("camping.distance")), Math.max(3, c.getInt("camping.seconds")),
                Math.max(3, c.getInt("camping.move-seconds")),
                colour(c.getString("trail.colour", "")), (float) clamp(c.getDouble("trail.size"), 0.1, 4));
    }

    private static double clamp(double v, double min, double max) {
        return Math.clamp(v, min, max);
    }

    static Color colour(String rgb) {
        try {
            String[] p = rgb.split(",");
            return Color.fromRGB(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
        } catch (RuntimeException e) {
            return Color.RED;
        }
    }
}
