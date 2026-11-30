package com.pintland.log.server.db;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.log.server.db.LogRepository.NewItem;
import com.pintland.log.server.db.LogRepository.Owner;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Save, edit, revision, trash and replay paths against a real SQLite file. */
class LogRepositoryTest {

    @TempDir
    Path dir;
    Database db;
    LogRepository repo;
    final Owner alice = Owner.player("11111111-1111-1111-1111-111111111111");
    final Owner bob = Owner.player("22222222-2222-2222-2222-222222222222");

    @BeforeEach
    void open() throws Exception {
        db = Database.open(dir.resolve("log.db"), Logger.getLogger("test"));
        repo = new LogRepository(db);
    }

    @AfterEach
    void close() {
        db.close();
    }

    private NewItem item(Owner owner, String tab, long at) {
        return new NewItem(UUID.randomUUID().toString(), owner, tab, "journal-page", at, 217L,
                "Mooringday in the 12th Keg of Goldsun", "world", 1.0, 64.0, 2.0, null, null);
    }

    @Test
    void createThenReadBack() throws Exception {
        NewItem it = item(alice, "journal", 1000);
        var r = repo.create(it, "Ahoy.", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        assertEquals(1, r.rev());
        assertFalse(r.duplicate());
        var view = repo.get(it.id()).orElseThrow();
        assertEquals("Ahoy.", view.text());
        assertEquals(217L, view.pintlandDay());
        assertEquals(1000, view.createdAt());
        assertFalse(view.hidden());
    }

    @Test
    void editKeepsEveryOldRevision() throws Exception {
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "v1", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        repo.edit(it.id(), alice, 1, "v2", LogRepository.FORMAT_TEXT, alice.id(), "op-2", 2000);
        repo.edit(it.id(), alice, 2, "v3", LogRepository.FORMAT_TEXT, alice.id(), "op-3", 3000);

        assertEquals("v3", repo.get(it.id()).orElseThrow().text());
        List<LogRepository.RevisionView> revs = repo.revisions(it.id());
        assertEquals(List.of("v1", "v2", "v3"), revs.stream().map(LogRepository.RevisionView::text).toList());
        assertEquals(List.of(1, 2, 3), revs.stream().map(LogRepository.RevisionView::rev).toList());
    }

    @Test
    void replayedOpIsAppliedOnlyOnce() throws Exception {
        // The client resends its queue after a reconnect. The second copy must change nothing.
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "v1", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        var first = repo.edit(it.id(), alice, 1, "v2", LogRepository.FORMAT_TEXT, alice.id(), "op-2", 2000);
        var again = repo.edit(it.id(), alice, 1, "v2", LogRepository.FORMAT_TEXT, alice.id(), "op-2", 2500);
        var createAgain = repo.create(it, "v1", LogRepository.FORMAT_TEXT, alice.id(), "op-1");

        assertFalse(first.duplicate());
        assertTrue(again.duplicate());
        assertEquals(first.rev(), again.rev());
        assertTrue(createAgain.duplicate());
        assertEquals(2, repo.revisions(it.id()).size());
    }

    @Test
    void staleEditIsStoredAndFlaggedNeverDropped() throws Exception {
        // Same page edited on two computers, both starting from revision 1.
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "v1", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        var laptop = repo.edit(it.id(), alice, 1, "from laptop", LogRepository.FORMAT_TEXT, alice.id(), "op-a", 2000);
        var desktop = repo.edit(it.id(), alice, 1, "from desktop", LogRepository.FORMAT_TEXT, alice.id(), "op-b", 2100);

        assertFalse(laptop.conflict());
        assertTrue(desktop.conflict());
        assertEquals(List.of("v1", "from laptop", "from desktop"),
                repo.revisions(it.id()).stream().map(LogRepository.RevisionView::text).toList());
        assertTrue(repo.get(it.id()).orElseThrow().conflict());
    }

    @Test
    void hideMovesToTrashAndRestoreBringsItBack() throws Exception {
        NewItem a = item(alice, "journal", 1000);
        NewItem b = item(alice, "journal", 2000);
        repo.create(a, "keep", LogRepository.FORMAT_TEXT, alice.id(), "op-a");
        repo.create(b, "oops", LogRepository.FORMAT_TEXT, alice.id(), "op-b");

        assertTrue(repo.hide(b.id(), alice, alice.id(), 3000));
        assertFalse(repo.hide(b.id(), alice, alice.id(), 3001)); // already hidden, harmless
        assertEquals(List.of(a.id()), repo.list(alice, "journal", 0, 10).stream().map(LogRepository.ItemView::id).toList());
        assertEquals(List.of(b.id()), repo.trash(alice, 0, 10).stream().map(LogRepository.ItemView::id).toList());
        assertEquals("oops", repo.trash(alice, 0, 10).get(0).text()); // content untouched in the Trash

        assertTrue(repo.restore(b.id(), alice));
        assertEquals(2, repo.list(alice, "journal", 0, 10).size());
        assertEquals(0, repo.count(alice, "trash", true));
    }

    @Test
    void playersCannotTouchEachOthersItems() throws Exception {
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "mine", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        assertThrows(LogRepository.NotOwnerException.class,
                () -> repo.edit(it.id(), bob, 1, "hacked", LogRepository.FORMAT_TEXT, bob.id(), "op-x", 2000));
        assertThrows(LogRepository.NotOwnerException.class, () -> repo.hide(it.id(), bob, bob.id(), 2000));
        assertEquals("mine", repo.get(it.id()).orElseThrow().text());
        assertEquals(1, repo.revisions(it.id()).size());
    }

    @Test
    void listIsNewestFirstAndPerTab() throws Exception {
        for (int i = 0; i < 5; i++) {
            repo.create(item(alice, "log", 1000 + i), "entry " + i, LogRepository.FORMAT_TEXT, "server", "op-" + i);
        }
        repo.create(item(alice, "journal", 5000), "page", LogRepository.FORMAT_TEXT, alice.id(), "op-j");
        repo.create(item(bob, "log", 9000), "bob's", LogRepository.FORMAT_TEXT, "server", "op-bob");
        var page = repo.list(alice, "log", 0, 3);
        assertEquals(List.of("entry 4", "entry 3", "entry 2"), page.stream().map(LogRepository.ItemView::text).toList());
        assertEquals(List.of("entry 1", "entry 0"), repo.list(alice, "log", 3, 3).stream().map(LogRepository.ItemView::text).toList());
        assertEquals(5, repo.count(alice, "log", false));
    }

    @Test
    void seenIsTrueOnlyTheFirstTime() throws Exception {
        assertTrue(repo.markSeen(alice.id(), "region", "rum_ridge", 1));
        assertFalse(repo.markSeen(alice.id(), "region", "rum_ridge", 2));
        assertTrue(repo.markSeen(bob.id(), "region", "rum_ridge", 3));
        assertEquals(java.util.Set.of("rum_ridge"), repo.seenKeys(alice.id(), "region"));
    }

    @Test
    void dataSurvivesReopeningTheFile() throws Exception {
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "persist me", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        db.close();
        db = Database.open(dir.resolve("log.db"), Logger.getLogger("test"));
        repo = new LogRepository(db);
        assertEquals("persist me", repo.get(it.id()).orElseThrow().text());
    }

    @Test
    void purgeIsPermanentAndAudited() throws Exception {
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "secret", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        repo.edit(it.id(), alice, 1, "secret 2", LogRepository.FORMAT_TEXT, alice.id(), "op-2", 2000);
        assertTrue(repo.purge(it.id(), "admin-uuid", 3000));
        assertTrue(repo.get(it.id()).isEmpty());
        assertTrue(repo.revisions(it.id()).isEmpty());
        try (var rs = db.connection().createStatement().executeQuery("SELECT admin, item_id FROM purge_audit")) {
            assertTrue(rs.next());
            assertEquals("admin-uuid", rs.getString(1));
            assertEquals(it.id(), rs.getString(2));
        }
        assertFalse(repo.purge(it.id(), "admin-uuid", 4000));
    }

    @Test
    void searchFindsTextTitlesAndDatesButNotTheTrash() throws Exception {
        NewItem a = item(alice, "journal", 1000);
        NewItem b = new NewItem(UUID.randomUUID().toString(), alice, "places", "first-visit", 2000, null, "Year 466",
                null, null, null, null, "rum_ridge", "{\"title\":\"Rum Ridge\"}");
        NewItem c = item(alice, "log", 3000);
        repo.create(a, "The third BARREL is under the pier.", LogRepository.FORMAT_TEXT, alice.id(), "s1");
        repo.create(b, "First visit.", LogRepository.FORMAT_TEXT, "server", "s2");
        repo.create(c, "100% sure it was the cook_", LogRepository.FORMAT_TEXT, "server", "s3");
        repo.create(item(bob, "journal", 4000), "bob's barrel", LogRepository.FORMAT_TEXT, bob.id(), "s4");

        assertEquals(List.of(a.id()), repo.search(alice, "barrel", 10).stream().map(LogRepository.ItemView::id).toList());
        assertEquals(List.of(b.id()), repo.search(alice, "rum ridge", 10).stream().map(LogRepository.ItemView::id).toList());
        assertEquals(1, repo.search(alice, "100%", 10).size(), "% is matched literally");
        assertEquals(1, repo.search(alice, "cook_", 10).size(), "_ is matched literally");
        repo.hide(a.id(), alice, alice.id(), 5000);
        assertTrue(repo.search(alice, "barrel", 10).isEmpty());
    }

    @Test
    void statsCountEverythingIncludingTrash() throws Exception {
        NewItem it = item(alice, "journal", 1000);
        repo.create(it, "12345", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
        repo.edit(it.id(), alice, 1, "1234567890", LogRepository.FORMAT_TEXT, alice.id(), "op-2", 2000);
        repo.hide(it.id(), alice, alice.id(), 3000);
        var s = repo.stats(alice);
        assertEquals(1, s.items());
        assertEquals(1, s.hidden());
        assertEquals(2, s.revisions());
        assertEquals(15, s.bytes());
    }

    @Test
    void moveIsAuditedAndKeepsTheItem() throws Exception {
        NewItem a = item(alice, "quotes", 1000);
        repo.create(a, "Heard it", LogRepository.FORMAT_TEXT, "alice", "op-m1");
        assertTrue(repo.move(a.id(), alice, "u-sayings", "alice", 2000));
        assertFalse(repo.move(a.id(), alice, "u-sayings", "alice", 2001), "already there");
        assertEquals("u-sayings", repo.get(a.id()).orElseThrow().tab());
        assertEquals(1, repo.moves(a.id()).size());
        assertArrayEquals(new String[] {"quotes", "u-sayings"}, repo.moves(a.id()).get(0));
        assertThrows(LogRepository.NotOwnerException.class, () -> repo.move(a.id(), bob, "log", "bob", 3000));
    }

    @Test
    void deletingATabMovesOrBinsEverythingNeverDrops() throws Exception {
        NewItem a = item(alice, "quotes", 1000), b = item(alice, "quotes", 1001), c = item(alice, "quotes", 1002);
        repo.create(a, "one", LogRepository.FORMAT_TEXT, "alice", "op-d1");
        repo.create(b, "two", LogRepository.FORMAT_TEXT, "alice", "op-d2");
        repo.create(c, "three", LogRepository.FORMAT_TEXT, "alice", "op-d3");
        repo.hide(c.id(), alice, "alice", 1500);
        assertEquals(3, repo.moveAll(alice, "quotes", "journal", "alice", 2000), "hidden pages move too");
        assertEquals(2, repo.count(alice, "journal", false));
        assertEquals(0, repo.count(alice, "quotes", false));
        assertEquals(2, repo.moveAll(alice, "journal", null, "alice", 3000), "null means bin the visible ones");
        assertEquals(0, repo.count(alice, "journal", false));
        assertEquals(3, repo.trash(alice, 0, 10).size());
    }
}
