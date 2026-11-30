package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Reshuffling and open-world gaps, driven through the v1.2 app's own maths.
 *
 * <p>The app is not changed by this feature, so the only thing that matters is
 * what IT computes from the windows it is sent. {@link #simulateApp} replays
 * player.js positionAt() exactly, and the tests compare that against the
 * program's own idea of what should be playing.
 */
class RegionProgramTest {

    private static final long ANCHOR = 1_800_000_000_000L;

    private static List<MediaLibrary.Track> songs(int n) {
        List<MediaLibrary.Track> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            // Varied lengths, 60-130 s, so boundaries do not line up by accident.
            out.add(new MediaLibrary.Track("r/song" + i + ".mp3", 1, "1-" + i, 60_000 + i * 7_919L));
        }
        return out;
    }

    /** player.js positionAt(): which entry the app plays at server-clock {@code atMs}. */
    private static MediaLibrary.Track appPlays(RegionProgram.Window w, long atMs) {
        long total = w.entries().stream().mapToLong(MediaLibrary.Track::durationMs).sum();
        long t = Math.floorMod(atMs, total);
        for (MediaLibrary.Track e : w.entries()) {
            if (t < e.durationMs()) return e;
            t -= e.durationMs();
        }
        return w.entries().get(0);
    }

    /** The entry that is truly scheduled at {@code now}: what the CURRENT window says. */
    private static MediaLibrary.Track truth(RegionProgram p, long now) {
        RegionProgram.Window w = p.at(now);
        return appPlays(w, now - w.originMs());
    }

    /**
     * Drive an app the way the plugin does: the 1 s tick sends a new window only
     * when its playthrough identity changes, and the app then keeps computing
     * from the window it last received. Returns every mismatch found.
     */
    private static List<String> simulateApp(RegionProgram p, long from, long to) {
        List<String> errors = new ArrayList<>();
        RegionProgram.Window held = p.at(from);
        for (long now = from; now < to; now += 250) {
            if ((now - from) % 1000 == 0) {
                RegionProgram.Window w = p.at(now);
                if (w.identity() != held.identity()) held = w;
            }
            MediaLibrary.Track app = appPlays(held, now - held.originMs());
            MediaLibrary.Track want = truth(p, now);
            if (!app.path().equals(want.path())) {
                errors.add("t+" + (now - from) / 1000 + "s app=" + app.path() + " want=" + want.path());
                if (errors.size() > 5) break;
            }
        }
        return errors;
    }

    @Test
    @DisplayName("an app that only hears about playthrough changes never plays the wrong entry")
    void appStaysOnScheduleAcrossPlaythroughs() {
        RegionProgram p = new RegionProgram("aleforge", songs(12), true, false, 120, 300, ANCHOR);
        // ~12 playthroughs of ~19 min each.
        assertEquals(List.of(), simulateApp(p, ANCHOR, ANCHOR + 4 * 3600_000L));
    }

    @Test
    @DisplayName("the same holds in open-world mode, gaps and all")
    void appStaysOnScheduleOpenWorld() {
        RegionProgram p = new RegionProgram("default", songs(5), true, true, 120, 300, ANCHOR);
        assertEquals(List.of(), simulateApp(p, ANCHOR, ANCHOR + 4 * 3600_000L));
    }

    @Test
    @DisplayName("a player joining mid-playthrough lands on the same entry as everyone else")
    void lateJoinerAgrees() {
        RegionProgram p = new RegionProgram("aleforge", songs(12), true, true, 120, 300, ANCHOR);
        for (long now = ANCHOR; now < ANCHOR + 3 * 3600_000L; now += 37_003) {
            RegionProgram.Window early = p.at(now);
            RegionProgram fresh = new RegionProgram("aleforge", songs(12), true, true, 120, 300, ANCHOR);
            RegionProgram.Window late = fresh.at(now);
            assertEquals(appPlays(early, now - early.originMs()).path(),
                appPlays(late, now - late.originMs()).path(), "at t+" + (now - ANCHOR) / 1000 + "s");
        }
    }

    /**
     * The song order of each playthrough, recovered from what actually plays:
     * sample the schedule every second, collapse repeats, cut into runs of
     * {@code n}. Every playthrough is exactly n songs, so the cuts are exact.
     */
    private static List<List<String>> orders(RegionProgram p, int n, int playthroughs) {
        List<String> played = new ArrayList<>();
        String prev = null;
        for (long now = ANCHOR; played.size() < n * playthroughs; now += 1000) {
            MediaLibrary.Track t = truth(p, now);
            if (RegionProgram.isSilence(t)) { prev = null; continue; }
            if (!t.path().equals(prev)) played.add(t.path());
            prev = t.path();
        }
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < playthroughs; i++) out.add(played.subList(i * n, (i + 1) * n));
        return out;
    }

    @Test
    @DisplayName("each playthrough is every song once, in a new order, never opening on the last closer")
    void reshufflesEveryPlaythrough() {
        RegionProgram p = new RegionProgram("aleforge", songs(8), true, false, 120, 300, ANCHOR);
        List<List<String>> runs = orders(p, 8, 10);
        Set<List<String>> distinct = new HashSet<>(runs);
        assertTrue(distinct.size() >= 9, "orders should vary: " + distinct.size() + " distinct of 10");
        for (int i = 0; i < runs.size(); i++) {
            assertEquals(8, new HashSet<>(runs.get(i)).size(), "every song exactly once");
            if (i > 0) {
                List<String> prev = runs.get(i - 1);
                assertNotEquals(prev.get(prev.size() - 1), runs.get(i).get(0), "no back-to-back repeat");
            }
        }
    }

    @Test
    @DisplayName("open-world: song, gap, song, gap... with every gap inside the configured range")
    void openWorldShape() {
        RegionProgram p = new RegionProgram("default", songs(6), true, true, 120, 300, ANCHOR);
        List<MediaLibrary.Track> e = p.at(ANCHOR).entries();
        assertEquals(0, e.size() % 12, "whole passes of 6 songs + 6 gaps");
        for (int i = 0; i < e.size(); i++) {
            boolean silence = RegionProgram.isSilence(e.get(i));
            assertEquals(i % 2 == 1, silence, "entry " + i);
            if (silence) {
                long ms = e.get(i).durationMs();
                assertTrue(ms >= 120_000 && ms <= 300_000, "gap " + ms);
                assertEquals(ms / 1000, Silence.secondsOf(e.get(i).path()));
            }
        }
    }

    @Test
    @DisplayName("open-world swaps windows at the start of the final silence, where it cannot be heard")
    void openWorldBridgesDuringSilence() {
        RegionProgram p = new RegionProgram("default", songs(3), true, true, 120, 300, ANCHOR);
        RegionProgram.Window first = p.at(ANCHOR);
        long len = first.entries().stream().mapToLong(MediaLibrary.Track::durationMs).sum();
        MediaLibrary.Track lastGap = first.entries().get(first.entries().size() - 1);
        long gapStart = ANCHOR + len - lastGap.durationMs();

        assertEquals(0, p.at(gapStart - 1).identity(), "still the plain window just before the gap");
        RegionProgram.Window bridge = p.at(gapStart);
        assertEquals(1, bridge.identity());
        assertTrue(RegionProgram.isSilence(bridge.entries().get(0)));
        assertEquals(gapStart, bridge.originMs());
    }

    @Test
    @DisplayName("regular regions swap windows only in the last 8 s of the final song")
    void regularBridgesLate() {
        RegionProgram p = new RegionProgram("aleforge", songs(4), true, false, 120, 300, ANCHOR);
        long len = p.at(ANCHOR).entries().stream().mapToLong(MediaLibrary.Track::durationMs).sum();
        long end = ANCHOR + len;
        assertEquals(0, p.at(end - RegionProgram.BRIDGE_LEAD_MS - 1).identity());
        assertEquals(1, p.at(end - RegionProgram.BRIDGE_LEAD_MS).identity());
        assertEquals(1, p.at(end + 5_000).identity(), "and the plain next window has the same identity");
    }

    @Test
    @DisplayName("small regions are packed into windows of 2h+, so the swap stays rare")
    void smallRegionsSwapRarely() {
        RegionProgram p = new RegionProgram("barbastion", songs(4), true, false, 120, 300, ANCHOR);
        List<MediaLibrary.Track> w = p.at(ANCHOR).entries();
        long len = w.stream().mapToLong(MediaLibrary.Track::durationMs).sum();
        assertTrue(len >= RegionProgram.MIN_WINDOW_MS, "window " + len / 60_000 + " min");
        assertEquals(0, w.size() % 4, "whole passes only");
        for (int i = 4; i < w.size(); i += 4) {
            assertNotEquals(w.get(i - 1).path(), w.get(i).path(), "no repeat across a pass boundary");
            assertEquals(4, new HashSet<>(w.subList(i, i + 4)).size(), "every song once per pass");
        }
    }

    @Test
    @DisplayName("nothing to vary: one fixed list, never re-sent")
    void fixedOrderNeverChanges() {
        RegionProgram p = new RegionProgram("cloister", songs(4), false, false, 120, 300, ANCHOR);
        for (long now = ANCHOR; now < ANCHOR + 3600_000L; now += 60_000) {
            RegionProgram.Window w = p.at(now);
            assertEquals(0, w.identity());
            assertEquals(ANCHOR, w.originMs());
        }
    }

    @Test
    @DisplayName("a restart (new anchor) brings a different order")
    void newAnchorNewOrder() {
        List<MediaLibrary.Track> a = new RegionProgram("aleforge", songs(10), true, false, 1, 1, ANCHOR)
            .at(ANCHOR).entries();
        List<MediaLibrary.Track> b = new RegionProgram("aleforge", songs(10), true, false, 1, 1, ANCHOR + 1)
            .at(ANCHOR + 1).entries();
        assertNotEquals(a, b);
    }

    // ---- wire format ----------------------------------------------------------

    @Test
    @DisplayName("serverNow is time into the window, so the app lands exactly where the program is")
    void serverNowIsWindowRelative() {
        RegionProgram p = new RegionProgram("default", songs(3), true, true, 120, 300, ANCHOR);
        long now = ANCHOR + 1234_567;
        RegionProgram.Window w = p.at(now);
        RegionCommand cmd = new RegionCommand("default", 100, 1500, true, true, songs(3), null,
            w.entries(), w.originMs(), ANCHOR + ":" + w.identity());
        String json = cmd.toPlayRegionJson(1, now);
        assertTrue(json.contains("\"serverNow\":" + (now - w.originMs())), json);
        assertTrue(json.contains("~silence/"), "gaps are on the wire as tracks");
        assertTrue(cmd.shared());
    }

    @Test
    @DisplayName("silence paths round-trip and every requested range is consistent")
    void silenceRanges() throws IOException {
        MediaLibrary.Track t = Silence.track(150);
        assertEquals(150, Silence.secondsOf(t.path()));
        assertEquals(-1, Silence.secondsOf("~silence/99999s/ .mp3"), "capped");
        assertEquals(-1, Silence.secondsOf("aleforge/song.mp3"));
        assertFalse(Silence.secondsOf("~silence/abc s/ .mp3") > 0);

        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        Silence.write(whole, 7, 0, Silence.sizeOf(7));
        byte[] all = whole.toByteArray();
        ByteArrayOutputStream part = new ByteArrayOutputStream();
        Silence.write(part, 7, 100, 777);
        assertEquals(java.util.Arrays.toString(java.util.Arrays.copyOfRange(all, 100, 877)),
            java.util.Arrays.toString(part.toByteArray()));
    }
}
