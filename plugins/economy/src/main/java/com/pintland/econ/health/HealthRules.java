package com.pintland.econ.health;

/**
 * Turns a balance into a health level, pure and unit-tested.
 *
 * Going DOWN a level happens as soon as the balance crosses a threshold. Coming back UP
 * requires clearing the threshold by the recovery margin (hysteresis), so a treasury that
 * wobbles around 25% doesn't fire WARNING / recovered / WARNING every few minutes.
 * BANKRUPT is never decided here: it needs a failed obligation (see HealthMonitor).
 */
public final class HealthRules {

    private HealthRules() {
    }

    public static HealthLevel level(long balance, long healthy, HealthLevel previous, HealthSettings s) {
        double ratio = healthy <= 0 ? 1.0 : (double) balance / healthy;
        HealthLevel raw = classify(ratio, s, 0);
        if (previous == null || previous == HealthLevel.BANKRUPT || !previous.worseThan(raw)) {
            return raw;
        }
        // Improving: only as far as the margin-shifted thresholds allow, and never worse than before.
        HealthLevel withMargin = classify(ratio, s, s.recoveryMargin());
        return withMargin.ordinal() < previous.ordinal() ? withMargin : previous;
    }

    private static HealthLevel classify(double ratio, HealthSettings s, double margin) {
        if (ratio < s.critical() + margin) {
            return HealthLevel.CRITICAL;
        }
        if (ratio < s.warning() + margin) {
            return HealthLevel.WARNING;
        }
        if (ratio < s.watch() + margin) {
            return HealthLevel.WATCH;
        }
        return HealthLevel.HEALTHY;
    }
}
