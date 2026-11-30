package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drives the real control socket with a real WebSocket client.
 *
 * <p>This test exists because its absence cost a deployment. MediaServerIT
 * covered the HTTP side over a real socket, but nothing ever completed an actual
 * WebSocket handshake against ControlServer -- the protocol tests all used a
 * fake {@link ClientHub.Client}. The result was a server that bound its port,
 * logged "control socket listening", accepted TCP connections and then refused
 * every handshake without logging anything at all, because the handshake is
 * rejected by the Draft before onOpen or onError can fire.
 *
 * <p>From the outside that is indistinguishable from a hostile proxy: TCP
 * connects, the client gets 1006, and the server console stays silent.
 */
class ControlServerIT {

    private ControlServer server;
    private TokenStore tokens;
    private String token;
    private UUID player;
    private int port;

    @BeforeEach
    void setUp(@TempDir Path dir) throws IOException {
        tokens = new TokenStore(dir.resolve("tokens.yml"));
        tokens.load();
        player = UUID.randomUUID();
        token = tokens.tokenFor(player);

        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }

        ClientHub hub = new ClientHub(System::currentTimeMillis, m -> { });
        server = new ControlServer(port, tokens, hub,
            new ControlServer.Listener() {
                @Override public void onClientConnected(UUID p) { }
                @Override public void onClientDisconnected(UUID p) { }
            },
            p -> Json.object("type", "hello", "protocol", 1, "serverName", "test",
                             "mediaBase", "http://127.0.0.1:1/media"),
            m -> { }, m -> { });
        server.start();
        // start() returns before the port is open. Connecting in that gap gets
        // "connection refused", which made these tests fail on a busy machine.
        long deadline = System.currentTimeMillis() + 10_000;
        while (!server.isBound() && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(10); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
        }
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        if (server != null) server.stop(1000);
    }

    /** Minimal client that records what happened. */
    private static final class Probe extends WebSocketClient {
        final CountDownLatch opened = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);
        final BlockingQueue<String> messages = new ArrayBlockingQueue<>(16);
        final AtomicInteger closeCode = new AtomicInteger(Integer.MIN_VALUE);

        Probe(URI uri) { super(uri); }

        @Override public void onOpen(ServerHandshake h) { opened.countDown(); }
        @Override public void onMessage(String m) { messages.offer(m); }
        @Override public void onClose(int code, String reason, boolean remote) {
            closeCode.set(code);
            closed.countDown();
        }
        @Override public void onError(Exception ex) { }
    }

    private Probe connect(String query) throws Exception {
        Probe p = new Probe(URI.create("ws://127.0.0.1:" + port + "/ctl" + query));
        p.connect();
        return p;
    }

    // ---- the case that was missing -----------------------------------------

    @Test
    @DisplayName("a standard client completes the handshake and receives hello")
    void completesTheHandshake() throws Exception {
        Probe p = connect("?token=" + token);
        try {
            assertTrue(p.opened.await(5, TimeUnit.SECONDS),
                "handshake never completed -- the client would see 1006 and the "
                + "server would log nothing");

            String first = p.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(first, "no hello frame");
            Map<String, Object> hello = Json.parse(first);
            assertNotNull(hello);
            assertEquals("hello", Json.str(hello, "type"));
            assertEquals(1, Json.intOf(hello, "protocol", -1));
        } finally {
            p.close();
        }
    }

    @Test
    @DisplayName("a bad token is refused with 4003, not silently dropped")
    void refusesABadTokenWithANamedCode() throws Exception {
        Probe p = connect("?token=nonsense");
        assertTrue(p.closed.await(5, TimeUnit.SECONDS), "connection was never closed");
        assertEquals(ClientHub.CLOSE_BAD_TOKEN, p.closeCode.get());
    }

    @Test
    @DisplayName("no token at all is refused the same way")
    void refusesAMissingToken() throws Exception {
        Probe p = connect("");
        assertTrue(p.closed.await(5, TimeUnit.SECONDS));
        assertEquals(ClientHub.CLOSE_BAD_TOKEN, p.closeCode.get());
    }

    @Test
    @DisplayName("ping is answered, so the client's keepalive works")
    void answersPing() throws Exception {
        Probe p = connect("?token=" + token);
        try {
            assertTrue(p.opened.await(5, TimeUnit.SECONDS));
            p.messages.poll(5, TimeUnit.SECONDS);            // hello
            p.send(Json.object("type", "ping"));
            String pong = p.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(pong, "no reply to ping");
            assertEquals("pong", Json.str(Json.parse(pong), "type"));
        } finally {
            p.close();
        }
    }

    @Test
    @DisplayName("a malformed frame is dropped without killing the connection")
    void survivesAMalformedFrame() throws Exception {
        Probe p = connect("?token=" + token);
        try {
            assertTrue(p.opened.await(5, TimeUnit.SECONDS));
            p.messages.poll(5, TimeUnit.SECONDS);            // hello
            p.send("{\"type\":\"\\uZZZZ\"}");                // the v1.0 crasher
            p.send("not json at all");
            p.send(Json.object("type", "ping"));
            String pong = p.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(pong, "connection died on malformed input");
            assertEquals("pong", Json.str(Json.parse(pong), "type"));
        } finally {
            p.close();
        }
    }

    // ---- 1.4 ----------------------------------------------------------------

    @Test
    @DisplayName("an older app never evicts a newer one for the same player")
    void olderAppCannotEvictNewer() throws Exception {
        Probe newer = connect("?token=" + token + "&v=1.4.0");
        assertTrue(newer.opened.await(5, TimeUnit.SECONDS));
        assertNotNull(newer.messages.poll(5, TimeUnit.SECONDS), "hello");
        // A 1.2 app states no version.
        Probe older = connect("?token=" + token);
        try {
            assertTrue(older.closed.await(5, TimeUnit.SECONDS), "the older app is turned away");
            assertEquals(ClientHub.CLOSE_REPLACED, older.closeCode.get());
            Thread.sleep(200);
            assertTrue(newer.isOpen(), "the newer app keeps its connection");
        } finally {
            newer.close();
            older.close();
        }
    }

    @Test
    @DisplayName("a newer app replaces an older one, and a same-version reconnect replaces the stale socket")
    void newerAppReplacesOlder() throws Exception {
        Probe older = connect("?token=" + token);
        assertTrue(older.opened.await(5, TimeUnit.SECONDS));
        Probe newer = connect("?token=" + token + "&v=1.4.0");
        try {
            assertTrue(newer.opened.await(5, TimeUnit.SECONDS));
            assertTrue(older.closed.await(5, TimeUnit.SECONDS));
            assertEquals(ClientHub.CLOSE_REPLACED, older.closeCode.get());
            Probe again = connect("?token=" + token + "&v=1.4.0");
            assertTrue(again.opened.await(5, TimeUnit.SECONDS), "reconnect after a network blip");
            assertTrue(newer.closed.await(5, TimeUnit.SECONDS));
            again.close();
        } finally {
            newer.close();
        }
    }

    @Test
    @DisplayName("ping echoes the app's timestamp so it can measure round-trip time")
    void pongEchoesTimestamp() throws Exception {
        Probe p = connect("?token=" + token + "&v=1.4.0");
        try {
            assertTrue(p.opened.await(5, TimeUnit.SECONDS));
            p.messages.poll(5, TimeUnit.SECONDS);   // hello
            p.send("{\"type\":\"ping\",\"t\":1793846000123}");
            String pong = p.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(pong);
            assertTrue(pong.contains("\"t\":1793846000123"), pong);
            p.send("{\"type\":\"ping\"}");
            assertEquals("{\"type\":\"pong\"}", p.messages.poll(5, TimeUnit.SECONDS), "1.2 apps unchanged");
        } finally {
            p.close();
        }
    }
}
