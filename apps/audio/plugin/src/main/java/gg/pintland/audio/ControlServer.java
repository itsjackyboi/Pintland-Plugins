package gg.pintland.audio;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.protocols.Protocol;
import org.java_websocket.server.WebSocketServer;

/**
 * The embedded control socket. This is the tier that replaced the relay.
 *
 * <p>Everything here runs on Java-WebSocket's selector and decoder threads and
 * therefore <b>must never touch Bukkit</b>: parse the frame, mutate
 * {@link ClientHub}, and hop to the main thread via the listener for anything
 * that needs a Player. This is the discipline v1.0's RelayLink already
 * documented; v1.1 just has more callsites obeying it.
 *
 * <p>It is also the trust boundary. A public port on a game server will be
 * probed, so frames are size-capped, binary frames are refused, and failed
 * authentication is rate-limited per source address.
 */
final class ControlServer extends WebSocketServer {

    /** Frames are a few hundred bytes; this is generous. */
    private static final int MAX_FRAME_BYTES = 8 * 1024;
    /** Two is plenty for ~200 bytes per player per 15s on a shared game host. */
    private static final int DECODER_THREADS = 2;
    private static final int MAX_PENDING_CONNECTIONS = 32;
    private static final int MAX_AUTH_FAILURES_PER_MINUTE = 10;

    interface Listener {
        /** Fired off-thread. Implementations must hop to the main thread themselves. */
        void onClientConnected(UUID player);
        void onClientDisconnected(UUID player);
        /** The app announced its version and capabilities. Off-thread, like the rest. */
        default void onClientHello(UUID player) { }
    }

    /** A client that never stated a version is v1.2 or older. */
    private static String versionOrOld(String v) {
        return v == null || v.equals("unknown") || v.equals("null") ? "1.2.0" : v;
    }

    /** Built per connection so the hello can name the player. */
    interface HelloBuilder {
        String build(UUID player);
    }

    private static final class Attachment {
        final UUID player;
        volatile String clientVersion;
        volatile java.util.Set<String> capabilities = java.util.Set.of();
        /** THIS connection's client, so its close can only ever remove itself. */
        volatile ClientHub.Client client;
        Attachment(UUID player, String version) {
            this.player = player;
            // 1.4+ apps put their version in the socket URL so it is known before
            // any frame arrives; a 1.2 app sends it only in client_hello.
            this.clientVersion = version == null ? "unknown" : version;
        }
    }

    private final TokenStore tokens;
    private final ClientHub hub;
    private final Listener listener;
    private final HelloBuilder hello;
    private final Consumer<String> log;
    private final Consumer<String> warn;

    private final Map<String, int[]> authFailures = new ConcurrentHashMap<>();
    private volatile long authWindowStart = System.currentTimeMillis();
    private volatile boolean bound = false;

    ControlServer(int port, TokenStore tokens, ClientHub hub, Listener listener,
                  HelloBuilder hello, Consumer<String> log, Consumer<String> warn) {
        // The second argument is the list of subprotocols this server will
        // ACCEPT, and an empty list accepts none of them -- including the
        // ordinary "no subprotocol requested" case that every normal client
        // sends. Draft_6455 then answers NOT_MATCHED and Java-WebSocket refuses
        // the handshake before onOpen or onError can fire, so the server binds
        // its port, accepts TCP, logs nothing at all, and every client sees a
        // bare 1006. From outside it is indistinguishable from a hostile proxy.
        //
        // Protocol("") is the "client asked for no subprotocol" entry, which is
        // exactly what the default Draft_6455() constructor installs. The custom
        // draft exists only for the frame-size cap.
        super(new InetSocketAddress(port),
              DECODER_THREADS,
              Collections.singletonList(
                  new Draft_6455(Collections.emptyList(),
                                 Collections.singletonList(new Protocol("")),
                                 MAX_FRAME_BYTES)));
        this.tokens = tokens;
        this.hub = hub;
        this.listener = listener;
        this.hello = hello;
        this.log = log;
        this.warn = warn;
        setReuseAddr(true);           // a hard restart must not hit TIME_WAIT
        setMaxPendingConnections(MAX_PENDING_CONNECTIONS);
        setConnectionLostTimeout(30); // native ping/pong; replaces the relay's watchLiveness
    }

