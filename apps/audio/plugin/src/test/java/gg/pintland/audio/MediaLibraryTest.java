package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The drop-in workflow: folder name is the region id, and a file becomes
 * playable only once it has stopped changing.
 */
class MediaLibraryTest {

    /** Write a file and scan twice, so it passes the settle check. */
    private static MediaLibrary.Snapshot settled(MediaLibrary lib) throws IOException {
        lib.scan();
        return lib.scan();
    }

    private static void write(Path p, String content) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    @Test
    @DisplayName("the folder name IS the region id -- no registration step")
    void indexesByFolderName(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/one.mp3"), "xxxx");
        write(dir.resolve("deepmine/two.ogg"), "yyyy");
        MediaLibrary lib = new MediaLibrary(dir);
        MediaLibrary.Snapshot s = settled(lib);

        assertEquals(1, s.forRegion("barbastion").size());
        assertEquals(1, s.forRegion("deepmine").size());
        assertEquals("barbastion/one.mp3", s.forRegion("barbastion").get(0).path());
    }

    @Test
    @DisplayName("region lookup is case-insensitive; WorldGuard ids are lowercase but folders may not be")
    void regionLookupIsCaseInsensitive(@TempDir Path dir) throws IOException {
        write(dir.resolve("Barbastion/one.mp3"), "xxxx");
        MediaLibrary.Snapshot s = settled(new MediaLibrary(dir));
        assertEquals(1, s.forRegion("barbastion").size());
        assertEquals(1, s.forRegion("BARBASTION").size());
    }

    @Test
    void flattensSubfolders(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/kevin-macleod/long-watch.mp3"), "xxxx");
        MediaLibrary.Snapshot s = settled(new MediaLibrary(dir));
        assertEquals(1, s.forRegion("barbastion").size());
        assertEquals("barbastion/kevin-macleod/long-watch.mp3",
            s.forRegion("barbastion").get(0).path());
    }

    @Test
    @DisplayName("a file whose size changed since the last scan is never served")
    void refusesAFileStillBeingWritten(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("barbastion/growing.mp3");
        write(f, "xx");
        MediaLibrary lib = new MediaLibrary(dir);

        MediaLibrary.Snapshot first = lib.scan();
        assertTrue(first.forRegion("barbastion").isEmpty(), "never on first sight");
        assertTrue(first.pending(), "caller must know to scan again");

        Files.writeString(f, "xxxxxxxxxx");   // still copying
        MediaLibrary.Snapshot second = lib.scan();
        assertTrue(second.forRegion("barbastion").isEmpty(), "size changed, so still not settled");

        MediaLibrary.Snapshot third = lib.scan();   // unchanged now
        assertEquals(1, third.forRegion("barbastion").size());
        assertFalse(third.pending());
    }

    @Test
    void rejectsUndecodableAndTemporaryFiles(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/theme.wma"), "xxxx");
        write(dir.resolve("barbastion/notes.txt"), "xxxx");
        write(dir.resolve("barbastion/.~lock.mp3"), "xxxx");
        write(dir.resolve("barbastion/half.mp3.part"), "xxxx");
        write(dir.resolve("barbastion/good.mp3"), "xxxx");

        MediaLibrary.Snapshot s = settled(new MediaLibrary(dir));
        assertEquals(1, s.forRegion("barbastion").size());

        List<String> reasons = s.rejects().stream().map(MediaLibrary.Reject::reason).toList();
        assertTrue(reasons.stream().anyMatch(r -> r.contains("unsupported format .wma")));
        assertTrue(reasons.stream().anyMatch(r -> r.contains("temporary file")));
        // Every rejection must be explainable without reading the source.
        assertTrue(s.rejects().stream().allMatch(r -> !r.reason().isBlank()));
    }

    @Test
    void rejectsEmptyFiles(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/zero.mp3"), "");
        MediaLibrary.Snapshot s = settled(new MediaLibrary(dir));
        assertTrue(s.forRegion("barbastion").isEmpty());
        assertTrue(s.rejects().stream().anyMatch(r -> r.reason().equals("empty file")));
    }

    @Test
    @DisplayName("an empty folder is a silent region, not a missing one")
    void anEmptyFolderIsIndexedAsSilent(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("deepmine"));
        MediaLibrary.Snapshot s = settled(new MediaLibrary(dir));
        assertTrue(s.tracks().containsKey("deepmine"));
        assertTrue(s.forRegion("deepmine").isEmpty());
    }

    @Test
    void readsCreditsAndExcludesItFromTracks(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/one.mp3"), "xxxx");
        write(dir.resolve("barbastion/CREDITS.md"), "Kevin MacLeod - CC-BY 4.0");
        MediaLibrary.Snapshot s = settled(new MediaLibrary(dir));

        assertEquals(1, s.forRegion("barbastion").size());
        assertEquals("Kevin MacLeod - CC-BY 4.0", s.creditsFor("barbastion"));
        assertNull(s.creditsFor("deepmine"));
    }

    @Test
    void etagChangesWhenTheFileChanges(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("barbastion/one.mp3");
        write(f, "xxxx");
        MediaLibrary lib = new MediaLibrary(dir);
        String before = settled(lib).forRegion("barbastion").get(0).etag();

        Files.writeString(f, "yyyyyyyy");
        lib.scan();
        String after = lib.scan().forRegion("barbastion").get(0).etag();
        assertNotNull(after);
        assertTrue(!before.equals(after), "the client cache keys on this");
    }

    // ---- path traversal -----------------------------------------------------

    @Test
    @DisplayName("resolve() refuses anything outside the library root")
    void refusesTraversal(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/one.mp3"), "xxxx");
        Files.writeString(dir.getParent().resolve("secret.yml"), "nope");
        MediaLibrary lib = new MediaLibrary(dir);
        settled(lib);

        assertNotNull(lib.resolve("barbastion/one.mp3"));
        assertNull(lib.resolve("../secret.yml"));
        assertNull(lib.resolve("barbastion/../../secret.yml"));
        assertNull(lib.resolve("/etc/passwd"));
        assertNull(lib.resolve("\\windows\\system32"));
        assertNull(lib.resolve(""));
        assertNull(lib.resolve(null));
        assertNull(lib.resolve("barbastion/missing.mp3"));
    }

    @Test
    @DisplayName("a sibling directory sharing the root's prefix must not resolve")
    void refusesSiblingPrefixEscape(@TempDir Path parent) throws IOException {
        Path root = parent.resolve("music");
        Path evil = parent.resolve("music-evil");
        write(root.resolve("barbastion/one.mp3"), "xxxx");
        write(evil.resolve("stolen.mp3"), "xxxx");

        MediaLibrary lib = new MediaLibrary(root);
        settled(lib);
        assertNull(lib.resolve("../music-evil/stolen.mp3"));
    }

    // ---- diffing ------------------------------------------------------------

    @Test
    void diffFindsOnlyChangedRegions(@TempDir Path dir) throws IOException {
        write(dir.resolve("barbastion/one.mp3"), "xxxx");
        write(dir.resolve("deepmine/two.mp3"), "yyyy");
        MediaLibrary lib = new MediaLibrary(dir);
        var before = settled(lib).tracks();

        write(dir.resolve("barbastion/three.mp3"), "zzzz");
        lib.scan();
        var after = lib.scan().tracks();

        var changed = MediaWatcher.diff(before, after);
        assertEquals(1, changed.size());
        assertTrue(changed.contains("barbastion"));
    }
}
