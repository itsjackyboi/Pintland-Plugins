package gg.pintland.audio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a player should be hearing: the region, its mix settings, and the exact
 * files that make it up.
 *
 * <p>v1.0 put a SoundCloud URL on the wire, so changing audio backend meant
 * changing the plugin, the relay and the renderer together. This carries a
 * source <em>descriptor</em> instead, which is what makes the client's
 * TrackSource swappable.
 */
record RegionCommand(String region,
                     int volume,
                     int fadeMs,
                     boolean shuffle,
                     boolean loop,
                     List<MediaLibrary.Track> tracks,
                     String credits,
                     List<MediaLibrary.Track> window,
                     long originMs,
                     String schedule) {

    /**
     * A command with no program: the app shuffles and loops {@code tracks} on its
     * own. Used for silence and for regions with a track of unknown length.
     *
     * <p>Program commands also carry: {@code window}, the list the app loops;
     * {@code originMs}, the wall-clock time position 0 of that list played; and
     * {@code schedule}, "programAnchor:playthrough", which identifies the
     * schedule independently of which window shape was sent.
     */
    RegionCommand(String region, int volume, int fadeMs, boolean shuffle, boolean loop,
                  List<MediaLibrary.Track> tracks, String credits) {
        this(region, volume, fadeMs, shuffle, loop, tracks, credits, null, 0, null);
    }

    static RegionCommand silence(String region) {
        return new RegionCommand(region, 0, 1500, true, true, List.of(), null);
    }

    /** What actually goes on the wire: the program window if there is one. */
    List<MediaLibrary.Track> sent() {
        return window != null ? window : tracks;
    }

    boolean hasAudio() {
        return tracks != null && !tracks.isEmpty();
    }

    /**
     * Everything a client would hear differently. Two commands with equal
     * signatures are interchangeable, so re-sending one is pure noise -- this is
     * what suppresses the heartbeat's repeated re-assertion of an unchanged
     * region. Deliberately excludes fadeMs and credits, which do not change what
     * is played.
     */
    String signature() {
        StringBuilder sb = new StringBuilder();
        sb.append(region).append('|').append(volume).append('|')
          .append(shuffle).append('|').append(loop).append('|')
          // The playthrough, NOT the window: a bridge window and the plain
          // window of the same playthrough describe the same schedule, so a
          // player already on the bridge must not be re-sent the plain one.
          .append(schedule).append('|');
        if (tracks != null) {
            for (MediaLibrary.Track t : tracks) {
                // Duration is part of what is heard: in a shared region it moves
                // every track boundary, so a change must reach the client.
                sb.append(t.path()).append('@').append(t.etag())
                  .append('#').append(t.durationMs()).append(';');
            }
        }
        return sb.toString();
    }

    /**
     * True when the client can put this region on the shared timeline: every
     * track has a known length. The v1.2 client checks the same condition
     * (player.js: {@code tracks.every(t => t.durationMs > 0)}).
     */
    boolean shared() {
        return hasAudio() && tracks.stream().allMatch(t -> t.durationMs() > 0);
    }

    /** The {@code source} object as it appears on the wire. Null means silence. */
    Object sourceJson() {
        if (!hasAudio()) return null;
        List<MediaLibrary.Track> out = sent();
        List<Object> arr = new ArrayList<>(out.size());
        for (MediaLibrary.Track t : out) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", t.path());
            m.put("etag", t.etag());
            m.put("bytes", t.bytes());
            if (t.durationMs() > 0) m.put("durationMs", t.durationMs());
            arr.add(m);
        }
        Map<String, Object> src = new LinkedHashMap<>();
        src.put("kind", "self-hosted");
        src.put("tracks", arr);
        return src;
    }

    String toPlayRegionJson(long seq) {
        return toPlayRegionJson(seq, System.currentTimeMillis());
    }

    /**
     * @param sendTimeMs wall-clock time of THIS send, not of building the
     *                   command. The client derives its clock offset from
     *                   {@code serverNow}, so an ack-retry resending a stale
     *                   stamp 8s later would put that player 8s behind.
     *
     * <p>With a program, {@code serverNow} is not wall-clock time but time since
     * position 0 of the window: the app computes {@code serverNow % total}, so
     * this is how the server tells it exactly where in the window it is.
     */
    String toPlayRegionJson(long seq, long sendTimeMs) {
        long serverNow = window != null ? sendTimeMs - originMs : sendTimeMs;
        return Json.object(
            "type", "play_region",
            "seq", seq,
            "region", region,
            "volume", volume,
            "fadeMs", fadeMs,
            "shuffle", shuffle,
            "loop", loop,
            "source", sourceJson(),
            "credits", credits,
            "shared", shared(),
            "serverNow", serverNow);
    }

    /**
     * The same payload on a named layer other than music (1.4+ apps, capability
     * "layers"). Ambient loops ride this: rain or tavern chatter under the
     * region's music, with their own volume and fades. No seq/ack: a missed
     * layer frame is re-sent on the next resync.
     */
    String toLayerPlayJson(String layer, long sendTimeMs) {
        long serverNow = window != null ? sendTimeMs - originMs : sendTimeMs;
        return Json.object(
            "type", "layer_play",
            "layer", layer,
            "region", region,
            "volume", volume,
            "fadeMs", fadeMs,
            "shuffle", shuffle,
            "loop", loop,
            "source", sourceJson(),
            "shared", window != null && shared(),
            "serverNow", serverNow);
    }

    static String layerStopJson(String layer, int fadeMs) {
        return Json.object("type", "layer_stop", "layer", layer, "fadeMs", fadeMs);
    }

    String toLibraryUpdateJson(String applyAt) {
        return Json.object(
            "type", "library_update",
            "region", region,
            "source", sourceJson(),
            "applyAt", applyAt,
            "credits", credits);
    }
}