    boolean isBound() {
        return bound;
    }

    // ---- lifecycle ----------------------------------------------------------

    @Override
    public void onStart() {
        bound = true;
        log.accept("control socket listening on port " + getPort());
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        String resource = handshake.getResourceDescriptor();
        String token = queryParam(resource, "token");
        UUID player = tokens.lookup(token);

        if (player == null) {
            // v1.0's relay rejected bad tokens with a raw 401 during the upgrade,
            // which the app could only observe as an opaque close with no reason.
            // Accepting and then closing with a named code is marginally less
            // clean and materially more debuggable.
            noteAuthFailure(conn);
            conn.close(ClientHub.CLOSE_BAD_TOKEN, "unknown or revoked token");
            return;
        }

        Attachment att = new Attachment(player, queryParam(resource, "v"));

        // Never let an OLDER app evict a newer one. A player who installs 1.4
        // while 1.2 still auto-starts would otherwise get whichever launched last
        // -- and 1.2 deliberately never reconnects after being replaced, so the
        // newer app could lose for good. An app that does not state a version is
        // a 1.2 (or older).
        ClientHub.Client existing = hub.clientOf(player);
        if (existing != null && Versions.isOlder(versionOrOld(att.clientVersion),
                                                 versionOrOld(existing.clientVersion()))) {
            log.accept("refused an older app (" + att.clientVersion + ") for " + player
                + "; a newer one (" + existing.clientVersion() + ") is connected");
            conn.close(ClientHub.CLOSE_REPLACED, "a newer Pintland Audio is connected for this account");
            return;
        }
        conn.setAttachment(att);

        ClientHub.Client client = new ClientHub.Client() {
            @Override public boolean send(String json) {
                if (!conn.isOpen()) return false;
                try { conn.send(json); return true; } catch (RuntimeException e) { return false; }
            }
            @Override public void close(int code, String reason) {
                try { conn.close(code, reason); } catch (RuntimeException ignored) { }
            }
            @Override public String clientVersion() { return att.clientVersion; }
            @Override public java.util.Set<String> capabilities() { return att.capabilities; }
        };
        att.client = client;

        hub.register(player, client);
        client.send(hello.build(player));
        log.accept("client connected for " + player + " from " + remoteOf(conn));
        listener.onClientConnected(player);
    }

