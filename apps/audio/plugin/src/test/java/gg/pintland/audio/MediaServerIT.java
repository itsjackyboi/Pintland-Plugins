package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drives the real media server over a real socket.
 *
 * <p>The plan's Stage 2 gate is a set of curl commands against a deployed
 * plugin. This runs the same assertions here, so range support, the token gate
 * and the traversal guard are proven before anything is deployed rather than
 * after -- and stay proven on every build.
 */
class MediaServerIT {

    private static final byte[] AUDIO = new byte[4096];
    static {
        for (int i = 0; i < AUDIO.length; i++) AUDIO[i] = (byte) (i % 251);
    }

    private MediaServer server;
    private TokenStore tokens;
    private String token;
    private int port;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp(@TempDir Path dir) throws IOException {
        Path music = dir.resolve("music");
        Files.createDirectories(music.resolve("barbastion"));
        Files.write(music.resolve("barbastion/one.mp3"), AUDIO);
        // Something outside the library that a traversal attempt would target.
        Files.writeString(dir.resolve("config.yml"), "server:\n  secret: hunter2\n");

        MediaLibrary library = new MediaLibrary(music);
        library.scan();
        library.scan();   // settle

        tokens = new TokenStore(dir.resolve("tokens.yml"));
        tokens.load();
        token = tokens.tokenFor(UUID.randomUUID());

        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        server = new MediaServer(port, library, tokens, m -> { }, m -> { });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop();
    }

    private HttpResponse<byte[]> get(String path, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        for (int i = 0; i < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    // ---- the gate ----------------------------------------------------------

    @Test
    @DisplayName("range request returns 206 with Content-Range")
    void servesRanges() throws Exception {
        HttpResponse<byte[]> r = get("/media/barbastion/one.mp3?token=" + token,
            "Range", "bytes=0-1023");

        assertEquals(206, r.statusCode());
        assertEquals("bytes 0-1023/4096", r.headers().firstValue("Content-Range").orElse(null));
        assertEquals("bytes", r.headers().firstValue("Accept-Ranges").orElse(null));
        assertEquals(1024, r.body().length);
        assertTrue(Arrays.equals(Arrays.copyOfRange(AUDIO, 0, 1024), r.body()),
            "the bytes must be the right ones, not merely the right count");
    }

    @Test
    void servesASuffixRange() throws Exception {
        HttpResponse<byte[]> r = get("/media/barbastion/one.mp3?token=" + token,
            "Range", "bytes=-100");
        assertEquals(206, r.statusCode());
        assertEquals(100, r.body().length);
        assertEquals("bytes 3996-4095/4096", r.headers().firstValue("Content-Range").orElse(null));
    }

    @Test
    void servesAnOpenEndedRange() throws Exception {
        HttpResponse<byte[]> r = get("/media/barbastion/one.mp3?token=" + token,
            "Range", "bytes=4000-");
        assertEquals(206, r.statusCode());
        assertEquals(96, r.body().length);
    }

    @Test
    void wholeFileWithoutARangeHeader() throws Exception {
        HttpResponse<byte[]> r = get("/media/barbastion/one.mp3?token=" + token);
        assertEquals(200, r.statusCode());
        assertEquals(4096, r.body().length);
        assertEquals("audio/mpeg", r.headers().firstValue("Content-Type").orElse(null));
    }

    @Test
    @DisplayName("no token means 401, never 200")
    void refusesAnUntokenedRequest() throws Exception {
        assertEquals(401, get("/media/barbastion/one.mp3").statusCode());
        assertEquals(401, get("/media/barbastion/one.mp3?token=").statusCode());
        assertEquals(401, get("/media/barbastion/one.mp3?token=wrong").statusCode());
    }

    @Test
    @DisplayName("a revoked token stops working immediately")
    void refusesARevokedToken() throws Exception {
        UUID p = UUID.randomUUID();
        String t = tokens.tokenFor(p);
        assertEquals(200, get("/media/barbastion/one.mp3?token=" + t).statusCode());
        tokens.revoke(p);
        assertEquals(401, get("/media/barbastion/one.mp3?token=" + t).statusCode());
    }

    @Test
    @DisplayName("traversal cannot reach config.yml, encoded or not")
    void refusesTraversal() throws Exception {
        for (String attempt : new String[] {
                "/media/../config.yml",
                "/media/barbastion/../../config.yml",
                "/media/%2e%2e/config.yml",
                "/media/..%2fconfig.yml",
                "/media/....//config.yml",
        }) {
            HttpResponse<byte[]> r = get(attempt + "?token=" + token);
            assertNotEquals(200, r.statusCode(), attempt + " must not succeed");
            assertTrue(new String(r.body()).indexOf("hunter2") < 0,
                attempt + " leaked file contents");
        }
    }

    /**
     * Real filenames from the first library, which between them cover every
     * character class that breaks a naive URL path: accents, apostrophes,
     * parentheses, ampersands, spaces and a mid-name period. Players will not
     * rename their music to suit us, so this has to work as dropped in.
     */
    @Test
    @DisplayName("awkward real-world filenames survive the round trip")
    void servesAwkwardFilenames(@TempDir Path dir) throws Exception {
        String[] names = {
            "Traversées (Zarambesques Diambadon).mp3",
            "Poisson Au Fond De L'ocean - Ablaye Cissoko & Constantinople.mp3",
            "The_9_Holds_of_Skyrim_East_March. 'the city of Windhelm'.mp3",
            "i'm tired of feeling this way.mp3",
            "01 Niandou.mp3",
        };
        Path music = dir.resolve("music");
        Files.createDirectories(music.resolve("cliffsofaleforge"));
        for (String n : names) Files.write(music.resolve("cliffsofaleforge").resolve(n), AUDIO);

        MediaLibrary lib = new MediaLibrary(music);
        lib.scan();
        lib.scan();

        int p;
        try (ServerSocket s = new ServerSocket(0)) { p = s.getLocalPort(); }
        MediaServer srv = new MediaServer(p, lib, tokens, m -> { }, m -> { });
        srv.start();
        try {
            for (String n : names) {
                // Encoded exactly the way renderer/sources/self-hosted.js does it.
                String encoded = URLEncoder.encode(n, StandardCharsets.UTF_8).replace("+", "%20");
                HttpResponse<byte[]> r = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + p
                        + "/media/cliffsofaleforge/" + encoded + "?token=" + token)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, r.statusCode(), "failed to serve: " + n);
                assertEquals(AUDIO.length, r.body().length, "wrong body for: " + n);
            }
        } finally {
            srv.stop();
        }
    }

