package gg.pintland.audio;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Watches players crossing block boundaries, resolves their current WorldGuard
 * region to an audio mapping, and fires a region command to the player's app — but only
 * once a candidate region has stabilised (hysteresis), so standing in a doorway
 * doesn't rapidly flip music back and forth.
 *
 * <p>It is also responsible for <em>re-asserting</em> that state. A region change
 * used to be announced exactly once, which meant any dropped message left the
 * player silent until they happened to walk into a different region. Now the
 * committed region is re-sent whenever a player's app connects, and on a periodic heartbeat — see {@link #resync}, {@link
 * #resyncAll} and {@link #heartbeat}. Re-assertion is idempotent: ClientHub
 * skips delivery when nothing changed, and the app no-ops on a track list it is
 * already playing.
 *
 * <p>All methods here touch WorldGuard and Bukkit state and MUST run on the
 * server's main thread.
 */
public final class RegionTracker implements Listener {

    /** Per-player region tracking state. */
    private static final class State {
        String currentRegion;        // audio region currently playing (null until first fire)
        String candidateRegion;      // a different region we're considering switching to
        int candidateCrossings;      // consecutive block-crossings the candidate has held
        Block candidateEntryBlock;   // where the candidate region first appeared (approx boundary)
        java.util.List<String> place;          // regions last reported as "standing in"
        java.util.List<String> placeCandidate; // a different set seen on recent crossings
        int placeCrossings;
    }

    /**
     * Where a committed region decision goes. v1.0 called RelayLink directly;
     * v1.1 builds a command from the media library and hands it to ClientHub.
     * Behind an interface so the hysteresis below stays untouched -- it is tuned,
     * and changing it in the same release as the audio engine would make any
     * regression un-bisectable.
     */
    public interface Sink {
        /** @return whether the message actually went out */
        boolean send(UUID player, String regionKey, boolean force);
        void playerQuit(UUID player);
        /** False when nobody is listening, so the heartbeat can skip the work. */
        boolean anyClients();
        /** The regions at the player's position changed, music or not. */
        default void place(UUID player, java.util.List<String> regions) { }
    }

    private final Sink sink;
    private final WorldGuardBridge worldGuard;
    /** Which region ids currently have music. Backed by the live media library. */
    private final java.util.function.Predicate<String> hasAudio;
    private final int consecutiveCrossings;
    private final int blocksPastBoundary;

    private final Map<UUID, State> states = new HashMap<>();

    public RegionTracker(Sink sink, WorldGuardBridge worldGuard,
                         java.util.function.Predicate<String> hasAudio,
                         int consecutiveCrossings, int blocksPastBoundary) {
        this.sink = sink;
        this.worldGuard = worldGuard;
        this.hasAudio = hasAudio;
        this.consecutiveCrossings = Math.max(1, consecutiveCrossings);
        this.blocksPastBoundary = Math.max(1, blocksPastBoundary);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        // Performance-critical: only proceed when the player crossed a block
        // boundary. Same-block movement (looking around, sub-block steps) exits early.
        if (event.getFrom().getBlock().equals(event.getTo().getBlock())) {
            return;
        }
        handleCrossing(event.getPlayer(), event.getTo());
    }

