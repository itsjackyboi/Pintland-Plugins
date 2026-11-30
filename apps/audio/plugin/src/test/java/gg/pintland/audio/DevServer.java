package gg.pintland.audio;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The real control socket, media server, scheduler and sounds -- without a
 * Minecraft server -- so the desktop app can be tested end to end.
 *
 * <pre>
 *   ./gradlew devServer -PdevArgs="&lt;dataDir&gt; &lt;ctlPort&gt; &lt;mediaPort&gt; &lt;controlPanelPort&gt;"
 * </pre>
 * dataDir holds music/, ambient/, sounds/ like plugins/PintlandAudio/. Three
 * fake players a, b, c get fixed tokens (printed). The control panel:
 * <pre>
 *   /region?p=a&amp;r=tavern          move player a (sends play_region + ambient)
 *   /sound?p=a&amp;f=x.mp3&amp;voice=1&amp;speaker=Bob&amp;text=Hi
 *   /restart?down=10              stop both servers for 10s, then start again
 *   /state                        what each app last reported
 *   /quit
 * </pre>
 */
public final class DevServer {

    private static final Map<String, UUID> PLAYERS = Map.of(
        "a", UUID.fromString("00000000-0000-0000-0000-00000000000a"),
        "b", UUID.fromString("00000000-0000-0000-0000-00000000000b"),
        "c", UUID.fromString("00000000-0000-0000-0000-00000000000c"));

    private final Path data;
    private final int ctlPort;
    private final int mediaPort;
    private final TokenStore tokens;
    private final MediaLibrary music;
    private final MediaLibrary ambient;
    private final MediaLibrary sounds;
    private final ClientHub hub = new ClientHub(System::currentTimeMillis, m -> log("hub: " + m));
    private final Map<UUID, String> regionOf = new ConcurrentHashMap<>();
    private final Map<String, RegionProgram> programs = new HashMap<>();
    private final long anchor = System.currentTimeMillis();
    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor();
    private volatile ControlServer control;
    private volatile MediaServer media;

    DevServer(Path data, int ctlPort, int mediaPort) throws IOException {
        this.data = data;
        this.ctlPort = ctlPort;
        this.mediaPort = mediaPort;
        tokens = new TokenStore(data.resolve("tokens.yml"));
        tokens.load();
        music = new MediaLibrary(data.resolve("music"));
        ambient = new MediaLibrary(data.resolve("ambient"));
        sounds = new MediaLibrary(data.resolve("sounds"), true);
        for (MediaLibrary l : List.of(music, ambient, sounds)) { l.scan(); l.scan(); }
    }

    static void log(String s) {
        System.out.println(System.currentTimeMillis() + " [dev] " + s);
        System.out.flush();
    }

    String mediaBase() {
        return "http://127.0.0.1:" + mediaPort + "/media";
    }

    synchronized RegionCommand command(String region) {
        List<MediaLibrary.Track> songs = music.snapshot().forRegion(region);
        if (songs.isEmpty()) return RegionCommand.silence(region);
        boolean openWorld = region.equals("default");
        RegionProgram p = programs.computeIfAbsent(region,
            r -> new RegionProgram(r, songs, true, openWorld, 20, 40, anchor));
        RegionProgram.Window w = p.at(System.currentTimeMillis());
        return new RegionCommand(region, 100, 1500, true, true, songs, null,
            w.entries(), w.originMs(), anchor + ":" + w.identity());
    }

    void sendAmbient(UUID player, String region) {
        if (!hub.supports(player, "layers")) return;
        List<MediaLibrary.Track> loops = new ArrayList<>();
        for (MediaLibrary.Track t : ambient.snapshot().forRegion(region)) {
            loops.add(new MediaLibrary.Track("~ambient/" + t.path(), t.bytes(), t.etag(), t.durationMs()));
        }
        RegionCommand c = new RegionCommand(region, 60, 1500, true, true, loops, null);
        hub.sendRaw(player, loops.isEmpty() ? RegionCommand.layerStopJson("ambient", 1500)
            : c.toLayerPlayJson("ambient", System.currentTimeMillis()));
    }

    void move(UUID player, String region) {
        regionOf.put(player, region);
        hub.deliver(player, command(region), true);
        sendAmbient(player, region);
    }

