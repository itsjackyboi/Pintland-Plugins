package gg.pintland.audio;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Serves the music library over HTTP with range support.
 *
 * <p><b>Token-gated, and not for secrecy.</b> Many royalty-free licences permit
 * use but forbid redistributing the files as standalone downloads. An open
 * directory would be redistribution; a gated stream to a paired player is not.
 *
 * <p><b>Streams with a bounded buffer, always.</b> The game host this runs on was
 * measured at 7.24 GB of 10 GB heap in use. Five players pulling a 10 MB track
 * with a read-it-all-then-write implementation would be 50 MB of transient heap
 * on a server that has little to spare, so the file is never fully materialised.
 */
final class MediaServer {

    private static final int BUFFER_BYTES = 64 * 1024;
    /**
     * Per-player cap. A 1.4 app downloads one file at a time; a 1.2 app can hold
     * three (current deck, preload, and its duplicate cache download).
     */
    private static final int MAX_STREAMS_PER_PLAYER = 6;
    /** Update bundle names: no separators, nothing to traverse with. */
    private static final Pattern SAFE_FILE = Pattern.compile("^[A-Za-z0-9._-]{1,128}$");

    private static final Pattern RANGE = Pattern.compile("^bytes=(\\d*)-(\\d*)$");

    private static final Map<String, String> CONTENT_TYPES = Map.of(
        "mp3", "audio/mpeg",
        "ogg", "audio/ogg",
        "opus", "audio/ogg",
        "flac", "audio/flac",
        "wav", "audio/wav",
        "m4a", "audio/mp4",
        "aac", "audio/aac");

    private final int port;
    private final MediaLibrary library;
    private final TokenStore tokens;
    private final Consumer<String> log;
    private final Consumer<String> warn;
    private final Map<UUID, AtomicInteger> streams = new ConcurrentHashMap<>();
    /** "~ambient/..", "~sounds/..", "~events/.." -> their libraries. */
    private final Map<String, MediaLibrary> prefixed = new ConcurrentHashMap<>();
    private volatile Path appUpdateDir;

    private HttpServer server;
    private ExecutorService pool;

    MediaServer(int port, MediaLibrary library, TokenStore tokens,
                Consumer<String> log, Consumer<String> warn) {
        this.port = port;
        this.library = library;
        this.tokens = tokens;
        this.log = log;
        this.warn = warn;
    }

    /** Serve {@code lib} under {@code /media/~<prefix>/}. */
    MediaServer withLibrary(String prefix, MediaLibrary lib) {
        prefixed.put(prefix, lib);
        return this;
    }

