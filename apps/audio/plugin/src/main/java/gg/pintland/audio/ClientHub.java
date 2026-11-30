package gg.pintland.audio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Delivery: who is connected, what they were last told, and which of those
 * commands have not been acknowledged.
 *
 * <p>This is v1.0's relay routing (relay.js:170-291) moved in-process. Deleting
 * the relay also deleted the 878 lines of Node tests that covered exactly this
 * logic -- ack retry, redundancy suppression, eviction, orphan grace -- which is
 * the most bug-prone code in the system. So this class takes its {@link Client}
 * transport and its {@link Clock} by injection and makes no static Bukkit calls,
 * which means the whole of it is unit-testable with no sockets and no server.
 * That is a design constraint, not a later refactor.
 *
 * <p>Thread-safe: mutated from WebSocket decoder threads and the ack reaper,
 * read from the main thread and the status endpoint.
 */
final class ClientHub {

    /** One connected app. Implemented over a WebSocket in production, trivially in tests. */
    interface Client {
        boolean send(String json);
        void close(int code, String reason);
        String clientVersion();
        /** Features the app declared in client_hello. Empty for v1.2 and older. */
        default java.util.Set<String> capabilities() { return java.util.Set.of(); }
    }

    interface Clock {
        long millis();
    }

    static final int MAX_ACK_ATTEMPTS = 3;
    static final long ACK_TIMEOUT_MS = 8000;

    /** Close codes. 4001 is the one the client must never auto-reconnect from. */
    static final int CLOSE_REPLACED = 4001;
    static final int CLOSE_BAD_PROTOCOL = 4002;
    static final int CLOSE_BAD_TOKEN = 4003;

    private static final class Pending {
        final long seq;
        final RegionCommand command;
        int attempts;
        long nextDueAt;

        Pending(long seq, RegionCommand command, long dueAt) {
            this.seq = seq;
            this.command = command;
            this.attempts = 1;
            this.nextDueAt = dueAt;
        }
    }

    private final Clock clock;
    private final Consumer<String> log;
    private final AtomicLong seqCounter = new AtomicLong();

    private final Map<UUID, Client> clients = new ConcurrentHashMap<>();
    private final Map<UUID, RegionCommand> lastCommand = new ConcurrentHashMap<>();
    private final Map<UUID, Pending> pendingAcks = new ConcurrentHashMap<>();
    /** Last state the app reported, for /status and /pa status. */
    private final Map<UUID, Map<String, Object>> clientState = new ConcurrentHashMap<>();

    ClientHub(Clock clock, Consumer<String> log) {
        this.clock = clock;
        this.log = log;
    }

    // ---- connection lifecycle ----------------------------------------------

    /**
     * Register a newly authenticated app. Any existing connection for the same
     * player is closed with {@link #CLOSE_REPLACED}; the client treats that as
     * "playing elsewhere" and deliberately does NOT reconnect, because two
     * clients that both reconnect kick each other forever.
     */
    void register(UUID player, Client client) {
        Client old = clients.put(player, client);
        if (old != null && old != client) {
            old.close(CLOSE_REPLACED, "replaced by another client");
            log.accept("evicted an older client for " + player);
        }
    }

    /** Returns true if this exact client was the live one and has now been removed. */
    boolean unregister(UUID player, Client client) {
        boolean removed = clients.remove(player, client);
        if (removed) {
            pendingAcks.remove(player);
            clientState.remove(player);
        }
        return removed;
    }

    boolean isConnected(UUID player) {
        return clients.containsKey(player);
    }

    int connectedCount() {
        return clients.size();
    }

    java.util.Set<UUID> connectedPlayers() {
        return clients.keySet();
    }

    Client clientOf(UUID player) {
        return clients.get(player);
    }

    void recordState(UUID player, Map<String, Object> state) {
        clientState.put(player, state);
    }

    Map<String, Object> stateOf(UUID player) {
        return clientState.get(player);
    }

    RegionCommand lastCommandFor(UUID player) {
        return lastCommand.get(player);
    }

    /** True if the player's connected app declared {@code capability}. */
    boolean supports(UUID player, String capability) {
        Client c = clients.get(player);
        return c != null && c.capabilities().contains(capability);
    }