    @Override
    public void onMessage(WebSocket conn, String message) {
        Attachment att = conn.getAttachment();
        if (att == null) return;

        if (message.length() > MAX_FRAME_BYTES) {
            conn.close(1009, "frame too large");
            return;
        }
        Map<String, Object> msg = Json.parse(message);
        if (msg == null) {
            warn.accept("unparseable frame from " + att.player + "; dropping");
            return;
        }
        String type = Json.str(msg, "type");
        if (type == null) return;

        switch (type) {
            // Echo the app's timestamp: a 1.4 app measures round-trip time from it
            // and corrects its clock offset by half, tightening shared playback.
            // isOpen: frames already queued from a socket that has since closed
            // still arrive here, and answering them threw a console-spamming
            // exception whenever a connection dropped.
            case "ping" -> {
                if (conn.isOpen()) {
                    conn.send(msg.containsKey("t")
                        ? Json.object("type", "pong", "t", msg.get("t"))
                        : Json.object("type", "pong"));
                }
            }
            case "client_hello" -> {
                att.clientVersion = String.valueOf(Json.str(msg, "clientVersion"));
                java.util.List<Object> caps = Json.arr(msg, "capabilities");
                if (caps != null) {
                    java.util.Set<String> set = new java.util.HashSet<>();
                    for (Object c : caps) if (c instanceof String s && s.length() <= 32) set.add(s);
                    att.capabilities = java.util.Set.copyOf(set);
                }
                log.accept("client_hello from " + att.player
                    + " version=" + att.clientVersion
                    + " platform=" + Json.str(msg, "platform")
                    + (att.capabilities.isEmpty() ? "" : " caps=" + att.capabilities));
                listener.onClientHello(att.player);
            }
            case "ack" -> hub.ack(att.player, (long) Json.num(msg, "seq", -1));
            case "client_state" -> {
                Map<String, Object> st = new LinkedHashMap<>();
                st.put("path", Json.str(msg, "path"));
                // v1.2+ clients report which exact file they measured, so a
                // learned duration is keyed to it (see DurationStore).
                st.put("etag", Json.str(msg, "etag"));
                st.put("title", Json.str(msg, "title"));
                st.put("audio", Json.str(msg, "audio"));
                st.put("positionSec", Json.num(msg, "positionSec", 0));
                st.put("durationSec", Json.num(msg, "durationSec", 0));
                st.put("gain", Json.num(msg, "gain", 0));
                st.put("ctxState", Json.str(msg, "ctxState"));
                hub.recordState(att.player, st);
            }
            default -> warn.accept("unknown frame type '" + type + "' from " + att.player);
        }
    }

    @Override
    public void onMessage(WebSocket conn, java.nio.ByteBuffer message) {
        // The protocol is text-only; a binary frame is either a bug or a probe.
        conn.close(1003, "binary frames are not accepted");
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        Attachment att = conn.getAttachment();
        if (att == null) return;
        // Remove THIS connection's client, never "whoever is current". Through
        // 1.3 this looked up hub.clientOf(player) -- which, for a socket that had
        // just been replaced by a reconnect, is the NEW connection -- and
        // unregistered that. The server then believed the player had no app:
        // region changes stopped arriving and /pa status read "NOT connected" /
        // "playing null", while the app sat on a healthy open socket.
        if (att.client != null && hub.unregister(att.player, att.client)) {
            listener.onClientDisconnected(att.player);
        }
        log.accept("client for " + att.player + " closed: code=" + code
            + " reason=" + (reason == null || reason.isEmpty() ? "(none)" : reason));
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {
        if (conn == null) {
            // Server-level: almost always a failed bind, which is the single
            // most likely operator-facing failure. Name the port.
            bound = false;
            warn.accept("control socket error on port " + getPort() + ": " + ex
                + " -- is the port already in use, or not allocated by the host?");
        } else {
            warn.accept("control socket connection error: " + ex);
        }
    }

    // ---- helpers ------------------------------------------------------------

    private void noteAuthFailure(WebSocket conn) {
        long now = System.currentTimeMillis();
        if (now - authWindowStart > 60_000) {
            authFailures.clear();
            authWindowStart = now;
        }
        String ip = remoteOf(conn);
        int[] n = authFailures.computeIfAbsent(ip, k -> new int[1]);
        if (++n[0] == MAX_AUTH_FAILURES_PER_MINUTE) {
            warn.accept("more than " + MAX_AUTH_FAILURES_PER_MINUTE
                + " bad tokens in a minute from " + ip);
        }
    }

    private static String remoteOf(WebSocket conn) {
        try {
            InetSocketAddress a = conn.getRemoteSocketAddress();
            return a == null ? "?" : a.getAddress().getHostAddress();
        } catch (RuntimeException e) {
            return "?";
        }
    }

    /** Pull a query parameter out of "/ctl?token=abc". */
    static String queryParam(String resource, String name) {
        if (resource == null) return null;
        int q = resource.indexOf('?');
        if (q < 0) return null;
        for (String pair : resource.substring(q + 1).split("&")) {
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
