package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Delivery semantics: ack retry, redundancy suppression and eviction.
 *
 * <p>This logic lived in the relay in v1.0 and was covered by 878 lines of Node
 * tests. Deleting the relay deleted that safety net, so this file is the
 * replacement -- and the reason ClientHub takes its transport and clock by
 * injection is precisely so it can be tested with no sockets and no server.
 */
class ClientHubTest {

    private static final class FakeClient implements ClientHub.Client {
        final List<String> sent = new ArrayList<>();
        Integer closedWith;
        String closeReason;
        boolean deliverable = true;

        @Override public boolean send(String json) {
            if (!deliverable) return false;
            sent.add(json);
            return true;
        }
        @Override public void close(int code, String reason) {
            closedWith = code;
            closeReason = reason;
        }
        @Override public String clientVersion() { return "1.1.0"; }

        Map<String, Object> last() { return Json.parse(sent.get(sent.size() - 1)); }
        long lastSeq() { return (long) Json.num(last(), "seq", -1); }
        int countOfType(String type) {
            return (int) sent.stream()
                .map(Json::parse)
                .filter(m -> type.equals(Json.str(m, "type")))
                .count();
        }
    }

    private static final class FakeClock implements ClientHub.Clock {
        long now = 1_000_000L;
        @Override public long millis() { return now; }
        void advance(long ms) { now += ms; }
    }

    private FakeClock clock;
    private List<String> logs;
    private ClientHub hub;
    private UUID player;

    @BeforeEach
    void setUp() {
        clock = new FakeClock();
        logs = new ArrayList<>();
        hub = new ClientHub(clock, logs::add);
        player = UUID.randomUUID();
    }

    private static RegionCommand cmd(String region, String... paths) {
        List<MediaLibrary.Track> tracks = new ArrayList<>();
        for (String p : paths) tracks.add(new MediaLibrary.Track(p, 100, "e-" + p));
        return new RegionCommand(region, 80, 1500, true, true, tracks, null);
    }

    // ---- delivery -----------------------------------------------------------

