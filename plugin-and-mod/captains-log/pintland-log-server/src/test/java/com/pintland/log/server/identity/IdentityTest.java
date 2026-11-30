package com.pintland.log.server.identity;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.log.server.db.Database;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.db.LogRepository.ClaimOutcome;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

/** The one-time "which King are you" choice, and the journal it seeds. */
class IdentityTest {

    @TempDir
    Path dir;
    Database db;
    LogRepository repo;
    ProfileStore store;
    static final String ALICE = "11111111-1111-1111-1111-111111111111";
    static final String BOB = "22222222-2222-2222-2222-222222222222";

    static final String KING = """
            id: captain_marlow
            name: Captain Marlow
            played-by: Alice
            order: 1
            pages:
              - key: walk-of-shame
                section: The Walk of Shame
                title: How I came to the Isles
                text: |
                  A borrowed boat, a forged letter, and no way home.
            log:
              - key: aleforge
                type: first-visit
                region: aleforge
                section: The Walk of Shame
                text: "First sight of Aleforge. I heard something about some 'trials,' I'll have to investigate that."
            """;

    static final String EVENTS = """
            blank-pages-per-event: 2
            events:
              - id: drunken-trials
                kind: concept
                title: "Concept I: The Founding Feast"
                summary: The founding Concept.
                reports:
                  captain_marlow: Marlow drank, and lived.
              - id: scholar
                kind: mini
                title: "Mini Concept I: The Lost Chart"
                summary: A cartographer taken hostage.
            """;

