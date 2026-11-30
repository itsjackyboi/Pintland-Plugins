package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TokenStoreTest {

    @Test
    void mintsAndPersistsATokenPerPlayer(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("tokens.yml");
        TokenStore a = new TokenStore(file);
        a.load();

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        String t1 = a.tokenFor(p1);
        String t2 = a.tokenFor(p2);
        assertNotEquals(t1, t2);

        TokenStore b = new TokenStore(file);
        b.load();
        assertEquals(p1, b.lookup(t1));
        assertEquals(p2, b.lookup(t2));
        assertEquals(2, b.size());
    }

    @Test
    @DisplayName("asking twice returns the same token, so /pa code cannot evict your own app")
    void tokenForIsStable() throws IOException {
        TokenStore s = new TokenStore(Files.createTempDirectory("t").resolve("tokens.yml"));
        s.load();
        UUID p = UUID.randomUUID();
        assertEquals(s.tokenFor(p), s.tokenFor(p));
    }

    @Test
    void reissueInvalidatesTheOldToken() throws IOException {
        TokenStore s = new TokenStore(Files.createTempDirectory("t").resolve("tokens.yml"));
        s.load();
        UUID p = UUID.randomUUID();
        String old = s.tokenFor(p);
        String fresh = s.reissue(p);

        assertNotEquals(old, fresh);
        assertNull(s.lookup(old));
        assertEquals(p, s.lookup(fresh));
    }

    @Test
    void revokeRemovesBothDirections() throws IOException {
        TokenStore s = new TokenStore(Files.createTempDirectory("t").resolve("tokens.yml"));
        s.load();
        UUID p = UUID.randomUUID();
        String t = s.tokenFor(p);

        assertTrue(s.revoke(p));
        assertNull(s.lookup(t));
        assertEquals(0, s.size());
        assertFalse(s.revoke(p), "revoking twice is not an error");
    }

    @Test
    void unknownTokensResolveToNothing() throws IOException {
        TokenStore s = new TokenStore(Files.createTempDirectory("t").resolve("tokens.yml"));
        s.load();
        assertNull(s.lookup(null));
        assertNull(s.lookup(""));
        assertNull(s.lookup("not-a-real-token"));
    }

    @Test
    void loadingAMissingFileIsFine(@TempDir Path dir) throws IOException {
        TokenStore s = new TokenStore(dir.resolve("nope.yml"));
        s.load();
        assertEquals(0, s.size());
    }

    @Test
    @DisplayName("one mangled line loses one pairing, not the whole file")
    void survivesAHandEditedFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("tokens.yml");
        UUID good = UUID.randomUUID();
        Files.writeString(file, String.join("\n",
            "# comment",
            "",
            "not-a-uuid: \"whatever\"",
            "garbage-line-without-a-colon",
            good + ": \"realtoken\""));

        TokenStore s = new TokenStore(file);
        s.load();
        assertEquals(1, s.size());
        assertEquals(good, s.lookup("realtoken"));
    }

    @Test
    @DisplayName("no temp file is left behind, and tokens survive a rewrite")
    void writesAtomically(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("tokens.yml");
        TokenStore s = new TokenStore(file);
        s.load();
        for (int i = 0; i < 5; i++) s.tokenFor(UUID.randomUUID());

        try (var list = Files.list(dir)) {
            assertEquals(1, list.count(), "a .tmp left behind means the rename didn't happen");
        }
        assertTrue(Files.readString(file).contains(":"));
    }

    @Test
    void mintedTokensAreLongAndUrlSafe() {
        String t = TokenStore.mint();
        assertTrue(t.length() >= 40, "256 bits of entropy, base64url");
        assertTrue(t.matches("[A-Za-z0-9_-]+"),
            "must survive being placed in a URL query and a pairing code");
    }
}
