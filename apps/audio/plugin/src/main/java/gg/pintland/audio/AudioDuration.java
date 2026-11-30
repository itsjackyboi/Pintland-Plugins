package gg.pintland.audio;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/**
 * Reads a track's length straight from the file, server-side.
 *
 * <p><b>Why this exists.</b> v1.2 only learned durations from clients: a player
 * had to listen to a track before the server knew how long it was, and a region
 * gets a shared timeline only once EVERY track in it has a length. One unheard
 * track kept the whole region out of sync. Worse, the learned values were keyed
 * by size + mtime, so re-uploading the library on 2026-10-31 orphaned 71 of
 * them at once. Reading the header here means a region is shareable the moment
 * its files land, with no listening required.
 *
 * <p>Formats: MP3 (Xing/Info, VBRI, or a full frame walk), Ogg Vorbis/Opus,
 * FLAC, WAV. M4A/AAC return -1 and fall back to client-learned durations.
 *
 * <p>Never throws on a bad file: anything unreadable returns -1, which simply
 * means "unknown" to the caller.
 */
final class AudioDuration {

    private AudioDuration() { }

    /**
     * @return duration in milliseconds, or -1 if it could not be determined.
     *
     * <p>Opened through the Path, never {@code file.toFile()}: see
     * {@link MediaServer} for why toFile() cannot open accented/CJK names on a
     * host whose filename charset is not UTF-8.
     */
    static long millisOf(Path file) {
        String ext = MediaLibrary.extensionOf(file.getFileName().toString());
        try (In raf = new In(FileChannel.open(file, StandardOpenOption.READ))) {
            return switch (ext.toLowerCase(Locale.ROOT)) {
                case "mp3" -> mp3(raf);
                case "ogg", "opus" -> ogg(raf);
                case "flac" -> flac(raf);
                case "wav" -> wav(raf);
                default -> -1;
            };
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    // ---- MP3 ----------------------------------------------------------------

    private static final int[][] BITRATES = {
        // MPEG-1 layer I, II, III
        {0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448},
        {0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384},
        {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320},
        // MPEG-2/2.5 layer I, then II and III (shared table)
        {0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256},
        {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160},
    };
    private static final int[] RATES_V1 = {44100, 48000, 32000};

    /** A decoded MPEG audio frame header. */
    private record Frame(boolean v1, int layer, int sampleRate, int length, int samples, boolean mono) { }

    /** Decode a 4-byte frame header, or null if it is not one. */
    private static Frame frame(int h) {
        if ((h & 0xFFE00000) != 0xFFE00000) return null;
        int ver = (h >>> 19) & 3;          // 0 = 2.5, 2 = 2, 3 = 1
        int layerBits = (h >>> 17) & 3;    // 1 = III, 2 = II, 3 = I
        int brIdx = (h >>> 12) & 15;
        int srIdx = (h >>> 10) & 3;
        if (ver == 1 || layerBits == 0 || brIdx == 0 || brIdx == 15 || srIdx == 3) return null;
        boolean v1 = ver == 3;
        int layer = 4 - layerBits;
        int sr = RATES_V1[srIdx] >> (v1 ? 0 : ver == 2 ? 1 : 2);
        int table = v1 ? layer - 1 : (layer == 1 ? 3 : 4);
        int br = BITRATES[table][brIdx] * 1000;
        int pad = (h >>> 9) & 1;
        boolean mono = ((h >>> 6) & 3) == 3;
        int samples;
        int len;
        if (layer == 1) {
            samples = 384;
            len = (12 * br / sr + pad) * 4;
        } else {
            samples = (layer == 3 && !v1) ? 576 : 1152;
            len = (samples / 8) * br / sr + pad;
        }
        return len < 4 ? null : new Frame(v1, layer, sr, len, samples, mono);
    }

    private static long mp3(In raf) throws IOException {
        long size = raf.length();
        long pos = id3v2Size(raf);

        // Find the first frame that is followed by another valid frame. A lone
        // sync pattern inside album art or junk data is common; two in a row at
        // the right spacing is not.
        Frame first = null;
        long limit = Math.min(size - 4, pos + 256 * 1024);
        for (; pos < limit; pos++) {
            raf.seek(pos);
            Frame f = frame(raf.readInt());
            if (f == null || pos + f.length() + 4 > size) continue;
            raf.seek(pos + f.length());
            if (frame(raf.readInt()) != null) { first = f; break; }
        }
        if (first == null) return -1;

        // Xing / Info (LAME, FFmpeg) and VBRI (Fraunhofer) carry a frame count.
        int sideInfo = first.v1() ? (first.mono() ? 17 : 32) : (first.mono() ? 9 : 17);
        byte[] buf = new byte[Math.min(first.length(), 256)];
        raf.seek(pos);
        raf.readFully(buf, 0, Math.min(buf.length, (int) (size - pos)));
        int x = 4 + sideInfo;
        if (x + 12 <= buf.length && (tag(buf, x, "Xing") || tag(buf, x, "Info"))) {
            int flags = int32(buf, x + 4);
            if ((flags & 1) != 0) {
                long frames = int32(buf, x + 8) & 0xFFFFFFFFL;
                if (frames > 0) return frames * first.samples() * 1000L / first.sampleRate();
            }
        }
        int v = 4 + 32;
        if (v + 18 <= buf.length && tag(buf, v, "VBRI")) {
            long frames = int32(buf, v + 14) & 0xFFFFFFFFL;
            if (frames > 0) return frames * first.samples() * 1000L / first.sampleRate();
        }

        // No header: walk every frame. Reads 4 bytes per frame, not the audio.
        long samples = 0;
        int rate = first.sampleRate();
        while (pos + 4 <= size) {
            raf.seek(pos);
            Frame f = frame(raf.readInt());
            if (f == null || f.sampleRate() != rate) break;   // trailing ID3v1/APE tag
            samples += f.samples();
            pos += f.length();
        }
        return samples == 0 ? -1 : samples * 1000L / rate;
    }

    /** Bytes to skip for a leading ID3v2 tag (0 if none). */
    private static long id3v2Size(In raf) throws IOException {
        if (raf.length() < 10) return 0;
        byte[] h = new byte[10];
        raf.seek(0);
        raf.readFully(h);
        if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') return 0;
        long syncsafe = ((h[6] & 0x7F) << 21) | ((h[7] & 0x7F) << 14) | ((h[8] & 0x7F) << 7) | (h[9] & 0x7F);
        boolean footer = (h[5] & 0x10) != 0;
        return 10 + syncsafe + (footer ? 10 : 0);
    }

    // ---- Ogg ------------------------------------------------------------------

    private static long ogg(In raf) throws IOException {
        // First page: identification header gives the rate (Opus is always 48k
        // on the granule clock, minus its pre-skip).
        byte[] head = new byte[Math.min(512, (int) raf.length())];
        raf.seek(0);
        raf.readFully(head);
        if (!tag(head, 0, "OggS")) return -1;
        int segs = head[26] & 0xFF;
        int body = 27 + segs;
        long rate;
        long preSkip = 0;
        if (body + 16 <= head.length && head[body] == 1 && tag(head, body + 1, "vorbis")) {
            rate = int32le(head, body + 12) & 0xFFFFFFFFL;
        } else if (body + 12 <= head.length && tag(head, body, "OpusHead")) {
            rate = 48000;
            preSkip = (head[body + 10] & 0xFF) | ((head[body + 11] & 0xFF) << 8);
        } else {
            return -1;
        }
        if (rate <= 0) return -1;

        // Last page's granule position = total samples.
        long len = raf.length();
        int tailLen = (int) Math.min(len, 64 * 1024);
        byte[] tail = new byte[tailLen];
        raf.seek(len - tailLen);
        raf.readFully(tail);
        for (int i = tailLen - 14; i >= 0; i--) {
            if (tag(tail, i, "OggS")) {
                long granule = int64le(tail, i + 6);
                if (granule <= 0) return -1;
                return Math.max(0, granule - preSkip) * 1000L / rate;
            }
        }
        return -1;
    }

    // ---- FLAC -----------------------------------------------------------------

    private static long flac(In raf) throws IOException {
        long start = id3v2Size(raf);
        byte[] b = new byte[42];
        raf.seek(start);
        raf.readFully(b);
        if (!tag(b, 0, "fLaC") || (b[4] & 0x7F) != 0) return -1;   // STREAMINFO must be first
        int s = 8;                                                 // STREAMINFO data
        long rate = ((b[s + 10] & 0xFFL) << 12) | ((b[s + 11] & 0xFFL) << 4) | ((b[s + 12] & 0xF0L) >> 4);
        long total = ((b[s + 13] & 0x0FL) << 32) | (int32(b, s + 14) & 0xFFFFFFFFL);
        return rate == 0 || total == 0 ? -1 : total * 1000L / rate;
    }

    // ---- WAV ------------------------------------------------------------------

    private static long wav(In raf) throws IOException {
        byte[] h = new byte[12];
        raf.seek(0);
        raf.readFully(h);
        if (!tag(h, 0, "RIFF") || !tag(h, 8, "WAVE")) return -1;
        long pos = 12;
        long byteRate = 0;
        byte[] ch = new byte[8];
        while (pos + 8 <= raf.length()) {
            raf.seek(pos);
            raf.readFully(ch);
            long size = int32le(ch, 4) & 0xFFFFFFFFL;
            if (tag(ch, 0, "fmt ")) {
                byte[] fmt = new byte[16];
                raf.readFully(fmt);
                byteRate = int32le(fmt, 8) & 0xFFFFFFFFL;
            } else if (tag(ch, 0, "data")) {
                // Some writers leave the size at 0 / 0xFFFFFFFF while streaming.
                long data = Math.min(size, raf.length() - pos - 8);
                return byteRate == 0 ? -1 : data * 1000L / byteRate;
            }
            pos += 8 + size + (size & 1);
        }
        return -1;
    }

    /** The slice of RandomAccessFile's API used above, over a Path-opened channel. */
    private static final class In implements AutoCloseable {
        private final FileChannel ch;
        private long pos;

        In(FileChannel ch) {
            this.ch = ch;
        }

        long length() throws IOException {
            return ch.size();
        }

        void seek(long p) {
            pos = p;
        }

        void readFully(byte[] b) throws IOException {
            readFully(b, 0, b.length);
        }

        void readFully(byte[] b, int off, int len) throws IOException {
            ByteBuffer buf = ByteBuffer.wrap(b, off, len);
            while (buf.hasRemaining()) {
                int n = ch.read(buf, pos);
                if (n < 0) throw new EOFException();
                pos += n;
            }
        }

        int readInt() throws IOException {
            byte[] b = new byte[4];
            readFully(b);
            return int32(b, 0);
        }

        @Override
        public void close() throws IOException {
            ch.close();
        }
    }

    // ---- bytes ----------------------------------------------------------------

    private static boolean tag(byte[] b, int off, String s) {
        if (off < 0 || off + s.length() > b.length) return false;
        for (int i = 0; i < s.length(); i++) if (b[off + i] != (byte) s.charAt(i)) return false;
        return true;
    }

    private static int int32(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    private static int int32le(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    private static long int64le(byte[] b, int o) {
        return (int32le(b, o) & 0xFFFFFFFFL) | ((long) int32le(b, o + 4) << 32);
    }
}
