package com.pintland.zonewars;

import org.bukkit.Color;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;

/** The numbers in config.yml, kept within limits that can't break a match. */
record Settings(int fewest, int most,
                int roundsToWin, int mostRounds, int breakSeconds, int readySeconds, int togetherTicks, int mostReplays,
                int area, int smallestArea,
                double startSize, double endSize, int stages, ZonePath.Timing timing, List<Double> damage, double ground,
                boolean healing, Color next, Color edge) {

    static Settings load(FileConfiguration c) {
        int fewest = Math.max(2, c.getInt("players.fewest"));
        int smallest = Math.max(16, c.getInt("area.smallest"));
        double end = Math.max(3, c.getDouble("zone.end-size"));
        int stages = Math.clamp(c.getInt("zone.stages"), 1, 20);
        int step = Math.max(40, (int) (c.getDouble("zone.seconds") * 20 / stages));
        int wait = Math.clamp((int) (c.getDouble("zone.wait-seconds") * 20), 0, step - 20);
        List<Double> damage = c.getDoubleList("zone.damage");
        int breakSeconds = Math.max(1, c.getInt("match.break-seconds"));
        return new Settings(
                fewest, Math.max(fewest, c.getInt("players.most")),
                Math.max(1, c.getInt("match.rounds-to-win")), Math.max(1, c.getInt("match.most-rounds")),
                breakSeconds, Math.clamp(c.getInt("match.ready-seconds"), 0, breakSeconds),
                Math.max(1, (int) (c.getDouble("match.together-seconds") * 20)), Math.max(0, c.getInt("match.most-replays")),
                Math.max(smallest, c.getInt("area.size")), smallest,
                Math.max(end, c.getDouble("zone.start-size")), end, stages,
                new ZonePath.Timing(step, wait, Math.max(0, c.getInt("zone.last-stand-seconds") * 20),
                        Math.max(20, c.getInt("zone.closing-seconds") * 20)),
                damage.isEmpty() ? List.of(1.0) : List.copyOf(damage), Math.clamp(c.getDouble("zone.ground"), 0, 0.95),
                c.getBoolean("healing"),
                colour(c.getString("colours.next", ""), Color.LIME), colour(c.getString("colours.edge", ""), Color.RED));
    }

    /** From the first width to the last, each step the same part smaller. A small town starts smaller. */
    double[] sizes(double room) {
        double from = Math.min(startSize, room), to = Math.min(endSize, from);
        double[] out = new double[stages + 1];
        for (int i = 0; i <= stages; i++) out[i] = from * Math.pow(to / from, i / (double) stages);
        return out;
    }

    double damage(int step) {
        return Math.max(0, damage.get(Math.min(step, damage.size() - 1)));
    }

    static Color colour(String rgb, Color otherwise) {
        try {
            String[] p = rgb.split(",");
            return Color.fromRGB(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
        } catch (RuntimeException e) {
            return otherwise;
        }
    }
}
