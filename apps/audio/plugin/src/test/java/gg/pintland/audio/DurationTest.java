package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Shared listening needs a length for EVERY track in a region. These cover the
 * two ways one is obtained (read from the file, learned from a client) and the
 * re-upload case that orphaned 71 learned lengths in v1.2.
 */
class DurationTest {

    /** MPEG-1 Layer III, 128 kbps, 44.1 kHz, stereo, no padding: 417-byte frames. */
    private static final int HDR_128 = 0xFFFB9000;
    private static final int FRAME_128 = 417;

    private static byte[] cbrMp3(int frames, boolean withId3) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (withId3) {
            out.writeBytes(new byte[] {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 20});
            out.writeBytes(new byte[20]);
        }
        for (int i = 0; i < frames; i++) {
            byte[] f = new byte[FRAME_128];
            ByteBuffer.wrap(f).putInt(HDR_128);
            out.writeBytes(f);
        }
        return out.toByteArray();
    }

    @Test
    @DisplayName("MP3 with no header: every frame is walked")
    void mp3FrameWalk(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("a.mp3");
        Files.write(f, cbrMp3(1000, true));
        // 1000 frames * 1152 samples / 44100 Hz = 26.122 s
        assertEquals(26122, AudioDuration.millisOf(f));
    }

    @Test
    @DisplayName("MP3 Xing header frame count wins over walking")
    void mp3Xing(@TempDir Path dir) throws IOException {
        byte[] data = cbrMp3(10, false);
        int x = 4 + 32;   // stereo MPEG-1 side info
        ByteBuffer b = ByteBuffer.wrap(data);
        b.position(x);
        b.put("Xing".getBytes(StandardCharsets.US_ASCII)).putInt(1).putInt(5000);
        Path f = dir.resolve("vbr.mp3");
        Files.write(f, data);
        assertEquals(5000L * 1152 * 1000 / 44100, AudioDuration.millisOf(f));
    }

    @Test
    void wav(@TempDir Path dir) throws IOException {
        int byteRate = 44100 * 2 * 2;
        int dataLen = byteRate * 3;   // 3 seconds
        ByteBuffer b = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + dataLen).put("WAVE".getBytes());
        b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2)
         .putInt(44100).putInt(byteRate).putShort((short) 4).putShort((short) 16);
        b.put("data".getBytes()).putInt(dataLen);
        Path f = dir.resolve("a.wav");
        Files.write(f, b.array());
        assertEquals(3000, AudioDuration.millisOf(f));
    }

    @Test
    void flac(@TempDir Path dir) throws IOException {
        byte[] d = new byte[42];
        System.arraycopy("fLaC".getBytes(), 0, d, 0, 4);
        d[4] = (byte) 0x80; d[7] = 34;                 // last-block STREAMINFO, length 34
        long rate = 48000, total = 48000L * 7;         // 7 seconds
        int s = 8;
        d[s + 10] = (byte) (rate >> 12);
        d[s + 11] = (byte) (rate >> 4);
        d[s + 12] = (byte) ((rate & 0xF) << 4);
        d[s + 13] = (byte) ((total >> 32) & 0x0F);
        ByteBuffer.wrap(d, s + 14, 4).putInt((int) total);
        Path f = dir.resolve("a.flac");
        Files.write(f, d);
        assertEquals(7000, AudioDuration.millisOf(f));
    }

    @Test
    @DisplayName("garbage and unsupported formats are 'unknown', never an exception")
    void unknownIsMinusOne(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("junk.mp3"), "not audio at all");
        Files.writeString(dir.resolve("a.m4a"), "whatever");
        assertEquals(-1, AudioDuration.millisOf(dir.resolve("junk.mp3")));
        assertEquals(-1, AudioDuration.millisOf(dir.resolve("a.m4a")));
        assertEquals(-1, AudioDuration.millisOf(dir.resolve("missing.mp3")));
    }

    // ---- DurationStore ------------------------------------------------------

    @Test
    @DisplayName("a re-upload (same size, new mtime) still finds the learned length")
    void matchesAcrossReupload(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("durations.tsv");
        Files.writeString(f, "# header\n"
            + "aleforge/Omby.mp3\t4553521-19fe4aa8ba0\t246200\n"
            + "aleforge/Omby.mp3\t4553521-1a19020b4e3\t246200\n"
            + "tavern/x.mp3\tnot-a-number\tgarbage\n");
        DurationStore s = new DurationStore(f);
        s.load();
        assertEquals(2, s.size(), "malformed line skipped, good ones kept");

        assertEquals(246200L, s.learned("aleforge/Omby.mp3", "4553521-ffffffffff", 4553521));
        assertNull(s.learned("aleforge/Omby.mp3", "999-ffffffffff", 999), "different size = different file");
        assertNull(s.learned("aleforge/Other.mp3", "4553521-19fe4aa8ba0", 4553521));
    }

    @Test
    @DisplayName("saving keeps every existing row and only appends")
    void keepsExistingRows(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("durations.tsv");
        Files.writeString(f, "a/one.mp3\t100-1\t5000\nold/gone.mp3\t200-2\t6000\n");
        DurationStore s = new DurationStore(f);
        s.load();

        assertFalse(s.record("a/one.mp3", "100-99", 5100), "same file already measured");
        assertTrue(s.record("a/two.mp3", "300-3", 7000));
        s.saveIfDirty();

        List<String> lines = Files.readAllLines(f).stream().filter(l -> !l.startsWith("#")).toList();
        assertEquals(List.of("a/one.mp3\t100-1\t5000", "old/gone.mp3\t200-2\t6000", "a/two.mp3\t300-3\t7000"), lines);
    }

    // ---- precedence -----------------------------------------------------------

    @Test
    @DisplayName("a logged length overrides the file's, unless it is more than 5 s off")
    void learnedOverridesParsedWithinTolerance() {
        // Thatchers Last Toast FLTK Edition: parsed 205923, logged 206300.
        assertEquals(206300, PintlandAudioPlugin.chooseDuration(205923, 206300L));
        // Exactly at the limit still counts as agreeing.
        assertEquals(15000, PintlandAudioPlugin.chooseDuration(10000, 15000L));
        // Devil's in the Water: a Chromium VBR estimate, 46 s too long.
        assertEquals(229381, PintlandAudioPlugin.chooseDuration(229381, 275200L));
        // tavern/2129885028.mp3: logged at almost double the real length.
        assertEquals(120607, PintlandAudioPlugin.chooseDuration(120607, 229200L));
    }

    @Test
    @DisplayName("each source stands alone when the other is missing")
    void eitherSourceAlone() {
        assertEquals(26122, PintlandAudioPlugin.chooseDuration(26122, null), "file only");
        assertEquals(180000, PintlandAudioPlugin.chooseDuration(0, 180000L), "m4a: logged only");
        assertEquals(0, PintlandAudioPlugin.chooseDuration(0, null), "unknown keeps the region solo");
        assertEquals(0, PintlandAudioPlugin.chooseDuration(-1, 0L), "never negative");
    }

    // ---- wiring ---------------------------------------------------------------

    @Test
    @DisplayName("the library reports a parsed length and serves by indexed name")
    void libraryCarriesDuration(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("rotto/Mộc Châu (醉).mp3");
        Files.createDirectories(f.getParent());
        Files.write(f, cbrMp3(1000, false));
        MediaLibrary lib = new MediaLibrary(dir);
        lib.scan();
        MediaLibrary.Snapshot s = lib.scan();

        MediaLibrary.Track t = s.forRegion("rotto").get(0);
        assertEquals(26122, t.durationMs());
        assertNotNull(lib.resolve(t.path()), "the exact name sent to clients must resolve");
    }

    @Test
    @DisplayName("shared only when every track has a length; serverNow stamped at send time")
    void regionCommandShared() {
        var known = new MediaLibrary.Track("r/a.mp3", 1, "1-1", 1000);
        var unknown = new MediaLibrary.Track("r/b.mp3", 1, "1-1", 0);
        RegionCommand all = new RegionCommand("r", 100, 1500, true, true, List.of(known), null);
        RegionCommand partial = new RegionCommand("r", 100, 1500, true, true, List.of(known, unknown), null);

        assertTrue(all.shared());
        assertFalse(partial.shared());
        String json = all.toPlayRegionJson(7, 123456789L);
        assertTrue(json.contains("\"shared\":true"), json);
        assertTrue(json.contains("\"serverNow\":123456789"), json);
        assertTrue(json.contains("\"durationMs\":1000"), json);
        assertFalse(all.signature().equals(
            new RegionCommand("r", 100, 1500, true, true, List.of(known.withDuration(999)), null).signature()),
            "a duration change must defeat redundancy suppression");
    }
}