    @Test
    void deliversToAConnectedClient() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        assertTrue(hub.deliver(player, cmd("barbastion", "a.mp3"), false));
        assertEquals("play_region", Json.str(c.last(), "type"));
        assertEquals("barbastion", Json.str(c.last(), "region"));
    }

    @Test
    void deliveringToNobodyIsNotAnError() {
        assertFalse(hub.deliver(player, cmd("barbastion", "a.mp3"), false));
    }

    @Test
    @DisplayName("an unchanged command is suppressed once acked, so the heartbeat is free")
    void suppressesRedundantCommands() {
        FakeClient c = new FakeClient();
        hub.register(player, c);

        assertTrue(hub.deliver(player, cmd("barbastion", "a.mp3"), false));
        hub.ack(player, c.lastSeq());
        // Same region, same tracks: nothing for the client to learn.
        assertFalse(hub.deliver(player, cmd("barbastion", "a.mp3"), false));
        assertEquals(1, c.countOfType("play_region"));
    }

    @Test
    void forceOverridesSuppression() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        hub.ack(player, c.lastSeq());
        assertTrue(hub.deliver(player, cmd("barbastion", "a.mp3"), true));
        assertEquals(2, c.countOfType("play_region"));
    }

    @Test
    @DisplayName("a changed track list is not redundant even in the same region")
    void aChangedTrackListIsDelivered() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        hub.ack(player, c.lastSeq());
        assertTrue(hub.deliver(player, cmd("barbastion", "a.mp3", "b.mp3"), false));
    }

    @Test
    @DisplayName("suppression still records the command, so a reconnect gets current state")
    void suppressedCommandsAreStillRemembered() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        hub.ack(player, c.lastSeq());
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        assertNotNull(hub.lastCommandFor(player));
        assertEquals("barbastion", hub.lastCommandFor(player).region());
    }

    // ---- acks ---------------------------------------------------------------

    @Test
    @DisplayName("acks match on seq, not region -- v1.0 cleared the wrong entry")
    void ackMatchesOnSeqNotRegion() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        long seq = c.lastSeq();

        hub.ack(player, seq + 99);          // a stale ack for some other command
        assertTrue(hub.hasPendingAck(player));
        hub.ack(player, seq);
        assertFalse(hub.hasPendingAck(player));
    }

    @Test
    void resendsUntilAckedThenGivesUp() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        assertEquals(1, c.countOfType("play_region"));

        clock.advance(ClientHub.ACK_TIMEOUT_MS + 1);
        hub.reapAcks();
        assertEquals(2, c.countOfType("play_region"));

        clock.advance(ClientHub.ACK_TIMEOUT_MS + 1);
        hub.reapAcks();
        assertEquals(3, c.countOfType("play_region"));

        clock.advance(ClientHub.ACK_TIMEOUT_MS + 1);
        hub.reapAcks();
        assertEquals(3, c.countOfType("play_region"), "must stop at MAX_ACK_ATTEMPTS");
        assertFalse(hub.hasPendingAck(player));
        assertTrue(logs.stream().anyMatch(l -> l.contains("no ack from")),
            "giving up must be loud enough to find in a log");
    }

    @Test
    void doesNotResendBeforeTheTimeout() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        clock.advance(ClientHub.ACK_TIMEOUT_MS - 1);
        hub.reapAcks();
        assertEquals(1, c.countOfType("play_region"));
    }

    @Test
    void dropsPendingAcksForAVanishedClient() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        hub.unregister(player, c);
        clock.advance(ClientHub.ACK_TIMEOUT_MS + 1);
        hub.reapAcks();
        assertFalse(hub.hasPendingAck(player));
    }

    // ---- eviction -----------------------------------------------------------

    @Test
    @DisplayName("a second client evicts the first with 4001, never the other way round")
    void secondClientEvictsTheFirst() {
        FakeClient first = new FakeClient();
        FakeClient second = new FakeClient();
        hub.register(player, first);
        hub.register(player, second);

        assertEquals(ClientHub.CLOSE_REPLACED, first.closedWith);
        assertEquals(1, hub.connectedCount());
        assertTrue(hub.deliver(player, cmd("barbastion", "a.mp3"), true));
        assertEquals(1, second.countOfType("play_region"));
        assertEquals(0, first.countOfType("play_region"));
    }

    @Test
    @DisplayName("a superseded client closing must not unregister its replacement")
    void staleCloseDoesNotEvictTheLiveClient() {
        FakeClient first = new FakeClient();
        FakeClient second = new FakeClient();
        hub.register(player, first);
        hub.register(player, second);

        assertFalse(hub.unregister(player, first), "first is no longer the live client");
        assertTrue(hub.isConnected(player));
    }

    // ---- stop ---------------------------------------------------------------

    @Test
    void stopNamesItsCauseAndClearsState() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        hub.stop(player, "player_quit");

        Map<String, Object> m = c.last();
        assertEquals("stop", Json.str(m, "type"));
        assertEquals("player_quit", Json.str(m, "reason"));
        assertFalse(hub.hasPendingAck(player));
        assertEquals(null, hub.lastCommandFor(player));
    }

    // ---- library updates ----------------------------------------------------

    @Test
    @DisplayName("a library update is not a region command, so it cannot trip suppression")
    void libraryUpdateIsSeparateFromRegionCommands() {
        FakeClient c = new FakeClient();
        hub.register(player, c);
        hub.deliver(player, cmd("barbastion", "a.mp3"), false);
        hub.ack(player, c.lastSeq());

        hub.notifyLibraryUpdate(player, cmd("barbastion", "a.mp3", "b.mp3"), "next-track");

        Map<String, Object> m = c.last();
        assertEquals("library_update", Json.str(m, "type"));
        assertEquals("next-track", Json.str(m, "applyAt"));
        // Crucially it did NOT arrive as play_region, which would have started a
        // crossfade in the middle of whatever is playing.
        assertEquals(1, c.countOfType("play_region"));
        assertFalse(hub.hasPendingAck(player), "a library update needs no ack");
    }

    // ---- send failures ------------------------------------------------------

    @Test
    void aFailedSendIsReportedSoTheTrackerCanRetry() {
        FakeClient c = new FakeClient();
        c.deliverable = false;
        hub.register(player, c);
        // RegionTracker only commits a region when the send succeeded; reporting
        // false here is what makes it retry on the next crossing.
        assertFalse(hub.deliver(player, cmd("barbastion", "a.mp3"), false));
        assertFalse(hub.hasPendingAck(player));
    }
}