    /**
     * A teleport is not a PlayerMoveEvent, and hysteresis exists for doorways, not
     * deliberate jumps. Without this, /warp or /home left a player who then stood
     * still on the old region's music indefinitely.
     */
    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        commitNow(event.getPlayer(), event.getTo());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        commitNow(event.getPlayer(), event.getRespawnLocation());
    }

    /** Switch straight to wherever {@code to} is, skipping the doorway hysteresis. */
    private void commitNow(Player player, Location to) {
        if (player == null || to == null) return;
        State st = states.computeIfAbsent(player.getUniqueId(), k -> new State());
        String resolved = resolveAndNote(player, st, to, /* force */ true);
        resetCandidate(st);
        if (!resolved.equals(st.currentRegion) && fire(player, resolved, /* force */ false)) {
            st.currentRegion = resolved;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        states.remove(id);
        // Tell the hub too, or the player's app keeps playing the region they
        // logged out of. The hub turns this into a `stop` for their client.
        sink.playerQuit(id);
    }

    /** Public so a fresh join can be seeded to the player's starting region. */
    public void seed(Player player) {
        handleCrossing(player, player.getLocation());
    }

    // ---- re-assertion -------------------------------------------------------

    /**
     * Force a full re-resolve and re-send for one player, ignoring both the
     * committed region and the hysteresis counters.
     *
     * <p>This is the guaranteed path: it runs when the player's app connects, so
     * launching the app is by itself enough to get audio, no matter what state
     * the plugin, the relay, or the app were previously in.
     */
    public void resync(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        State st = states.computeIfAbsent(id, k -> new State());
        String resolved = resolveAndNote(player, st, player.getLocation(), /* force */ true);
        resetCandidate(st);
        if (fire(player, resolved, /* force */ true)) {
            st.currentRegion = resolved;
        }
    }

    /** Re-assert every online player's region. */
    public void resyncAll(Collection<? extends Player> players) {
        for (Player p : players) {
            resync(p);
        }
    }

    /**
     * Periodic re-assertion of the already-committed region for every player.
     *
     * <p>The safety net that makes the whole system self-healing: whatever goes
     * wrong — a dropped message, a plugin reload that clears the
     * delivery record, an app that reconnected while the plugin wasn't looking —
     * the correct state is re-sent within one heartbeat with no user input.
     *
     * <p>Deliberately re-sends the <em>committed</em> region rather than
     * re-running the region decision, so it can never race or short-circuit the
     * hysteresis in {@link #handleCrossing}. A player who has no committed
     * region yet (the plugin enabled while they were online) gets seeded.
     */
    public void heartbeat(Collection<? extends Player> players) {
        if (!sink.anyClients()) return; // nobody listening; nothing to re-assert into
        for (Player p : players) {
            State st = states.get(p.getUniqueId());
            if (st == null || st.currentRegion == null) {
                seed(p);
                continue;
            }
            // Backstop for anything that moved the music out of step with where
            // the player stands without firing an event above: portals, other
            // plugins, or a region created or edited around them. This is at most
            // one switch per heartbeat, so it cannot flip-flop in a doorway.
            String live = resolveAndNote(p, st, p.getLocation(), /* force */ true);
            if (!live.equals(st.currentRegion)) {
                if (fire(p, live, /* force */ false)) {
                    st.currentRegion = live;
                    resetCandidate(st);
                }
                continue;
            }
            // Not forced: ClientHub recognises an unchanged command and skips
            // delivery, so the steady-state cost of this is one map lookup per
            // player and nothing reaches the app at all.
            fire(p, st.currentRegion, /* force */ false);
        }
    }

    // ---- movement -----------------------------------------------------------

    private void handleCrossing(Player player, Location to) {
        UUID id = player.getUniqueId();
        State st = states.computeIfAbsent(id, k -> new State());
        String resolved = resolveAndNote(player, st, to, /* force */ false);

        // First observation: fire immediately so the player gets audio on join.
        if (st.currentRegion == null) {
            // Only commit when the send succeeded. Committing regardless used to
            // mean a message dropped while the relay was down left the tracker
            // convinced the player was already hearing that region, so it never
            // tried again.
            if (fire(player, resolved, /* force */ false)) {
                st.currentRegion = resolved;
            }
            resetCandidate(st);
            return;
        }

        // Still in the same audio region — nothing to consider.
        if (resolved.equals(st.currentRegion)) {
            resetCandidate(st);
            return;
        }

        // A different region than what's playing. Track it as a candidate.
        if (!resolved.equals(st.candidateRegion)) {
            st.candidateRegion = resolved;
            st.candidateCrossings = 1;
            st.candidateEntryBlock = to.getBlock();
        } else {
            st.candidateCrossings++;
        }

        boolean heldEnough = st.candidateCrossings >= consecutiveCrossings;
        boolean pastBoundary = st.candidateEntryBlock != null
                && horizontalBlocks(st.candidateEntryBlock, to.getBlock()) >= blocksPastBoundary;

        if (heldEnough || pastBoundary) {
            if (fire(player, resolved, /* force */ false)) {
                st.currentRegion = resolved;
                resetCandidate(st);
            }
            // On a failed send the candidate is left standing, so the next
            // crossing retries the switch rather than forgetting it happened.
        }
    }

    private void resetCandidate(State st) {
        st.candidateRegion = null;
        st.candidateCrossings = 0;
        st.candidateEntryBlock = null;
    }

    private static double horizontalBlocks(Block a, Block b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.hypot(dx, dz);
    }

    /**
     * One WorldGuard query per crossing, answering both questions: which region's
     * music applies, and which regions the player is standing in. The second is
     * what lets a region with no soundtrack still show as itself in the app.
     *
     * @param force report a changed place immediately (teleports, resyncs, the
     *              heartbeat). Otherwise it must hold for the same number of
     *              crossings as the music, so a doorway cannot flicker the picture.
     */
    private String resolveAndNote(Player player, State st, Location loc, boolean force) {
        java.util.List<String> ids = worldGuard.applicableRegions(loc);
        notePlace(player, st, ids, force);
        for (String id : ids) {
            if (hasAudio.test(id)) return id;
        }
        return "default";
    }

    private void notePlace(Player player, State st, java.util.List<String> ids, boolean force) {
        if (ids.equals(st.place)) {
            st.placeCandidate = null;
            st.placeCrossings = 0;
            return;
        }
        if (!force && st.place != null) {
            if (!ids.equals(st.placeCandidate)) {
                st.placeCandidate = ids;
                st.placeCrossings = 1;
            } else {
                st.placeCrossings++;
            }
            if (st.placeCrossings < consecutiveCrossings) return;
        }
        st.place = ids;
        st.placeCandidate = null;
        st.placeCrossings = 0;
        sink.place(player.getUniqueId(), ids);
    }

    /** Resolve the highest-priority applicable region that has an audio mapping. */
    private String resolveRegion(Player player, Location loc) {
        return worldGuard.resolveRegion(loc, hasAudio::test);
    }

    /** Send the audio for a region. Returns whether the message actually went out. */
    private boolean fire(Player player, String regionKey, boolean force) {
        return sink.send(player.getUniqueId(), regionKey, force);
    }

    // ---- diagnostics ---------------------------------------------------------

    /** Committed region for a player, or null if none has been sent yet. */
    public String committedRegion(UUID id) {
        State st = states.get(id);
        return st == null ? null : st.currentRegion;
    }

    /** Region the player is standing in right now, independent of what was sent. */
    public String liveRegion(Player player) {
        return resolveRegion(player, player.getLocation());
    }
}