    /**
     * Send a frame outside the region-command path (sounds, layers, notices).
     * No ack, no retry: these are fire-and-forget by design, and an app that
     * missed one gets the current state again on its next resync.
     */
    boolean sendRaw(UUID player, String json) {
        Client c = clients.get(player);
        return c != null && c.send(json);
    }

    // ---- delivery -----------------------------------------------------------

    /**
     * Send a region command, unless it would tell the client something it
     * already knows.
     *
     * @param force skip redundancy suppression (a resync, or a fresh connection)
     * @return true if the command was sent
     */
    boolean deliver(UUID player, RegionCommand cmd, boolean force) {
        RegionCommand previous = lastCommand.get(player);
        // Remember regardless of whether we send: the heartbeat re-asserts the
        // committed region constantly, and a player who reconnects must get the
        // current state even if the last send was suppressed.
        lastCommand.put(player, cmd);

        if (!force && previous != null
                && previous.signature().equals(cmd.signature())
                && !pendingAcks.containsKey(player)
                && clients.containsKey(player)) {
            return false;
        }

        Client c = clients.get(player);
        if (c == null) return false;

        long seq = seqCounter.incrementAndGet();
        if (!c.send(cmd.toPlayRegionJson(seq, clock.millis()))) return false;
        pendingAcks.put(player, new Pending(seq, cmd, clock.millis() + ACK_TIMEOUT_MS));
        return true;
    }

    /** A file changed under a region. Sent outside the region-command path so it
     *  cannot trip redundancy suppression or start a crossfade mid-song. */
    void notifyLibraryUpdate(UUID player, RegionCommand cmd, String applyAt) {
        Client c = clients.get(player);
        if (c == null) return;
        lastCommand.put(player, cmd);
        c.send(cmd.toLibraryUpdateJson(applyAt));
    }

    void stop(UUID player, String reason) {
        lastCommand.remove(player);
        pendingAcks.remove(player);
        Client c = clients.get(player);
        if (c != null) c.send(Json.object("type", "stop", "reason", reason));
    }

    void stopAll(String reason) {
        for (UUID p : List.copyOf(clients.keySet())) stop(p, reason);
    }

    void ack(UUID player, long seq) {
        Pending p = pendingAcks.get(player);
        // Match on seq, not region. v1.0 acked by region alone, so an ack for a
        // re-sent identical region cleared the wrong pending entry.
        if (p != null && p.seq == seq) pendingAcks.remove(player);
    }

    /**
     * Resend commands that went unacknowledged. Driven by a single 1 Hz task
     * rather than v1.0's per-command setTimeout: bounded threads, and no timer
     * left dangling at shutdown.
     */
    void reapAcks() {
        long now = clock.millis();
        for (Map.Entry<UUID, Pending> e : pendingAcks.entrySet()) {
            UUID player = e.getKey();
            Pending p = e.getValue();
            if (now < p.nextDueAt) continue;

            if (p.attempts >= MAX_ACK_ATTEMPTS) {
                log.accept("no ack from " + player + " for seq " + p.seq
                    + " after " + p.attempts + " attempts");
                pendingAcks.remove(player);
                continue;
            }
            Client c = clients.get(player);
            if (c == null) { pendingAcks.remove(player); continue; }

            p.attempts++;
            p.nextDueAt = now + ACK_TIMEOUT_MS;
            log.accept("resend play_region seq=" + p.seq
                + " attempt " + p.attempts + "/" + MAX_ACK_ATTEMPTS + " to " + player);
            c.send(p.command.toPlayRegionJson(p.seq, clock.millis()));
        }
    }

    boolean hasPendingAck(UUID player) {
        return pendingAcks.containsKey(player);
    }

    // ---- status -------------------------------------------------------------

    /** Per-player rows for /status and /pa status. */
    List<Map<String, Object>> describePlayers(Map<UUID, String> names) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<UUID, Client> e : clients.entrySet()) {
            UUID id = e.getKey();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uuid", id.toString());
            row.put("name", names.getOrDefault(id, "(offline)"));
            RegionCommand cmd = lastCommand.get(id);
            row.put("region", cmd == null ? null : cmd.region());
            row.put("tracks", cmd == null ? 0 : cmd.tracks().size());
            row.put("acked", !pendingAcks.containsKey(id));
            row.put("clientVersion", e.getValue().clientVersion());
            Map<String, Object> st = clientState.get(id);
            if (st != null) row.put("nowPlaying", st);
            out.add(row);
        }
        return out;
    }
}