    @Test
    @DisplayName("open-world gaps are served as generated silent MP3s, with ranges, behind the token")
    void servesGeneratedSilence() throws Exception {
        // Encoded the way self-hosted.js encodes "~silence/5s/ .mp3".
        String path = "/media/~silence/5s/%20.mp3";
        HttpResponse<byte[]> whole = get(path + "?token=" + token);
        assertEquals(200, whole.statusCode());
        assertEquals(Silence.sizeOf(5), whole.body().length);
        assertEquals("audio/mpeg", whole.headers().firstValue("Content-Type").orElse(null));
        assertEquals("*", whole.headers().firstValue("Access-Control-Allow-Origin").orElse(null));

        HttpResponse<byte[]> part = get(path + "?token=" + token, "Range", "bytes=36-71");
        assertEquals(206, part.statusCode());
        assertEquals(36, part.body().length);

        assertEquals(401, get(path).statusCode(), "silence is still token-gated");
        assertEquals(404, get("/media/~silence/0s/%20.mp3?token=" + token).statusCode());
    }

    @Test
    void unknownPathsAre404() throws Exception {
        assertEquals(404, get("/media/barbastion/missing.mp3?token=" + token).statusCode());
        assertEquals(404, get("/media/?token=" + token).statusCode());
    }

    @Test
    @DisplayName("ETag drives the client disk cache")
    void supportsConditionalRequests() throws Exception {
        HttpResponse<byte[]> first = get("/media/barbastion/one.mp3?token=" + token);
        String etag = first.headers().firstValue("ETag").orElse(null);
        assertNotNull(etag, "no ETag means the client cache can never validate");

        HttpResponse<byte[]> second = get("/media/barbastion/one.mp3?token=" + token,
            "If-None-Match", etag);
        assertEquals(304, second.statusCode());
        assertEquals(0, second.body().length);
    }

    @Test
    @DisplayName("CORS is required: without it crossorigin=anonymous yields silence, not an error")
    void sendsCorsHeader() throws Exception {
        HttpResponse<byte[]> r = get("/media/barbastion/one.mp3?token=" + token);
        assertEquals("*", r.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
    }

    @Test
    void rejectsAnUnsatisfiableRange() throws Exception {
        HttpResponse<byte[]> r = get("/media/barbastion/one.mp3?token=" + token,
            "Range", "bytes=99999-");
        assertEquals(416, r.statusCode());
        assertEquals("bytes */4096", r.headers().firstValue("Content-Range").orElse(null));
    }

    @Test
    @DisplayName("streaming is bounded: a large file does not scale heap with its size")
    void streamsWithoutMaterialisingTheFile(@TempDir Path dir) throws Exception {
        // 32 MB against a 64 KB buffer. A read-it-all implementation would show
        // up here as retained heap proportional to the file.
        Path music = dir.resolve("music");
        Files.createDirectories(music.resolve("big"));
        byte[] chunk = new byte[1 << 20];
        try (var out = Files.newOutputStream(music.resolve("big/large.mp3"))) {
            for (int i = 0; i < 32; i++) out.write(chunk);
        }
        MediaLibrary lib = new MediaLibrary(music);
        lib.scan();
        lib.scan();

        int p;
        try (ServerSocket s = new ServerSocket(0)) { p = s.getLocalPort(); }
        MediaServer big = new MediaServer(p, lib, tokens, m -> { }, m -> { });
        big.start();
        try {
            Runtime rt = Runtime.getRuntime();
            System.gc();
            long before = rt.totalMemory() - rt.freeMemory();

            HttpResponse<Void> r = http.send(
                HttpRequest.newBuilder(URI.create(
                    "http://127.0.0.1:" + p + "/media/big/large.mp3?token=" + token)).build(),
                HttpResponse.BodyHandlers.discarding());
            assertEquals(200, r.statusCode());

            System.gc();
            long after = rt.totalMemory() - rt.freeMemory();
            long grewMb = Math.max(0, after - before) / (1024 * 1024);
            assertTrue(grewMb < 16,
                "heap grew " + grewMb + " MB serving a 32 MB file; it must stream, not buffer");
        } finally {
            big.stop();
        }
    }
}
