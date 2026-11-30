package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Plugin 1.4: extra folders, update offers, layers, and the media server routing them. */
class ExtrasTest {

    private static void write(Path p, String s) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, s);
    }

    @Test
    @DisplayName("sounds/ indexes loose files as well as subfolders")
    void soundsIndexesRootFiles(@TempDir Path dir) throws IOException {
        write(dir.resolve("boom.mp3"), "xxxx");
        write(dir.resolve("npc/brewer/greeting.mp3"), "yyyy");
        MediaLibrary lib = new MediaLibrary(dir, true);
        lib.scan();
        MediaLibrary.Snapshot s = lib.scan();
        assertEquals(1, s.forRegion("").size());
        assertEquals("boom.mp3", s.forRegion("").get(0).path());
        assertEquals("npc/brewer/greeting.mp3", s.forRegion("npc").get(0).path());
        assertNotNull(lib.resolve("boom.mp3"));
        assertNotNull(lib.resolve("npc/brewer/greeting.mp3"));
        // The music library still ignores loose files (no region to put them in).
        MediaLibrary music = new MediaLibrary(dir);
        music.scan();
        assertTrue(music.scan().forRegion("").isEmpty());
    }

    @Test
    @DisplayName("update.json is offered only when complete and pointing at a real file")
    void appUpdateValidation(@TempDir Path dir) throws IOException {
        List<String> warnings = new ArrayList<>();
        String base = "http://1.2.3.4:8101/media/";
        assertNull(AppUpdate.load(dir, base, warnings::add), "no update.json: nothing offered, no warning");
        assertTrue(warnings.isEmpty());

        String sha = "a".repeat(64);
        write(dir.resolve("update.json"), "{\"version\":\"1.4.1\",\"file\":\"u.bundle\",\"sha256\":\"" + sha
            + "\",\"signature\":\"c2ln\"}");
        assertNull(AppUpdate.load(dir, base, warnings::add), "bundle missing");
        assertEquals(1, warnings.size());

        write(dir.resolve("u.bundle"), "{}");
        Map<String, Object> u = AppUpdate.load(dir, base, warnings::add);
        assertNotNull(u);
        assertEquals("http://1.2.3.4:8101/media/~app/u.bundle", u.get("url"));
        assertEquals("1.4.1", u.get("version"));

        write(dir.resolve("update.json"), "{\"version\":\"1.4\",\"file\":\"../x\",\"sha256\":\"zz\",\"signature\":\"\"}");
        assertNull(AppUpdate.load(dir, base, warnings::add), "malformed fields are refused");
        write(dir.resolve("update.json"), "not json");
        assertNull(AppUpdate.load(dir, base, warnings::add));
    }

    @Test
    @DisplayName("layer_play carries the ambient loops; layer_stop silences the layer")
    void layerJson() {
        var t = new MediaLibrary.Track("~ambient/rain.mp3", 10, "10-1", 0);
        RegionCommand c = new RegionCommand("tavern", 60, 1500, true, true, List.of(t), null);
        String json = c.toLayerPlayJson("ambient", 1000);
        assertTrue(json.contains("\"type\":\"layer_play\""), json);
        assertTrue(json.contains("\"layer\":\"ambient\""), json);
        assertTrue(json.contains("~ambient/rain.mp3"), json);
        assertTrue(json.contains("\"shared\":false"), json);
        assertEquals("{\"type\":\"layer_stop\",\"layer\":\"ambient\",\"fadeMs\":1500}",
            RegionCommand.layerStopJson("ambient", 1500));
    }

    @Test
    @DisplayName("the media server routes ~ambient/, ~sounds/, ~events/ and ~app/, all behind the token")
    void prefixedRouting(@TempDir Path dir) throws Exception {
        write(dir.resolve("music/tavern/song.mp3"), "music!");
        write(dir.resolve("ambient/tavern/rain.mp3"), "rain!");
        write(dir.resolve("sounds/npc/hi.mp3"), "hello!");
        write(dir.resolve("events/boss/fight.mp3"), "boss!");
        write(dir.resolve("app-update/pintland-update-1.4.1.bundle"), "{bundle}");
        MediaLibrary music = new MediaLibrary(dir.resolve("music"));
        MediaLibrary ambient = new MediaLibrary(dir.resolve("ambient"));
        MediaLibrary sounds = new MediaLibrary(dir.resolve("sounds"), true);
        MediaLibrary events = new MediaLibrary(dir.resolve("events"));
        for (MediaLibrary l : List.of(music, ambient, sounds, events)) { l.scan(); l.scan(); }
        TokenStore tokens = new TokenStore(dir.resolve("tokens.yml"));
        tokens.load();
        String token = tokens.tokenFor(UUID.randomUUID());
        int port;
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        MediaServer srv = new MediaServer(port, music, tokens, m -> { }, m -> { })
            .withLibrary("ambient", ambient).withLibrary("sounds", sounds).withLibrary("events", events)
            .withAppUpdateDir(dir.resolve("app-update"));
        srv.start();
        HttpClient http = HttpClient.newHttpClient();
        try {
            Map<String, String> expect = Map.of(
                "tavern/song.mp3", "music!",
                "~ambient/tavern/rain.mp3", "rain!",
                "~sounds/npc/hi.mp3", "hello!",
                "~events/boss/fight.mp3", "boss!",
                "~app/pintland-update-1.4.1.bundle", "{bundle}");
            for (Map.Entry<String, String> e : expect.entrySet()) {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(
                    "http://127.0.0.1:" + port + "/media/" + e.getKey() + "?token=" + token)).build(),
                    HttpResponse.BodyHandlers.ofString());
                assertEquals(200, r.statusCode(), e.getKey());
                assertEquals(e.getValue(), r.body(), e.getKey());
                HttpResponse<String> noToken = http.send(HttpRequest.newBuilder(URI.create(
                    "http://127.0.0.1:" + port + "/media/" + e.getKey())).build(),
                    HttpResponse.BodyHandlers.ofString());
                assertEquals(401, noToken.statusCode(), "token required for " + e.getKey());
            }
            for (String bad : List.of("~app/../tokens.yml", "~app/sub/x", "~nope/x.mp3", "~sounds/../tokens.yml")) {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(
                    "http://127.0.0.1:" + port + "/media/" + bad.replace("../", "%2E%2E/") + "?token=" + token)).build(),
                    HttpResponse.BodyHandlers.ofString());
                assertEquals(404, r.statusCode(), bad);
            }
        } finally {
            srv.stop();
        }
    }
}
