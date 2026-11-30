package com.pintland.log.server.db;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScrapbookRepositoryTest {

    @TempDir
    Path dir;
    Database db;
    LogRepository repo;
    ScrapbookRepository scrap;
    static final String A = "11111111-1111-1111-1111-111111111111", B = "22222222-2222-2222-2222-222222222222";

    @BeforeEach
    void open() throws Exception {
        db = Database.open(dir.resolve("log.db"), Logger.getLogger("t"));
        repo = new LogRepository(db);
        scrap = new ScrapbookRepository(db);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void crewNeedsAnInvitationAndLeavingKeepsTheLog() throws Exception {
        String crew = scrap.createCrew("The Salty Wench", A, 1);
        assertTrue(scrap.isMember(crew, A));
        assertFalse(scrap.join(crew, B, 2), "no invitation, no boarding");
        scrap.invite(crew, B, A, 3);
        assertEquals(1, scrap.invitesOf(B).size());
        assertTrue(scrap.join(crew, B, 4));
        assertEquals(List.of(A, B), scrap.members(crew));
        assertTrue(scrap.invitesOf(B).isEmpty(), "a used invitation no longer shows");

        LogRepository.Owner owner = new LogRepository.Owner("crew", crew);
        var item = new LogRepository.NewItem(UUID.randomUUID().toString(), owner, "crew", "journal-page", 5, null, null,
                null, null, null, null, null, null);
        repo.create(item, "B wrote this", LogRepository.FORMAT_TEXT, B, "op-crew");
        scrap.leave(crew, B, 6);
        assertFalse(scrap.isMember(crew, B));
        assertEquals("B wrote this", repo.get(item.id()).orElseThrow().text(), "what a leaver wrote stays");
    }

    @Test
    void cosmeticsArePrivateUntilPublicOrGranted() throws Exception {
        String id = scrap.saveCosmetic(A, "stamp", "Anchor", new byte[] {1, 2}, "private", 1);
        assertEquals(1, scrap.cosmeticsFor(A).size());
        assertTrue(scrap.cosmeticsFor(B).isEmpty());
        scrap.setCosmeticStatus(id, "pending", A, 2);
        assertTrue(scrap.cosmeticsFor(B).isEmpty(), "pending is not public");
        assertEquals(1, scrap.pendingCosmetics().size());
        scrap.grantCosmetic(id, B, "admin", 3);
        assertTrue(scrap.owns(id, B));
        scrap.setCosmeticStatus(id, "public", "admin", 4);
        assertEquals(1, scrap.cosmeticsFor("33333333-3333-3333-3333-333333333333").size());
    }

    @Test
    void loreEventsRecordPointsStopsAndParticipants() throws Exception {
        scrap.startEvent("owe-block", "A Walk on Owe Block", A, 1);
        scrap.addPoints("owe-block", List.of(new ScrapbookRepository.Point(A, 1, "world", 0, 0),
                new ScrapbookRepository.Point(B, 1, "world", 5, 5), new ScrapbookRepository.Point(A, 2, "world", 10, 0)));
        scrap.addStop("owe-block", new ScrapbookRepository.Stop("Stank Tank", "stop", null, "world", 3, 3, 3));
        assertEquals(java.util.Set.of(A, B), scrap.participants("owe-block"));
        assertEquals(3, scrap.points("owe-block").size());
        assertEquals("Stank Tank", scrap.stops("owe-block").get(0).label());
        assertEquals("A Walk on Owe Block", scrap.eventTitle("owe-block").orElseThrow());
    }

    @Test
    void binaryBodiesAndMetaFlags() throws Exception {
        LogRepository.Owner owner = LogRepository.Owner.player(A);
        var item = new LogRepository.NewItem(UUID.randomUUID().toString(), owner, "journal", "letter", 1, null, null,
                null, null, null, null, null, "{\"from\":\"Mags\",\"opened\":false}");
        repo.create(item, "Meet me at the pier.", LogRepository.FORMAT_TEXT, "mail", "op-l");
        repo.setMetaFlag(item.id(), "opened", true);
        assertTrue(repo.get(item.id()).orElseThrow().meta().contains("\"opened\":true"));
        assertEquals("Meet me at the pier.", repo.get(item.id()).orElseThrow().text(), "text untouched");

        var sketch = new LogRepository.NewItem(UUID.randomUUID().toString(), owner, "sketches", "sketch", 2, null, null,
                null, null, null, null, null, null);
        byte[] bytes = "not text at all".getBytes(StandardCharsets.UTF_8);
        repo.createBytes(sketch, bytes, "sketch-v1", A, "op-s");
        assertNull(repo.get(sketch.id()).orElseThrow().text(), "binary items have no text");
        assertArrayEquals(bytes, repo.body(sketch.id(), 0).orElseThrow().body());
        repo.editBytes(sketch.id(), owner, 1, new byte[] {9}, "sketch-v1", A, "op-s2", 3);
        assertArrayEquals(bytes, repo.body(sketch.id(), 1).orElseThrow().body(), "the old version is kept");
        assertArrayEquals(new byte[] {9}, repo.body(sketch.id(), 0).orElseThrow().body());
    }

    @Test
    void settingsPersist() throws Exception {
        assertTrue(scrap.settings(A).isEmpty());
        scrap.saveSettings(A, "{\"hand\":\"kalam\"}");
        scrap.saveSettings(A, "{\"hand\":\"imfell\"}");
        assertEquals("{\"hand\":\"imfell\"}", scrap.settings(A).orElseThrow());
    }
}
