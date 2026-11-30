package gg.pintland.audio;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Generated silent MP3s, used as the gaps in open-world regions.
 *
 * <p><b>Why a file and not just "nothing".</b> The v1.2 app on players' PCs knows
 * only tracks: a shared timeline is a list of files with lengths, and each one
 * is fetched and played. A silence the app can schedule therefore has to be a
 * real, decodable file of exactly the right length. Doing it this way keeps
 * open-world mode a server-only change -- no player has to reinstall.
 *
 * <p>The file is MPEG-2 Layer III, 16 kHz mono at 8 kbps: 36-byte frames of
 * 36 ms each, so about 1 KB per second of silence (a 5-minute gap is ~300 KB,
 * cached by the app after the first play). Frame 0 is a LAME-style "Info" frame
 * carrying the exact frame count, so the decoder reports a precise duration.
 * Every other frame is a header followed by zeroed side info, which decodes to
 * digital silence. Nothing is held in memory: bytes are produced on the fly for
 * whatever range is requested.
 */
final class Silence {

    private Silence() { }

    static final String PREFIX = "~silence/";
    static final int FRAME_BYTES = 36;
    static final int FRAME_MS = 36;
    private static final byte[] HEADER = {(byte) 0xFF, (byte) 0xF3, (byte) 0x18, (byte) 0xC0};
    /** Byte offset of the Info tag: 4-byte header + 9 bytes of MPEG-2 mono side info. */
    private static final int INFO_AT = 13;

    /**
     * The track entry for a gap of {@code seconds}.
     *
     * <p>The file name is a single space, so the app's title-from-filename logic
     * yields an empty string: the "now playing" line goes blank during a gap,
     * the way it would if the music had simply stopped.
     */
    static MediaLibrary.Track track(int seconds) {
        return new MediaLibrary.Track(PREFIX + seconds + "s/ .mp3", sizeOf(seconds), etagOf(seconds),
            seconds * 1000L);
    }

    /** Seconds for a {@code ~silence/<n>s/...} path, or -1 if it is not one. */
    static int secondsOf(String path) {
        if (path == null || !path.startsWith(PREFIX)) return -1;
        int end = path.indexOf("s/", PREFIX.length());
        if (end < 0) return -1;
        try {
            int s = Integer.parseInt(path.substring(PREFIX.length(), end));
            return s >= 1 && s <= RegionOverrides.MAX_GAP_SEC ? s : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String etagOf(int seconds) {
        return "silence-v1-" + seconds;
    }

    /** Audio frames needed to cover {@code seconds}, rounded up. */
    static long audioFrames(int seconds) {
        return (seconds * 1000L + FRAME_MS - 1) / FRAME_MS;
    }

    static long sizeOf(int seconds) {
        return (audioFrames(seconds) + 1) * FRAME_BYTES;   // +1 for the Info frame
    }

    /** Write bytes [start, start+length) of the file for {@code seconds}. */
    static void write(OutputStream out, int seconds, long start, long length) throws IOException {
        byte[] info = infoFrame(audioFrames(seconds));
        byte[] plain = new byte[FRAME_BYTES];
        System.arraycopy(HEADER, 0, plain, 0, HEADER.length);

        byte[] buf = new byte[64 * 1024];
        int n = 0;
        for (long p = start, end = start + length; p < end; p++) {
            int in = (int) (p % FRAME_BYTES);
            buf[n++] = (p < FRAME_BYTES ? info : plain)[in];
            if (n == buf.length) { out.write(buf, 0, n); n = 0; }
        }
        if (n > 0) out.write(buf, 0, n);
    }

    private static byte[] infoFrame(long frames) {
        byte[] f = new byte[FRAME_BYTES];
        System.arraycopy(HEADER, 0, f, 0, HEADER.length);
        f[INFO_AT] = 'I'; f[INFO_AT + 1] = 'n'; f[INFO_AT + 2] = 'f'; f[INFO_AT + 3] = 'o';
        f[INFO_AT + 7] = 1;   // flags: frame count present
        f[INFO_AT + 8] = (byte) (frames >>> 24);
        f[INFO_AT + 9] = (byte) (frames >>> 16);
        f[INFO_AT + 10] = (byte) (frames >>> 8);
        f[INFO_AT + 11] = (byte) frames;
        return f;
    }
}
