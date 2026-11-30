package gg.pintland.audio;

/**
 * Optional per-region mix settings from regions.yml.
 *
 * <p>Note what this is <em>not</em>: a registry. A region needs no entry here to
 * have music -- creating {@code music/&lt;region&gt;/} is the whole declaration.
 * v1.0 required every region to be listed with a URL, which meant adding music
 * was a two-step operation and the two steps could disagree. This file only ever
 * overrides defaults.
 *
 * @param openWorld  song, silence, song... instead of back-to-back music. Null
 *                   means "not set", which resolves per region: on for
 *                   {@code default} (the wilderness), off everywhere else.
 * @param gapMinSec  shortest silence between songs in open-world mode
 * @param gapMaxSec  longest silence; each gap is picked at random in between
 */
record RegionOverrides(int volume, int fadeMs, boolean shuffle, boolean loop,
                       Boolean openWorld, int gapMinSec, int gapMaxSec) {

    static final int DEFAULT_GAP_MIN_SEC = 120;
    static final int DEFAULT_GAP_MAX_SEC = 300;
    /** Upper bound on any single gap; the silent file served for it is ~1 KB/s. */
    static final int MAX_GAP_SEC = 3600;

    static final RegionOverrides DEFAULT = new RegionOverrides(100, 1500, true, true,
        null, DEFAULT_GAP_MIN_SEC, DEFAULT_GAP_MAX_SEC);

    RegionOverrides(int volume, int fadeMs, boolean shuffle, boolean loop) {
        this(volume, fadeMs, shuffle, loop, null, DEFAULT_GAP_MIN_SEC, DEFAULT_GAP_MAX_SEC);
    }

    RegionOverrides withVolume(int v) {
        return new RegionOverrides(clampVolume(v), fadeMs, shuffle, loop, openWorld, gapMinSec, gapMaxSec);
    }

    RegionOverrides withFadeMs(int f) {
        return new RegionOverrides(volume, Math.max(0, Math.min(30_000, f)), shuffle, loop,
            openWorld, gapMinSec, gapMaxSec);
    }

    RegionOverrides withShuffle(boolean s) {
        return new RegionOverrides(volume, fadeMs, s, loop, openWorld, gapMinSec, gapMaxSec);
    }

    RegionOverrides withLoop(boolean l) {
        return new RegionOverrides(volume, fadeMs, shuffle, l, openWorld, gapMinSec, gapMaxSec);
    }

    RegionOverrides withOpenWorld(Boolean o) {
        return new RegionOverrides(volume, fadeMs, shuffle, loop, o, gapMinSec, gapMaxSec);
    }

    /** Clamped to 1..MAX_GAP_SEC, and swapped if given the wrong way round. */
    RegionOverrides withGaps(int minSec, int maxSec) {
        int lo = Math.max(1, Math.min(MAX_GAP_SEC, Math.min(minSec, maxSec)));
        int hi = Math.max(1, Math.min(MAX_GAP_SEC, Math.max(minSec, maxSec)));
        return new RegionOverrides(volume, fadeMs, shuffle, loop, openWorld, lo, hi);
    }

    /** Whether this region plays open-world style, applying the per-region default. */
    boolean openWorldFor(String region) {
        return openWorld != null ? openWorld : "default".equals(region);
    }

    static int clampVolume(int v) {
        return Math.max(0, Math.min(100, v));
    }
}