    /** Serve signed app updates from {@code dir} under {@code /media/~app/}. */
    MediaServer withAppUpdateDir(Path dir) {
        this.appUpdateDir = dir;
        return this;
    }

    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        // One virtual thread per request. v1.1-1.3 used a FIXED pool of 4 shared
        // by every player, and a media transfer holds its thread for as long as
        // the client keeps the connection open -- Chromium reads a track slowly,
        // in step with playback. Two players with a song and a preload each, plus
        // a 1.2 app's duplicate cache download, filled the pool, and the next
        // player into a region queued behind them in silence. Virtual threads
        // park for free while blocked on a slow socket, so that cannot happen.
        pool = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(pool);
        server.createContext("/media/", this::handleMedia);
        server.createContext("/health", ex -> respond(ex, 200, "text/plain", "ok"));
        server.start();
        log.accept("media server listening on port " + port);
    }

    void stop() {
        if (server != null) server.stop(1);
        if (pool != null) pool.shutdownNow();
    }

    int port() {
        return port;
    }

    private void handleMedia(HttpExchange ex) throws IOException {
        try {
            if (!"GET".equals(ex.getRequestMethod()) && !"HEAD".equals(ex.getRequestMethod())) {
                respond(ex, 405, "text/plain", "method not allowed");
                return;
            }

            String query = ex.getRequestURI().getRawQuery();
            UUID player = tokens.lookup(paramOf(query, "token"));
            if (player == null) {
                respond(ex, 401, "text/plain", "unauthorized");
                return;
            }

            String raw = ex.getRequestURI().getRawPath();
            String rel = URLDecoder.decode(raw.substring("/media/".length()), StandardCharsets.UTF_8);

            // Open-world gaps: generated, never on disk. See Silence.
            int silenceSec = Silence.secondsOf(rel);
            if (silenceSec > 0) {
                serveSilence(ex, silenceSec);
                return;
            }

            Path file;
            if (rel.startsWith("~")) {
                // ~prefix/rest: one of the extra libraries, or an app update.
                int slash = rel.indexOf('/');
                String prefix = slash < 0 ? "" : rel.substring(1, slash);
                String rest = slash < 0 ? "" : rel.substring(slash + 1);
                if (prefix.equals("app")) {
                    Path dir = appUpdateDir;
                    file = dir != null && SAFE_FILE.matcher(rest).matches()
                        && Files.isRegularFile(dir.resolve(rest)) ? dir.resolve(rest) : null;
                } else {
                    MediaLibrary lib = prefixed.get(prefix);
                    file = lib == null ? null : lib.resolve(rest);
                }
            } else {
                file = library.resolve(rel);
            }
            if (file == null) {
                respond(ex, 404, "text/plain", "not found");
                return;
            }

            AtomicInteger count = streams.computeIfAbsent(player, k -> new AtomicInteger());
            if (count.incrementAndGet() > MAX_STREAMS_PER_PLAYER) {
                count.decrementAndGet();
                respond(ex, 429, "text/plain", "too many concurrent streams");
                return;
            }
            try {
                serve(ex, file, rel);
            } finally {
                count.decrementAndGet();
            }
        } catch (IOException io) {
            // A player skipping a track aborts the connection mid-write. Normal.
            ex.close();
        } catch (RuntimeException e) {
            warn.accept("media request failed: " + e);
            try { respond(ex, 500, "text/plain", "error"); } catch (IOException ignored) { }
        }
    }

    /** Writes {@code length} bytes of a resource starting at {@code start}. */
    private interface Body {
        void write(OutputStream out, long start, long length) throws IOException;
    }

    /**
     * <b>Opened through the Path, never {@code file.toFile()}.</b> On a JVM whose
     * filename charset is not UTF-8 (Pintland's host: the app logged
     * "Llongau t��rou-bi" for "Llongau térou-bi"), the Path from the
     * directory walk still holds the raw filename bytes, but toFile() rebuilds a
     * File from the lossy STRING and opens a name that does not exist. 1.3.0
     * opened that way AFTER sending "200, here come N bytes", so the app got an
     * empty body, never an error, and sat on "starting" forever.
     *
     * <p>Opening first also means any open failure is a clean 500 the app skips
     * past, never a promised body that does not arrive.
     */
    private void serve(HttpExchange ex, Path file, String rel) throws IOException {
        FileChannel ch;
        try {
            ch = FileChannel.open(file, StandardOpenOption.READ);
        } catch (IOException e) {
            warn.accept("cannot open " + rel + ": " + e);
            respond(ex, 500, "text/plain", "cannot open file");
            return;
        }
        try (ch) {
            long size = ch.size();
            long mtime = Files.getLastModifiedTime(file).toMillis();
            String etag = "\"" + size + "-" + Long.toHexString(mtime) + "\"";
            serveRange(ex, size, etag, contentTypeOf(rel), (out, start, length) -> {
                ByteBuffer buf = ByteBuffer.allocate(BUFFER_BYTES);
                long pos = start;
                long remaining = length;
                while (remaining > 0) {
                    buf.clear().limit((int) Math.min(BUFFER_BYTES, remaining));
                    int read = ch.read(buf, pos);
                    if (read < 0) break;
                    out.write(buf.array(), 0, read);
                    pos += read;
                    remaining -= read;
                }
            });
        }
    }

    private void serveSilence(HttpExchange ex, int seconds) throws IOException {
        serveRange(ex, Silence.sizeOf(seconds), "\"" + Silence.etagOf(seconds) + "\"", "audio/mpeg",
            (out, start, length) -> Silence.write(out, seconds, start, length));
    }

    private void serveRange(HttpExchange ex, long size, String etag, String contentType, Body body)
            throws IOException {
        ex.getResponseHeaders().add("Accept-Ranges", "bytes");
        ex.getResponseHeaders().add("ETag", etag);
        ex.getResponseHeaders().add("Content-Type", contentType);
        // The renderer's origin is app://, so every media fetch is cross-origin.
        // Without this, crossorigin="anonymous" taints the element and the audio
        // graph produces silence rather than an error.
        ex.getResponseHeaders().add("Access-Control-Allow-Origin", "*");

        if (etag.equals(ex.getRequestHeaders().getFirst("If-None-Match"))) {
            ex.sendResponseHeaders(304, -1);
            ex.close();
            return;
        }

        long start = 0;
        long end = size - 1;
        boolean partial = false;
        String rangeHeader = ex.getRequestHeaders().getFirst("Range");
        if (rangeHeader != null) {
            Matcher m = RANGE.matcher(rangeHeader.trim());
            if (!m.matches()) {
                ex.getResponseHeaders().add("Content-Range", "bytes */" + size);
                respond(ex, 416, "text/plain", "bad range");
                return;
            }
            String s = m.group(1);
            String e = m.group(2);
            if (s.isEmpty()) {
                if (e.isEmpty()) { respond(ex, 416, "text/plain", "bad range"); return; }
                long suffix = Long.parseLong(e);
                start = Math.max(0, size - suffix);
            } else {
                start = Long.parseLong(s);
                if (!e.isEmpty()) end = Math.min(Long.parseLong(e), size - 1);
            }
            if (start > end || start >= size) {
                ex.getResponseHeaders().add("Content-Range", "bytes */" + size);
                respond(ex, 416, "text/plain", "range not satisfiable");
                return;
            }
            partial = true;
            ex.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + size);
        }

        long length = end - start + 1;
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(partial ? 206 : 200, head ? -1 : length);
        if (head) { ex.close(); return; }

        try (OutputStream out = ex.getResponseBody()) {
            body.write(out, start, length);
        } finally {
            ex.close();
        }
    }

    private static void respond(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type);
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }

    static String contentTypeOf(String path) {
        return CONTENT_TYPES.getOrDefault(MediaLibrary.extensionOf(path), "application/octet-stream");
    }

    static String paramOf(String query, String name) {
        if (query == null) return null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            if (!pair.substring(0, eq).equals(name)) continue;
            try {
                return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return null;
    }
}
