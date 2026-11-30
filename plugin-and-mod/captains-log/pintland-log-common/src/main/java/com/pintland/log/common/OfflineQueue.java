package com.pintland.log.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The client's journal of changes not yet confirmed by the server.
 *
 * <p>Rules that keep "players never lose anything" true:
 * <ol>
 *   <li>An op is written and fsynced to disk <b>before</b> it is sent.</li>
 *   <li>An op leaves the queue only when the server acks it with {@code ok=true}.</li>
 *   <li>A rejected op (over a limit, say) stays in the queue, marked with the reason.</li>
 *   <li>A damaged line (crash mid-write) is skipped, never fatal, and never takes other lines with it.</li>
 * </ol>
 *
 * File format: one JSON object per line, {@code {"t":"op","op":{...}}}, {@code {"t":"ack","id":"..."}}
 * or {@code {"t":"rej","id":"...","why":"..."}}.
 */
public final class OfflineQueue {

    private final Path file;
    private final LinkedHashMap<String, Messages.Op> pending = new LinkedHashMap<>();
    private final Map<String, String> rejected = new LinkedHashMap<>();
    private int damagedLines;

    private OfflineQueue(Path file) {
        this.file = file;
    }

    /** Open (or create) the queue at {@code file} and load whatever is still pending. */
    public static OfflineQueue open(Path file) throws IOException {
        OfflineQueue q = new OfflineQueue(file);
        Files.createDirectories(file.toAbsolutePath().getParent());
        if (Files.exists(file)) {
            byte[] raw = Files.readAllBytes(file);
            for (String line : new String(raw, StandardCharsets.UTF_8).split("\n", -1)) {
                q.replay(line);
            }
            // A crash mid-write leaves a last line with no newline. Terminate it now, otherwise
            // the next op would be glued onto the broken line and become unreadable too.
            if (raw.length > 0 && raw[raw.length - 1] != '\n') {
                try (FileChannel ch = FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                    ch.write(ByteBuffer.wrap(new byte[] {'\n'}));
                    ch.force(true);
                }
            }
        }
        return q;
    }

    private void replay(String line) {
        if (line.isBlank()) {
            return;
        }
        try {
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            switch (o.get("t").getAsString()) {
                case "op" -> {
                    Messages.Op op = Json.GSON.fromJson(o.get("op"), Messages.Op.class);
                    if (op != null && op.opId() != null) {
                        pending.put(op.opId(), op);
                    }
                }
                case "ack" -> {
                    String id = o.get("id").getAsString();
                    pending.remove(id);
                    rejected.remove(id);
                }
                case "rej" -> rejected.put(o.get("id").getAsString(), o.get("why").getAsString());
                default -> damagedLines++;
            }
        } catch (RuntimeException e) {
            damagedLines++; // e.g. half-written last line after a crash
        }
    }

    /** Durably record a new op. Returns once it is on disk. */
    public synchronized void append(Messages.Op op) throws IOException {
        if (op.opId() == null || op.opId().isBlank()) {
            throw new IllegalArgumentException("op needs an opId");
        }
        JsonObject line = new JsonObject();
        line.addProperty("t", "op");
        line.add("op", Json.GSON.toJsonTree(op));
        write(line);
        pending.put(op.opId(), op);
    }

    /** The server stored it. Only now may it leave the queue. */
    public synchronized void ack(String opId) throws IOException {
        if (!pending.containsKey(opId)) {
            return;
        }
        JsonObject line = new JsonObject();
        line.addProperty("t", "ack");
        line.addProperty("id", opId);
        write(line);
        pending.remove(opId);
        rejected.remove(opId);
    }

    /** The server refused it (for example a size limit). It stays queued, with the reason. */
    public synchronized void reject(String opId, String reason) throws IOException {
        if (!pending.containsKey(opId)) {
            return;
        }
        JsonObject line = new JsonObject();
        line.addProperty("t", "rej");
        line.addProperty("id", opId);
        line.addProperty("why", reason == null ? "rejected" : reason);
        write(line);
        rejected.put(opId, reason == null ? "rejected" : reason);
    }

    /** Ops still waiting for an ack, oldest first. */
    public synchronized List<Messages.Op> pending() {
        return new ArrayList<>(pending.values());
    }

    public synchronized Map<String, String> rejected() {
        return new LinkedHashMap<>(rejected);
    }

    public synchronized int size() {
        return pending.size();
    }

    /** Lines that could not be read when the file was opened. */
    public int damagedLines() {
        return damagedLines;
    }

    /**
     * Rewrite the file with only the pending ops. Written to a temp file, fsynced, then moved
     * over the old one, so a crash during compaction leaves either the old or the new file intact.
     */
    public synchronized void compact() throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        StringBuilder sb = new StringBuilder();
        for (Messages.Op op : pending.values()) {
            JsonObject line = new JsonObject();
            line.addProperty("t", "op");
            line.add("op", Json.GSON.toJsonTree(op));
            sb.append(line).append('\n');
            String why = rejected.get(op.opId());
            if (why != null) {
                JsonObject rej = new JsonObject();
                rej.addProperty("t", "rej");
                rej.addProperty("id", op.opId());
                rej.addProperty("why", why);
                sb.append(rej).append('\n');
            }
        }
        try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ch.write(ByteBuffer.wrap(sb.toString().getBytes(StandardCharsets.UTF_8)));
            ch.force(true);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void write(JsonObject line) throws IOException {
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.APPEND)) {
            ByteBuffer buf = ByteBuffer.wrap(bytes);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            ch.force(true);
        }
    }
}
