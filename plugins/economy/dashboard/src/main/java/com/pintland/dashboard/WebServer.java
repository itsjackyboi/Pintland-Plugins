package com.pintland.dashboard;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * The dashboard's web server: the JDK's built-in HttpServer, no dependencies.
 *
 *   GET /              the dashboard (or a "how to log in" page without a session)
 *   GET /login?t=...   swaps a one-time token for a session cookie
 *   GET /logout
 *   GET /app.js, /style.css
 *   GET /api/snapshot  everything on the overview tabs (cached, rebuilt on the server thread)
 *   GET /api/ledger    ?account=&type=&q=&offset=   (searches the ledger)
 *
 * Read-only: there is no endpoint that changes anything. Every response forbids caching and
 * framing, and the page may only load scripts/styles from itself.
 */
final class WebServer {

    static final String COOKIE = "pe_session";

    private final TokenAuth auth;
    private final Supplier<String> snapshot;
    private final Function<Map<String, String>, String> ledger;
    private Function<Map<String, String>, String> history = q -> "{\"points\":[]}";
    private final Logger log;
    private HttpServer server;
    private ExecutorService pool;

    WebServer(TokenAuth auth, Supplier<String> snapshot, Function<Map<String, String>, String> ledger, Logger log) {
        this.auth = auth;
        this.snapshot = snapshot;
        this.ledger = ledger;
        this.log = log;
    }

    /** Price-history endpoint (Tier 3b Part 3); read-only like everything else. */
    WebServer withHistory(Function<Map<String, String>, String> h) {
        this.history = h;
        return this;
    }

    void start(String bind, int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(bind, port), 32);
        pool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "PintEconDashboard-web");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.createContext("/", this::handle);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            if (!"GET".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain", "Method not allowed");
                return;
            }
            String path = ex.getRequestURI().getPath();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            Optional<TokenAuth.Session> session = auth.session(cookie(ex));
            switch (path) {
                case "/" -> sendResource(ex, session.isPresent() ? "web/index.html" : "web/login.html", "text/html");
                case "/app.js" -> sendResource(ex, "web/app.js", "text/javascript");
                case "/style.css" -> sendResource(ex, "web/style.css", "text/css");
                case "/login" -> login(ex, q.get("t"));
                case "/logout" -> {
                    auth.revoke(cookie(ex));
                    ex.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict");
                    redirect(ex, "/");
                }
                case "/api/snapshot" -> {
                    if (session.isEmpty()) {
                        send(ex, 401, "application/json", "{\"error\":\"login required\"}");
                    } else {
                        send(ex, 200, "application/json", snapshot.get());
                    }
                }
                case "/api/history" -> {
                    if (session.isEmpty()) {
                        send(ex, 401, "application/json", "{\"error\":\"login required\"}");
                    } else {
                        send(ex, 200, "application/json", history.apply(q));
                    }
                }
                case "/api/ledger" -> {
                    if (session.isEmpty()) {
                        send(ex, 401, "application/json", "{\"error\":\"login required\"}");
                    } else {
                        send(ex, 200, "application/json", ledger.apply(q));
                    }
                }
                default -> send(ex, 404, "text/plain", "Not found");
            }
        } catch (RuntimeException e) {
            log.warning("[Dashboard] Request failed: " + e);
        }
    }

    private void login(HttpExchange ex, String token) throws IOException {
        String ip = ex.getRemoteAddress().getAddress().getHostAddress();
        Optional<String> sid = auth.redeem(token, ip);
        if (sid.isEmpty()) {
            log.info("[Dashboard] Rejected login from " + ip + " (expired, used or wrong link, or too many tries).");
            send(ex, 403, "text/html", "<!doctype html><meta charset=utf-8><title>Link expired</title>"
                    + "<body style=\"font-family:sans-serif;padding:2em\"><h1>That link has expired or was already used</h1>"
                    + "<p>Run <code>/dashboard</code> in game for a fresh one.</p></body>");
            return;
        }
        long maxAge = auth.sessionTtlMillis() / 1000;
        ex.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + sid.get() + "; Path=/; Max-Age=" + maxAge
                + "; HttpOnly; SameSite=Strict");
        log.info("[Dashboard] " + auth.session(sid.get()).map(TokenAuth.Session::player).orElse("?") + " logged in from " + ip);
        redirect(ex, "/");
    }

    // ---- helpers --------------------------------------------------------------------------

    private static String cookie(HttpExchange ex) {
        for (String header : ex.getRequestHeaders().getOrDefault("Cookie", java.util.List.of())) {
            for (String part : header.split(";")) {
                String p = part.trim();
                if (p.startsWith(COOKIE + "=")) {
                    return p.substring(COOKIE.length() + 1);
                }
            }
        }
        return null;
    }

    static Map<String, String> query(String raw) {
        Map<String, String> out = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            String k = URLDecoder.decode(i < 0 ? pair : pair.substring(0, i), StandardCharsets.UTF_8);
            String v = i < 0 ? "" : URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8);
            out.put(k, v);
        }
        return out;
    }

    private void sendResource(HttpExchange ex, String name, String type) throws IOException {
        try (InputStream in = WebServer.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                send(ex, 404, "text/plain", "Missing " + name);
                return;
            }
            send(ex, 200, type, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static void redirect(HttpExchange ex, String to) throws IOException {
        headers(ex);
        ex.getResponseHeaders().add("Location", to);
        ex.sendResponseHeaders(302, -1);
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        headers(ex);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type + "; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void headers(HttpExchange ex) {
        var h = ex.getResponseHeaders();
        h.add("Cache-Control", "no-store");
        h.add("X-Content-Type-Options", "nosniff");
        h.add("X-Frame-Options", "DENY");
        h.add("Referrer-Policy", "no-referrer");
        h.add("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
                + "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
    }
}
