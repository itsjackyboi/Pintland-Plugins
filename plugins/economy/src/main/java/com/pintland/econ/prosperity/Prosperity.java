package com.pintland.econ.prosperity;

import com.pintland.econ.prosperity.ProsperitySettings.Band;

import java.util.List;

/**
 * Town prosperity, pure maths (unit-tested).
 *
 *   index = wT * treasury + wF * flow + wV * volume          (weights normalised, each part 0..1)
 *     treasury = min(balance / healthy, 1.5) / 1.5           (1.0 = 150% of healthy or more)
 *     flow     = 0.5 + 0.5 * tanh(net change over window / healthy)   (0.5 = flat)
 *     volume   = min(1, trade volume over window / (busyPerDay * days))
 *
 * The index picks a restock BAND. Moving down is immediate; moving up needs the index to clear
 * the band's floor by the recovery margin - the same hysteresis as HealthRules - so ESGUI files
 * are only rewritten (and sreloaded) when a town really changes band.
 */
public final class Prosperity {

    private Prosperity() {
    }

    public static double index(long balance, long healthy, long netChange, long tradeVolume, ProsperitySettings s) {
        double h = healthy <= 0 ? 1.0 : Math.min((double) balance / healthy, 1.5) / 1.5;
        double f = healthy <= 0 ? 0.5 : 0.5 + 0.5 * Math.tanh((double) netChange / healthy);
        double v = Math.min(1.0, (double) tradeVolume / Math.max(1, s.busyPerDay() * (long) s.flowDays()));
        double total = s.weightHealth() + s.weightFlow() + s.weightVolume();
        double idx = (s.weightHealth() * h + s.weightFlow() * f + s.weightVolume() * v) / total;
        return Math.max(0, Math.min(1, idx));
    }

    /** The band for this index, given the band the town is in now (null = none yet). */
    public static Band band(double index, Band current, ProsperitySettings s) {
        List<Band> bands = s.bands();
        Band raw = bands.get(0);
        for (Band b : bands) {
            if (index >= b.from()) {
                raw = b;
            }
        }
        if (current == null) {
            return raw;
        }
        int now = bands.indexOf(raw);
        int was = indexOf(bands, current.name());
        if (was < 0 || now <= was) {
            return raw; // same band or worse: immediate
        }
        // Better: only as far as the margin-shifted floors allow, never below where it was.
        Band best = bands.get(was);
        for (int i = was + 1; i <= now; i++) {
            if (index >= bands.get(i).from() + s.recoveryMargin()) {
                best = bands.get(i);
            }
        }
        return best;
    }

    public static Band named(String name, ProsperitySettings s) {
        int i = indexOf(s.bands(), name);
        return i < 0 ? null : s.bands().get(i);
    }

    private static int indexOf(List<Band> bands, String name) {
        for (int i = 0; i < bands.size(); i++) {
            if (bands.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    // ---- ESGUI duration scaling ------------------------------------------------------

    /** Parses ESGUI durations like "30m", "12h", "1d 12h", "2w" into seconds; -1 if unparseable. */
    public static long seconds(String duration) {
        if (duration == null || duration.isBlank()) {
            return -1;
        }
        long total = 0;
        for (String part : duration.trim().split("\\s+")) {
            if (part.length() < 2) {
                return -1;
            }
            long n;
            try {
                n = Long.parseLong(part.substring(0, part.length() - 1));
            } catch (NumberFormatException e) {
                return -1;
            }
            total += n * switch (Character.toLowerCase(part.charAt(part.length() - 1))) {
                case 's' -> 1;
                case 'm' -> 60;
                case 'h' -> 3600;
                case 'd' -> 86_400;
                case 'w' -> 604_800;
                default -> -1_000_000_000L;
            };
        }
        return total < 0 ? -1 : total;
    }

    /** Back to ESGUI's format, largest units first, e.g. 129600 -> "1d 12h". Minimum one minute. */
    public static String duration(long seconds) {
        long s = Math.max(60, seconds);
        StringBuilder sb = new StringBuilder();
        long[] unit = {86_400, 3600, 60};
        char[] tag = {'d', 'h', 'm'};
        for (int i = 0; i < unit.length; i++) {
            long n = s / unit[i];
            if (n > 0) {
                sb.append(sb.length() > 0 ? " " : "").append(n).append(tag[i]);
                s -= n * unit[i];
            }
        }
        return sb.toString();
    }

    /**
     * Scales a restock timer by a band's restock speed: x0.5 makes a 12h restock take 24h, x1.5
     * makes it take 8h. Unparseable values are returned unchanged.
     */
    public static String scale(String duration, double restock) {
        long sec = seconds(duration);
        if (sec <= 0 || restock <= 0 || restock == 1.0) {
            return duration;
        }
        return Prosperity.duration(Math.round(sec / restock));
    }
}
