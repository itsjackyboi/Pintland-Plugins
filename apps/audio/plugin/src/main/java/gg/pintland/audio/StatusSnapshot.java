package gg.pintland.audio;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An immutable picture of everything /status needs that only the main thread can
 * safely read.
 *
 * <p>Rebuilt by the heartbeat task while it already holds the player list, so it
 * costs nothing extra. The status endpoint then serialises this instead of
 * calling {@code getOnlinePlayers()} on an HTTP thread, which has three
 * consequences worth having: the endpoint is main-thread-safe by construction,
 * it is lock-free, and it still answers when the server is lagging -- which is
 * exactly when someone is trying to read it.
 *
 * <p>The tradeoff is staleness, so {@code snapshotAgeMs} is reported in the
 * response. Nobody should have to guess whether they are looking at live data.
 */
record StatusSnapshot(long builtAt,
                      String pluginVersion,
                      long uptimeSeconds,
                      Map<UUID, String> onlineNames,
                      Map<UUID, String> standingRegion,
                      Map<UUID, String> committedRegion,
                      int libraryRegions,
                      int libraryTracks,
                      long libraryBytes,
                      List<MediaLibrary.Reject> rejects,
                      List<String> unmatchedFolders) {

    static StatusSnapshot empty(String version) {
        return new StatusSnapshot(System.currentTimeMillis(), version, 0,
            Map.of(), Map.of(), Map.of(), 0, 0, 0L, List.of(), List.of());
    }
}