    synchronized void startServers() throws IOException {
        control = new ControlServer(ctlPort, tokens, hub, new ControlServer.Listener() {
            @Override public void onClientConnected(UUID player) {
                String r = regionOf.get(player);
                if (r != null) hub.deliver(player, command(r), true);
            }
            @Override public void onClientDisconnected(UUID player) { }
            @Override public void onClientHello(UUID player) {
                String r = regionOf.get(player);
                if (r != null) sendAmbient(player, r);
            }
        }, player -> Json.object("type", "hello", "protocol", 2, "serverName", "DevServer",
            "mediaBase", mediaBase(), "minClientVersion", "1.2.0", "orphanGraceSec", 45,
            "settings", Map.of("prefetchTracks", 2, "driftToleranceMs", 2500),
            "update", AppUpdate.load(data.resolve("app-update"), mediaBase(), m -> log("update: " + m))),
            m -> log("ctl: " + m), m -> log("ctl WARN: " + m));
        control.start();
        media = new MediaServer(mediaPort, music, tokens, m -> log("media: " + m), m -> log("media WARN: " + m))
            .withLibrary("ambient", ambient).withLibrary("sounds", sounds)
            .withAppUpdateDir(data.resolve("app-update"));
        media.start();
    }

    synchronized void stopServers() throws InterruptedException {
        hub.stopAll("server_stopping");
        if (control != null) control.stop(1000);
        if (media != null) media.stop();
    }

    /** The plugin's 1-second program tick, verbatim in spirit. */
    void tick() {
        for (UUID player : List.copyOf(hub.connectedPlayers())) {
            RegionCommand last = hub.lastCommandFor(player);
            if (last == null || last.window() == null) continue;
            RegionCommand next = command(last.region());
            if (!next.signature().equals(last.signature())) {
                log("window swap for " + player + " -> " + next.schedule());
                hub.deliver(player, next, false);
            }
        }
        hub.reapAcks();
    }

    public static void main(String[] args) throws Exception {
        Path data = Path.of(args[0]);
        int ctl = Integer.parseInt(args[1]);
        int med = Integer.parseInt(args[2]);
        int panel = Integer.parseInt(args[3]);
        DevServer dev = new DevServer(data, ctl, med);
        Map<String, Object> toks = new LinkedHashMap<>();
        for (Map.Entry<String, UUID> e : PLAYERS.entrySet()) toks.put(e.getKey(), dev.tokens.tokenFor(e.getValue()));
        Files.writeString(data.resolve("dev-tokens.json"), Json.object("tokens", toks));
        dev.startServers();
        dev.ticker.scheduleAtFixedRate(() -> {
            try { dev.tick(); } catch (Throwable t) { log("tick failed: " + t); }
        }, 1, 1, TimeUnit.SECONDS);

        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", panel), 0);
        http.createContext("/", ex -> {
            URI u = ex.getRequestURI();
            Map<String, String> q = new HashMap<>();
            if (u.getRawQuery() != null) {
                for (String kv : u.getRawQuery().split("&")) {
                    int i = kv.indexOf('=');
                    if (i > 0) q.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
                }
            }
            String out;
            try {
                UUID p = PLAYERS.get(q.getOrDefault("p", "a"));
                switch (u.getPath()) {
                    case "/region" -> { dev.move(p, q.get("r")); out = "moved"; }
                    case "/sound" -> {
                        MediaLibrary.Track t = null;
                        for (List<MediaLibrary.Track> g : dev.sounds.snapshot().tracks().values())
                            for (MediaLibrary.Track x : g) if (x.path().equals(q.get("f"))) t = x;
                        boolean voice = "1".equals(q.get("voice"));
                        out = t == null ? "no such sound" : String.valueOf(dev.hub.sendRaw(p, Json.object(
                            "type", "play_sound", "id", "s1", "channel", voice ? "voice" : "sfx",
                            "path", "~sounds/" + t.path(), "etag", t.etag(), "bytes", t.bytes(),
                            "volume", 100, "duck", voice ? 0.3 : 1.0,
                            "speaker", q.get("speaker"), "subtitle", q.get("text"))));
                    }
                    case "/restart" -> {
                        int down = Integer.parseInt(q.getOrDefault("down", "10"));
                        new Thread(() -> {
                            try {
                                log("RESTART: stopping for " + down + "s");
                                dev.stopServers();
                                Thread.sleep(down * 1000L);
                                dev.startServers();
                                log("RESTART: back up");
                            } catch (Exception e) { log("restart failed: " + e); }
                        }).start();
                        out = "restarting";
                    }
                    case "/state" -> {
                        Map<UUID, String> names = new HashMap<>();
                        PLAYERS.forEach((k, v) -> names.put(v, k));
                        out = Json.object("players", dev.hub.describePlayers(names));
                    }
                    case "/quit" -> {
                        out = "bye";
                        new Thread(() -> { try { Thread.sleep(200); } catch (InterruptedException ignored) { } System.exit(0); }).start();
                    }
                    default -> out = "unknown";
                }
            } catch (Exception e) {
                out = "error: " + e;
            }
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(b); }
        });
        http.start();
        log("READY ctl=" + ctl + " media=" + med + " panel=" + panel + " tokens in " + data.resolve("dev-tokens.json"));
    }
}
