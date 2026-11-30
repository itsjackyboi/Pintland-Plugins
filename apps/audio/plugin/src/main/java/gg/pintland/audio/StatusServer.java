package gg.pintland.audio;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code GET /status} -- the one bit every v1.0 debugging session had to guess
 * at, which is why the plan required it in the first commit rather than the
 * last.
 *
 * <p>Bound to 127.0.0.1 by default: it names players and their locations, so it
 * should not face the internet. Costing zero firewall rules is a bonus, not the
 * reason.
 */
final class StatusServer {

    private final String bindHost;
    private final int port;
    private final ClientHub hub;
    private final Supplier<StatusSnapshot> snapshot;
    private final Supplier<Boolean> controlBound;
    private final int controlPort;
    private final int mediaPort;
    private final Consumer<String> log;

    private HttpServer server;
    private ExecutorService pool;

    StatusServer(String bindHost, int port, ClientHub hub, Supplier<StatusSnapshot> snapshot,
                 Supplier<Boolean> controlBound, int controlPort, int mediaPort,
                 Consumer<String> log) {
        this.bindHost = bindHost;
        this.port = port;
        this.hub = hub;
        this.snapshot = snapshot;
        this.controlBound = controlBound;
        this.controlPort = controlPort;
        this.mediaPort = mediaPort;
        this.log = log;
    }

    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(bindHost, port), 0);
        pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "pintland-status");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.createContext("/status", this::handleStatus);
        server.createContext("/health", ex -> respond(ex, 200, "ok"));
        server.start();
        log.accept("status endpoint on http://" + bindHost + ":" + port + "/status");
    }

    void stop() {
        if (server != null) server.stop(1);
        if (pool != null) pool.shutdownNow();
    }

    private void handleStatus(HttpExchange ex) throws IOException {
        StatusSnapshot s = snapshot.get();

        Map<String, Object> plugin = new LinkedHashMap<>();
        plugin.put("version", s.pluginVersion());
        plugin.put("uptimeSeconds", s.uptimeSeconds());

        Map<String, Object> control = new LinkedHashMap<>();
        control.put("bound", controlBound.get());
        control.put("port", controlPort);
        control.put("clients", hub.connectedCount());

        Map<String, Object> media = new LinkedHashMap<>();
        media.put("port", mediaPort);
        media.put("regions", s.libraryRegions());
        media.put("tracks", s.libraryTracks());
        media.put("bytes", s.libraryBytes());
        List<Object> rejects = new ArrayList<>();
        for (MediaLibrary.Reject r : s.rejects()) {
            rejects.add(Map.of("path", r.path(), "reason", r.reason()));
        }
        media.put("rejects", rejects);
        media.put("unmatchedFolders", s.unmatchedFolders());

        List<Object> players = new ArrayList<>();
        for (Map<String, Object> row : hub.describePlayers(s.onlineNames())) {
            Map<String, Object> r = new LinkedHashMap<>(row);
            UUID id = UUID.fromString(String.valueOf(row.get("uuid")));
            // What the server believes vs what it last told them: a mismatch is
            // the whole diagnosis for "stuck on the wrong music".
            r.put("standingIn", s.standingRegion().get(id));
            r.put("lastSent", s.committedRegion().get(id));
            players.add(r);
        }

        String body = Json.object(
            "ok", true,
            // Bounded by the heartbeat period. Reported so stale data is never
            // mistaken for live data.
            "snapshotAgeMs", System.currentTimeMillis() - s.builtAt(),
            "plugin", plugin,
            "control", control,
            "media", media,
            "onlinePlayers", s.onlineNames().size(),
            "players", players);

        ex.getResponseHeaders().add("Cache-Control", "no-store");
        respondJson(ex, 200, body);
    }

    private static void respond(HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) { out.write(b); }
    }

    private static void respondJson(HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) { out.write(b); }
    }
}
