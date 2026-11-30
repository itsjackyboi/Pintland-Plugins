package com.pintland.dashboard;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardTest {

    private final AtomicLong clock = new AtomicLong(1_000_000);
    private final TokenAuth auth = new TokenAuth(600_000, 3_600_000, clock::get);
    private WebServer web;

    @AfterEach
    void stop() {
        if (web != null) {
            web.stop();
        }
    }

    @Test
    void tokensAreSingleUseAndExpire() {
        String t = auth.issue("Alice");
        assertTrue(auth.redeem(t, "1.2.3.4").isPresent());
        assertFalse(auth.redeem(t, "1.2.3.4").isPresent(), "single use");
        String late = auth.issue("Bob");
        clock.addAndGet(600_001);
        assertFalse(auth.redeem(late, "1.2.3.4").isPresent(), "expired after 10 minutes");
    }

    @Test
    void sessionsExpire() {
        String sid = auth.redeem(auth.issue("Alice"), "ip").orElseThrow();
        assertEquals("Alice", auth.session(sid).orElseThrow().player());
        clock.addAndGet(3_600_001);
        assertTrue(auth.session(sid).isEmpty());
    }

    @Test
    void guessingIsRateLimited() {
        for (int i = 0; i < TokenAuth.MAX_ATTEMPTS_PER_WINDOW; i++) {
            auth.redeem("guess" + i, "6.6.6.6");
        }
        String real = auth.issue("Alice");
        assertFalse(auth.redeem(real, "6.6.6.6").isPresent(), "this IP is locked out for now");
        assertTrue(auth.redeem(real, "7.7.7.7").isPresent(), "other IPs aren't");
    }

    @Test
    void jsonEscapesHtmlAndControlChars() {
        String j = Json.write(Map.of("t", "</script><b>\"x\"\n"));
        assertFalse(j.contains("<") || j.contains(">"));
        assertTrue(j.contains("\\u003c/script\\u003e") && j.contains("\\\"x\\\"\\n"));
        assertEquals("[1,2.5,null,true]", Json.write(List.of(1, 2.5, Double.NaN, true)).replace("\"", ""));
    }

    @Test
    void apiNeedsALoginAndPagesAreLockedDown() throws Exception {
        web = new WebServer(auth, () -> "{\"supply\":{}}", q -> "{\"rows\":[]}", Logger.getAnonymousLogger());
        web.start("127.0.0.1", 0);
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        String base = "http://127.0.0.1:" + web.port();

        HttpResponse<String> api = http.send(HttpRequest.newBuilder(URI.create(base + "/api/snapshot")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(401, api.statusCode());
        HttpResponse<String> home = http.send(HttpRequest.newBuilder(URI.create(base + "/")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(home.body().contains("/dashboard"), "logged-out visitors get the how-to-log-in page");
        assertTrue(home.headers().firstValue("Content-Security-Policy").orElse("").contains("script-src 'self'"));
        assertEquals("no-store", home.headers().firstValue("Cache-Control").orElse(""));

        HttpResponse<String> bad = http.send(HttpRequest.newBuilder(URI.create(base + "/login?t=nope")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(403, bad.statusCode());

        String token = auth.issue("Alice");
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(URI.create(base + "/login?t=" + token)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(302, login.statusCode());
        String cookie = login.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"));
        String session = cookie.substring(0, cookie.indexOf(';'));

        HttpResponse<String> ok = http.send(HttpRequest.newBuilder(URI.create(base + "/api/snapshot"))
                .header("Cookie", session).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, ok.statusCode());
        assertEquals("{\"supply\":{}}", ok.body());

        HttpResponse<String> post = http.send(HttpRequest.newBuilder(URI.create(base + "/api/snapshot"))
                .header("Cookie", session).POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, post.statusCode(), "read-only: nothing but GET");
    }

    @Test
    void downsampleKeepsEnds() {
        var pts = new java.util.ArrayList<double[]>();
        for (int i = 0; i < 1000; i++) {
            pts.add(new double[]{i, i});
        }
        var d = SnapshotBuilder.downsample(pts, 100);
        assertTrue(d.size() <= 101);
        assertEquals(0, d.get(0)[0]);
        assertEquals(999, d.get(d.size() - 1)[0]);
    }
}
