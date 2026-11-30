package gg.pintland.audio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * What a shared region plays, as an endless sequence of "playthroughs".
 *
 * <p>A playthrough is every song once, in an order that is reshuffled for each
 * playthrough (never opening with the song that closed the previous one). In
 * open-world mode a silence of random length follows every song, so a
 * playthrough always ENDS on a silence -- which matters below.
 *
 * <p><b>Fitting this into the v1.2 app without changing it.</b> The app loops a
 * fixed list: position = (clock % total length). It cannot reshuffle by itself.
 * So the server hands it a <em>window</em> and controls the clock:
 * <ul>
 *   <li>Normally the window is the current playthrough, and the clock it gets
 *       ({@code serverNow}) is time since that playthrough began.</li>
 *   <li>Shortly before the playthrough ends, the window becomes
 *       {@code [current last entry] + next playthrough}, with the clock set so
 *       the app is exactly where it already was. The app crosses into the next
 *       playthrough on its own, and never reaches the point where it would loop
 *       back to the old order.</li>
 * </ul>
 * Swapping the window makes the app re-cue the entry it is already on: a 1.5s
 * crossfade of that entry with itself. In open-world mode the swap happens at
 * the start of the final silence, so nobody can hear it. In regular regions it
 * is placed in the last {@link #BRIDGE_LEAD_MS} of the final song.
 *
 * <p>Everything is a pure function of (region, songs, settings, anchor, time),
 * so every player is handed an identical schedule. Not thread-safe; the plugin
 * uses it on the main thread only.
 */
final class RegionProgram {

    /** How far before the end of a playthrough's final SONG the next window is sent. */
    static final long BRIDGE_LEAD_MS = 8000;

    /**
     * @param entries  what the app should loop
     * @param originMs wall-clock time at which position 0 of {@code entries} played
     * @param identity which playthrough this window belongs to; equal identities
     *                 are interchangeable, which keeps the heartbeat from re-sending
     */
    record Window(List<MediaLibrary.Track> entries, long originMs, long identity) { }

    private final List<MediaLibrary.Track> songs;
    private final boolean shuffle;
    private final boolean openWorld;
    private final int gapMinSec;
    private final int gapMaxSec;
    private final long anchorMs;
    private final long seed;
    /** False when every playthrough would be identical; then the app can just loop. */
    private final boolean varies;

    // Cursor: the playthrough containing the most recent at() time.
    private long index = -1;
    private long startMs;
    private List<MediaLibrary.Track> entries;
    private long lengthMs;

    RegionProgram(String region, List<MediaLibrary.Track> songs, boolean shuffle, boolean openWorld,
                  int gapMinSec, int gapMaxSec, long anchorMs) {
        if (songs.isEmpty()) throw new IllegalArgumentException("a program needs at least one song");
        for (MediaLibrary.Track t : songs) {
            if (t.durationMs() <= 0) throw new IllegalArgumentException("unknown length: " + t.path());
        }
        this.songs = List.copyOf(songs);
        this.shuffle = shuffle;
        this.openWorld = openWorld;
        this.gapMinSec = Math.min(gapMinSec, gapMaxSec);
        this.gapMaxSec = Math.max(gapMinSec, gapMaxSec);
        this.anchorMs = anchorMs;
        // Anchor is part of the seed, so a server restart also brings a fresh order.
        this.seed = region.hashCode() * 1_000_003L ^ anchorMs;
        this.varies = (shuffle && songs.size() > 1) || (openWorld && this.gapMaxSec > this.gapMinSec);
    }

    /** The window a player should be on at wall-clock time {@code nowMs}. */
    Window at(long nowMs) {
        long now = Math.max(nowMs, anchorMs);

        if (!varies) {
            // Every playthrough identical: one list, and the app's own modulo loops it.
            if (entries == null) { entries = playthrough(0, null); index = 0; startMs = anchorMs; }
            return new Window(entries, anchorMs, 0);
        }

        if (entries == null) {
            index = 0;
            startMs = anchorMs;
            entries = playthrough(0, null);
            lengthMs = total(entries);
        }
        while (now >= startMs + lengthMs) {
            MediaLibrary.Track closing = lastSong(entries);
            startMs += lengthMs;
            index++;
            entries = playthrough(index, closing);
            lengthMs = total(entries);
        }

        // Where in the playthrough are we?
        long offset = now - startMs;
        int last = entries.size() - 1;
        long lastStart = lengthMs - entries.get(last).durationMs();
        boolean onLast = offset >= lastStart;
        boolean lastIsSilence = isSilence(entries.get(last));

        if (onLast && (lastIsSilence || now >= startMs + lengthMs - BRIDGE_LEAD_MS)) {
            List<MediaLibrary.Track> bridge = new ArrayList<>();
            bridge.add(entries.get(last));
            bridge.addAll(playthrough(index + 1, lastSong(entries)));
            return new Window(List.copyOf(bridge), startMs + lastStart, index + 1);
        }
        return new Window(entries, startMs, index);
    }

    /**
     * Window {@code k}: one or more passes, each pass every song once in a fresh
     * order, packed until the window covers {@link #MIN_WINDOW_MS}. Packing is
     * what keeps the window swap (and its 1.5s overlap) rare in SMALL regions:
     * without it a 4-song region would swap every ~16 minutes. Deterministic:
     * the same k always gives the same list.
     */
    private List<MediaLibrary.Track> playthrough(long k, MediaLibrary.Track previousClosing) {
        Random rnd = new Random(seed + k * 0x9E3779B97F4A7C15L);
        List<MediaLibrary.Track> out = new ArrayList<>();
        MediaLibrary.Track closing = previousClosing;
        long length = 0;
        do {
            List<MediaLibrary.Track> order = new ArrayList<>(songs);
            if (shuffle && order.size() > 1) {
                Collections.shuffle(order, rnd);
                // Never open a pass with the song that just closed the previous one.
                if (closing != null && order.get(0).path().equals(closing.path())) {
                    Collections.swap(order, 0, 1 + rnd.nextInt(order.size() - 1));
                }
            }
            for (MediaLibrary.Track song : order) {
                out.add(song);
                length += song.durationMs();
                if (openWorld) {
                    MediaLibrary.Track gap = Silence.track(gapMinSec + rnd.nextInt(gapMaxSec - gapMinSec + 1));
                    out.add(gap);
                    length += gap.durationMs();
                }
            }
            closing = order.get(order.size() - 1);
        } while (length < MIN_WINDOW_MS && out.size() < MAX_WINDOW_ENTRIES);
        return List.copyOf(out);
    }

    /** A window is packed with passes until it lasts at least this long. */
    static final long MIN_WINDOW_MS = Long.getLong("pintland.minWindowMs", 2 * 3600_000L);   // JVM flag: tests only
    /** ...but never grows past this many entries (keeps the message small). */
    static final int MAX_WINDOW_ENTRIES = 400;

    private static long total(List<MediaLibrary.Track> list) {
        long sum = 0;
        for (MediaLibrary.Track t : list) sum += t.durationMs();
        return sum;
    }

    private static MediaLibrary.Track lastSong(List<MediaLibrary.Track> list) {
        for (int i = list.size() - 1; i >= 0; i--) {
            if (!isSilence(list.get(i))) return list.get(i);
        }
        return null;
    }

    static boolean isSilence(MediaLibrary.Track t) {
        return t.path().startsWith(Silence.PREFIX);
    }
}
