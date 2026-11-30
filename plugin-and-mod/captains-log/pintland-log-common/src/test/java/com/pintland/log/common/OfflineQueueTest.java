package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The sync path: nothing written on the client is lost before the server confirms it. */
class OfflineQueueTest {

    @TempDir
    Path dir;

    private static Messages.Op op(String id, String body) {
        return new Messages.Op(id, "CREATE", "item-" + id, "journal", "journal-page", null, body, 1000L);
    }

    @Test
    void pendingOpsSurviveARestart() throws Exception {
        Path f = dir.resolve("queue.jsonl");
        OfflineQueue q = OfflineQueue.open(f);
        q.append(op("a", "first"));
        q.append(op("b", "second"));

        OfflineQueue reopened = OfflineQueue.open(f); // as if the game crashed and restarted
        List<Messages.Op> pending = reopened.pending();
        assertEquals(List.of("a", "b"), pending.stream().map(Messages.Op::opId).toList());
        assertEquals("second", pending.get(1).body());
    }

    @Test
    void onlyAnAckRemovesAnOp() throws Exception {
        Path f = dir.resolve("queue.jsonl");
        OfflineQueue q = OfflineQueue.open(f);
        q.append(op("a", "x"));
        q.append(op("b", "y"));
        q.ack("a");
        q.ack("never-sent"); // unknown ids are ignored
        assertEquals(List.of("b"), OfflineQueue.open(f).pending().stream().map(Messages.Op::opId).toList());
    }

    @Test
    void rejectedOpsStayQueuedWithTheReason() throws Exception {
        Path f = dir.resolve("queue.jsonl");
        OfflineQueue q = OfflineQueue.open(f);
        q.append(op("big", "too long"));
        q.reject("big", "page limit 20000");
        OfflineQueue re = OfflineQueue.open(f);
        assertEquals(1, re.size());
        assertEquals("page limit 20000", re.rejected().get("big"));
    }

    @Test
    void halfWrittenLastLineDoesNotLoseEarlierOps() throws Exception {
        Path f = dir.resolve("queue.jsonl");
        OfflineQueue q = OfflineQueue.open(f);
        q.append(op("a", "safe"));
        // Simulate power loss in the middle of writing the next line.
        Files.writeString(f, "{\"t\":\"op\",\"op\":{\"opId\":\"b\",\"bo", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        OfflineQueue re = OfflineQueue.open(f);
        assertEquals(List.of("a"), re.pending().stream().map(Messages.Op::opId).toList());
        assertEquals(1, re.damagedLines());
        re.append(op("c", "after crash")); // still writable afterwards
        assertEquals(2, OfflineQueue.open(f).size());
    }

    @Test
    void compactionKeepsEverythingPending() throws Exception {
        Path f = dir.resolve("queue.jsonl");
        OfflineQueue q = OfflineQueue.open(f);
        for (int i = 0; i < 50; i++) {
            q.append(op("op" + i, "text " + i));
        }
        for (int i = 0; i < 50; i += 2) {
            q.ack("op" + i);
        }
        q.reject("op1", "limit");
        long before = Files.size(f);
        q.compact();
        assertTrue(Files.size(f) < before);
        OfflineQueue re = OfflineQueue.open(f);
        assertEquals(25, re.size());
        assertEquals("text 49", re.pending().get(24).body());
        assertEquals("limit", re.rejected().get("op1"));
        assertFalse(Files.exists(f.resolveSibling("queue.jsonl.tmp")));
    }

    @Test
    void opWithoutIdIsRefused() throws Exception {
        OfflineQueue q = OfflineQueue.open(dir.resolve("q.jsonl"));
        assertThrows(IllegalArgumentException.class, () -> q.append(op("", "x")));
        assertEquals(0, q.size());
    }
}
