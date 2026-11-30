package com.pintland.horror.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A tiny HTTP server that serves the resource pack zip at /pack.zip and nothing else. Uses the
 * JDK's built-in com.sun.net.httpserver, so no extra library ships with the plugin.
 */
final class PackHost {

    static final String PATH = "/pack.zip";

    private final HttpServer server;
    private final ExecutorService pool;
    private volatile byte[] pack;

    PackHost(String bind, int port, byte[] pack) throws IOException {
        this.pack = pack;
        InetSocketAddress address = bind == null || bind.isBlank()
                ? new InetSocketAddress(port) : new InetSocketAddress(bind, port);
        server = HttpServer.create(address, 0);
        pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "PintlandHorror-pack-host");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.createContext("/", this::handle);
        server.start();
    }

    void update(byte[] pack) {
        this.pack = pack;
    }

    int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            byte[] body = pack;
            if (!"GET".equals(ex.getRequestMethod()) || !PATH.equals(ex.getRequestURI().getPath()) || body == null) {
                ex.sendResponseHeaders(404, -1);
                return;
            }
            ex.getResponseHeaders().set("Content-Type", "application/zip");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }

    void stop() {
        server.stop(0);
        pool.shutdownNow();
    }
}
