package com.pintland.log.server.identity;

import com.pintland.log.server.db.LogRepository;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * Writes a claimed King's starting pages into the player's own log, and takes them back out
 * (to the Trash, never deleted) if an admin resets the claim. No Bukkit types: unit tested.
 *
 * <p>Idempotent: each seed has a fixed item id and op id derived from player, King and page key,
 * so claiming again after a reset brings the same pages back instead of duplicating them.
 */
public final class Seeder {
    private Seeder() {}

    /** @return how many pages are now present (new or restored). */
    public static int apply(LogRepository repo, String player, ProfileStore.Profile profile, long now) throws SQLException {
        LogRepository.Owner owner = LogRepository.Owner.player(player);
        List<ProfileStore.Seed> seeds = profile.seeds();
        // The King's history comes before anything already in the book, in page order, so a
        // journal read oldest-first opens on the Walk of Shame.
        long base = Math.min(now, repo.earliestCreated(owner).orElse(now));
        int count = 0;
        for (int i = 0; i < seeds.size(); i++) {
            ProfileStore.Seed s = seeds.get(i);
            String key = "seed:" + player + ":" + profile.id() + ":" + s.key();
            String itemId = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
            long at = base - (long) (seeds.size() - i) * 1000L;
            if (s.region() != null && repo.get(itemId).isEmpty() && !repo.markSeen(player, "region", s.region(), now)) {
                // They already discovered this place in survival before choosing who they are;
                // that entry is their first visit, so don't write a second one.
                continue;
            }
            var item = new LogRepository.NewItem(itemId, owner, s.tab(), s.type(), at, null, s.section(),
                    null, null, null, null, s.region(), s.meta().toString());
            var result = repo.create(item, s.text(), LogRepository.FORMAT_TEXT, "seed:" + profile.id(), key);
            if (result.duplicate()) {
                repo.restore(itemId, owner); // back from the Trash after a reset; no-op otherwise
            }
            count++;
        }
        for (String region : profile.seenRegions()) {
            repo.markSeen(player, "region", region, now); // no-op if already seen
        }
        return count;
    }

    /** Move a profile's seeded pages to the Trash. Player edits stay in their revision history. */
    public static int withdraw(LogRepository repo, String player, String profileId, String by, long now) throws SQLException {
        LogRepository.Owner owner = LogRepository.Owner.player(player);
        int n = 0;
        for (String id : repo.seededItems(owner, profileId)) {
            if (repo.hide(id, owner, by, now)) {
                n++;
            }
        }
        return n;
    }
}