    @BeforeEach
    void open() throws Exception {
        db = Database.open(dir.resolve("log.db"), Logger.getLogger("test"));
        repo = new LogRepository(db);
        Map<String, Object> king = new Yaml().load(KING);
        Map<String, Object> events = new Yaml().load(EVENTS);
        store = ProfileStore.fromYaml(List.of(king), events);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void profileBuildsWalkOfShameThenAPageSetPerEvent() {
        var p = store.get("captain_marlow").orElseThrow();
        // 1 walk-of-shame page + 1 log entry + 2 events x (summary + 2 blank pages)
        assertEquals(8, p.seeds().size());
        var concept = p.seeds().get(2);
        assertEquals("The Concepts", concept.section());
        assertTrue(concept.text().contains("My report:\nMarlow drank, and lived."));
        assertTrue(concept.meta().get("fill").getAsBoolean());
        var mini = p.seeds().get(5);
        assertEquals("Mini Concepts", mini.section());
        assertFalse(mini.text().contains("My report"), "no report written, so no report heading");
        assertEquals("", p.seeds().get(6).text(), "blank pages are left empty for sketches and notes");
        assertEquals(List.of("aleforge"), p.seenRegions());
        assertTrue(store.isChoice("new"));
        assertFalse(store.isChoice("nobody"));
    }

    @Test
    void seededHistoryComesBeforeAnythingAlreadyWritten() throws Exception {
        var owner = LogRepository.Owner.player(ALICE);
        // A page written long before the player chose who they are.
        repo.create(new LogRepository.NewItem("aaaaaaaa-0000-0000-0000-000000000001", owner, "journal", "journal-page",
                500_000, null, "Unknown date", null, null, null, null, null, null), "an early note", LogRepository.FORMAT_TEXT, ALICE, "op-early");
        Seeder.apply(repo, ALICE, store.get("captain_marlow").orElseThrow(), 9_000_000);
        var journal = repo.list(owner, "journal", 0, 50, true);
        assertTrue(journal.get(0).text().startsWith("A borrowed boat"), "walk of shame first");
        assertEquals("an early note", journal.get(journal.size() - 1).text(), "earlier writing after the seeded history");
    }

    @Test
    void noSecondAleforgeEntryIfTheyAlreadyArrivedBeforeChoosing() throws Exception {
        var owner = LogRepository.Owner.player(ALICE);
        repo.markSeen(ALICE, "region", "aleforge", 100); // walked into Aleforge in survival first
        Seeder.apply(repo, ALICE, store.get("captain_marlow").orElseThrow(), 9_000_000);
        assertEquals(0, repo.list(owner, "log", 0, 50).size(), "their own first visit stands; no duplicate");
        assertEquals(7, repo.list(owner, "journal", 0, 50, true).size(), "the journal pages still arrive");
    }

    @Test
    void aKingCanBeClaimedOnceAndAnAccountChoosesOnce() throws Exception {
        assertEquals(ClaimOutcome.OK, repo.claim(ALICE, "captain_marlow", ALICE, 1));
        assertEquals(ClaimOutcome.TAKEN, repo.claim(BOB, "captain_marlow", BOB, 2));
        assertEquals(ClaimOutcome.ALREADY_CHOSE, repo.claim(ALICE, "new", ALICE, 3));
        assertEquals(Optional.of("captain_marlow"), repo.activeProfile(ALICE));
        // Any number of accounts can be new sailors.
        assertEquals(ClaimOutcome.OK, repo.claim(BOB, "new", BOB, 4));
        assertEquals(ClaimOutcome.OK, repo.claim("33333333-3333-3333-3333-333333333333", "new", "x", 5));
        assertEquals(java.util.Set.of("captain_marlow"), repo.takenProfiles());
    }

    @Test
    void seedingFillsTheJournalInReadingOrderAndMarksAleforgeSeen() throws Exception {
        var owner = LogRepository.Owner.player(ALICE);
        Seeder.apply(repo, ALICE, store.get("captain_marlow").orElseThrow(), 1_000_000);
        var journal = repo.list(owner, "journal", 0, 50, true);
        assertEquals(7, journal.size());
        assertTrue(journal.get(0).text().startsWith("A borrowed boat"), "opens on the walk of shame");
        assertEquals("Concept I: The Founding Feast", parseTitle(journal.get(1).meta()));
        var log = repo.list(owner, "log", 0, 50);
        assertEquals(1, log.size());
        assertTrue(log.get(0).text().startsWith("First sight of Aleforge."));
        assertFalse(repo.markSeen(ALICE, "region", "aleforge", 2), "the walk of shame already counts as the first visit");
    }

    @Test
    void resetTrashesSeedsAndReclaimingRestoresThemWithoutDuplicates() throws Exception {
        var owner = LogRepository.Owner.player(ALICE);
        var king = store.get("captain_marlow").orElseThrow();
        repo.claim(ALICE, "captain_marlow", ALICE, 1);
        Seeder.apply(repo, ALICE, king, 1_000_000);
        // The player writes on one of their pages before the reset.
        String page = repo.list(owner, "journal", 0, 50, true).get(2).id();
        repo.edit(page, owner, 1, "my sketch notes", LogRepository.FORMAT_TEXT, ALICE, "op-edit", 1_000_100);

        assertEquals(Optional.of("captain_marlow"), repo.revokeClaim(ALICE, "admin", 2_000_000));
        assertEquals(8, Seeder.withdraw(repo, ALICE, "captain_marlow", "admin", 2_000_000));
        assertEquals(0, repo.list(owner, "journal", 0, 50, true).size());
        assertEquals(8, repo.trash(owner, 0, 50).size(), "in the Trash, not deleted");
        assertEquals(Optional.empty(), repo.activeProfile(ALICE));

        assertEquals(ClaimOutcome.OK, repo.claim(ALICE, "captain_marlow", ALICE, 3_000_000));
        Seeder.apply(repo, ALICE, king, 3_000_000);
        var journal = repo.list(owner, "journal", 0, 50, true);
        assertEquals(7, journal.size(), "same pages back, no duplicates");
        assertEquals("my sketch notes", repo.get(page).orElseThrow().text(), "their own writing survived the reset");
    }

    @Test
    void resetFreesTheKingForSomeoneElse() throws Exception {
        repo.claim(ALICE, "captain_marlow", ALICE, 1);
        repo.revokeClaim(ALICE, "admin", 2);
        assertEquals(ClaimOutcome.OK, repo.claim(BOB, "captain_marlow", BOB, 3));
    }

    @Test
    void shippedLiquorKingProfilesLoad() throws Exception {
        // The real Liquor King profiles (profiles/kings/*.yml, profiles/events.yml) are private and not in the
        // public repo (see PRIVATE-ASSETS.md). This test runs only when they have been copied back in locally.
        Path profiles = Path.of("src/main/resources/profiles");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(profiles.resolve("kings"))
                && java.nio.file.Files.isRegularFile(profiles.resolve("events.yml")), "private profiles not present");
        ProfileStore shipped = ProfileStore.load(profiles);
        assertFalse(shipped.all().isEmpty());
        for (var king : shipped.all()) {
            // Each event gives a summary page plus 2 blank pages, beside their walk-of-shame pages and the Aleforge entry
            long eventPages = king.seeds().stream().filter(s -> s.key().startsWith("event:")).count();
            assertEquals(0, eventPages % 3, king.id());
            var wos = king.seeds().stream().filter(s -> "walk-of-shame".equals(s.key())).findFirst().orElseThrow();
            assertFalse(wos.text().isBlank(), king.id() + " needs a walk of shame");
            assertEquals(List.of("aleforge"), king.seenRegions(), king.id());
            for (var s : king.seeds()) {
                assertFalse(s.text().indexOf(0x2014) >= 0, king.id() + " has an em dash in " + s.key());
            }
        }
    }

    private static String parseTitle(String meta) {
        return com.google.gson.JsonParser.parseString(meta).getAsJsonObject().get("title").getAsString();
    }

    @SuppressWarnings("unused")
    private static Map<String, Object> y(String s) {
        return new Yaml().load(s);
    }
}
