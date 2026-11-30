package com.pintland.log.server.db;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.log.server.db.LogRepository.NewItem;
import com.pintland.log.server.db.LogRepository.Owner;
import java.nio.file.Path;
import java.sql.Statement;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 0.4.0 retires the Sketches tab: its pictures move to the Gallery, and every move is recorded. */
class SketchesMigrationTest {

    @TempDir
    Path dir;

    @Test
    void sketchesMoveToTheGalleryWithAuditRows() throws Exception {
        Database db = Database.open(dir.resolve("log.db"), Logger.getLogger("test"));
        try {
            LogRepository repo = new LogRepository(db);
            Owner alice = Owner.player("11111111-1111-1111-1111-111111111111");
            String id = UUID.randomUUID().toString();
            repo.create(new NewItem(id, alice, "sketches", "sketch", 1000, 1L, null, "world", 0.0, 64.0, 0.0, null, null),
                    "", LogRepository.FORMAT_TEXT, alice.id(), "op-1");
            String keep = UUID.randomUUID().toString();
            repo.create(new NewItem(keep, alice, "journal", "journal-page", 1000, 1L, null, "world", 0.0, 64.0, 0.0, null, null),
                    "Ahoy.", LogRepository.FORMAT_TEXT, alice.id(), "op-2");
            try (Statement s = db.connection().createStatement()) {
                s.execute(Schema.V5.get(0)); // audit rows first
                s.execute(Schema.V5.get(1)); // then the move
            }
            assertEquals("photos", repo.get(id).orElseThrow().tab());
            assertEquals("journal", repo.get(keep).orElseThrow().tab(), "other tabs untouched");
            var moves = repo.moves(id);
            assertEquals(1, moves.size());
            assertEquals("sketches", moves.get(0)[0]);
            assertEquals("photos", moves.get(0)[1]);
            assertTrue(repo.moves(keep).isEmpty());
        } finally {
            db.close();
        }
    }
}
