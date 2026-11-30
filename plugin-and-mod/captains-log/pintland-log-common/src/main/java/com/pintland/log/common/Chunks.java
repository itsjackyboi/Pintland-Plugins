package com.pintland.log.common;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/**
 * Splits large blobs (the asset bundle, exports, sketch uploads) into messages that fit under
 * Minecraft's payload limits, and puts them back together with a SHA-1 check.
 *
 * <p>Chunk body: {@code varint index, varint total, string sha1, bytes data}.
 */
public final class Chunks {
    private Chunks() {}

    public record Chunk(int index, int total, String sha1, byte[] data) {}

    public static List<byte[]> encode(byte[] blob, int chunkSize) {
        String sha1 = sha1Hex(blob);
        int total = Math.max(1, (blob.length + chunkSize - 1) / chunkSize);
        List<byte[]> out = new ArrayList<>(total);
        byte[] hash = sha1.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < total; i++) {
            int from = i * chunkSize;
            int to = Math.min(blob.length, from + chunkSize);
            ByteArrayOutputStream b = new ByteArrayOutputStream(to - from + 64);
            VarInt.write(b, i);
            VarInt.write(b, total);
            VarInt.write(b, hash.length);
            b.writeBytes(hash);
            b.write(blob, from, to - from);
            out.add(b.toByteArray());
        }
        return out;
    }

    public static Chunk decode(byte[] body) throws ProtocolException {
        int[] pos = {0};
        int index = VarInt.read(body, pos);
        int total = VarInt.read(body, pos);
        int hashLen = VarInt.read(body, pos);
        if (total <= 0 || index < 0 || index >= total || hashLen != 40 || pos[0] + hashLen > body.length) {
            throw new ProtocolException("bad chunk header");
        }
        String sha1 = new String(body, pos[0], hashLen, StandardCharsets.US_ASCII);
        pos[0] += hashLen;
        return new Chunk(index, total, sha1, Arrays.copyOfRange(body, pos[0], body.length));
    }

    /** Collects the chunks of one blob. Chunks may arrive in any order; duplicates are harmless. */
    public static final class Assembler {
        private final String sha1;
        private final byte[][] parts;
        private int received;

        public Assembler(String sha1, int total) {
            this.sha1 = sha1;
            this.parts = new byte[total][];
        }

        public String sha1() {
            return sha1;
        }

        /** Returns true once every chunk is in. */
        public boolean add(Chunk c) throws ProtocolException {
            if (!c.sha1().equals(sha1) || c.total() != parts.length) {
                throw new ProtocolException("chunk belongs to a different transfer");
            }
            if (parts[c.index()] == null) {
                parts[c.index()] = c.data();
                received++;
            }
            return received == parts.length;
        }

        public double progress() {
            return parts.length == 0 ? 1 : (double) received / parts.length;
        }

        /** The whole blob, verified against its SHA-1. */
        public byte[] result() throws ProtocolException {
            if (received != parts.length) {
                throw new ProtocolException("transfer incomplete");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (byte[] p : parts) {
                out.writeBytes(p);
            }
            byte[] blob = out.toByteArray();
            if (!sha1Hex(blob).equals(sha1)) {
                throw new ProtocolException("checksum mismatch, transfer corrupted");
            }
            return blob;
        }
    }

    public static String sha1Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JVM ships SHA-1
        }
    }
}
