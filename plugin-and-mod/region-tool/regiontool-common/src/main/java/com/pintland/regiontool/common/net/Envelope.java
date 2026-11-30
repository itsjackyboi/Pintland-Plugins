package com.pintland.regiontool.common.net;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Wire format of every message on {@link Protocol#CHANNEL}.
 *
 * <pre>
 *   varint  protocol   sender's protocol version
 *   string  type       varint length + UTF-8
 *   varint  flags      bit 0 = payload is deflated
 *   bytes   payload    the rest of the message (JSON or raw bytes)
 * </pre>
 *
 * Deliberately independent of Minecraft's buffer classes so both sides, and the tests,
 * share exactly one implementation.
 */
public record Envelope(int protocol, String type, int flags, byte[] payload) {

    public static final int FLAG_DEFLATED = 1;
    /** JSON payloads bigger than this are deflated before sending. */
    public static final int DEFLATE_THRESHOLD = 1024;
    private static final int MAX_TYPE_LENGTH = 64;
    private static final int MAX_INFLATED = 16 * 1024 * 1024;

    public Envelope {
        if (type == null || type.isEmpty() || type.length() > MAX_TYPE_LENGTH) {
            throw new IllegalArgumentException("bad message type: " + type);
        }
        payload = payload == null ? new byte[0] : payload;
    }

    /** Build a JSON message, deflating it when it is large. */
    public static Envelope json(String type, Object body) {
        byte[] raw = Json.GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        if (raw.length > DEFLATE_THRESHOLD) {
            return new Envelope(Protocol.VERSION, type, FLAG_DEFLATED, deflate(raw));
        }
        return new Envelope(Protocol.VERSION, type, 0, raw);
    }

    /** Build a raw binary message (used for chunked transfers, never deflated twice). */
    public static Envelope binary(String type, byte[] body) {
        return new Envelope(Protocol.VERSION, type, 0, body);
    }

    /** The payload with any compression removed. */
    public byte[] body() throws ProtocolException {
        if ((flags & FLAG_DEFLATED) == 0) {
            return payload;
        }
        return inflate(payload);
    }

    /** Parse the payload as JSON into {@code type}. Unknown fields are ignored. */
    public <T> T read(Class<T> cls) throws ProtocolException {
        try {
            T value = Json.GSON.fromJson(new String(body(), StandardCharsets.UTF_8), cls);
            if (value == null) {
                throw new ProtocolException("empty " + type + " payload");
            }
            return value;
        } catch (RuntimeException e) {
            throw new ProtocolException("bad " + type + " payload: " + e.getMessage());
        }
    }

    public byte[] encode() {
        byte[] typeBytes = type.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + typeBytes.length + 12);
        VarInt.write(out, protocol);
        VarInt.write(out, typeBytes.length);
        out.writeBytes(typeBytes);
        VarInt.write(out, flags);
        out.writeBytes(payload);
        return out.toByteArray();
    }

    public static Envelope decode(byte[] data) throws ProtocolException {
        if (data == null || data.length == 0) {
            throw new ProtocolException("empty message");
        }
        int[] pos = {0};
        int protocol = VarInt.read(data, pos);
        int typeLength = VarInt.read(data, pos);
        if (typeLength <= 0 || typeLength > MAX_TYPE_LENGTH || pos[0] + typeLength > data.length) {
            throw new ProtocolException("bad type length " + typeLength);
        }
        String type = new String(data, pos[0], typeLength, StandardCharsets.UTF_8);
        pos[0] += typeLength;
        int flags = VarInt.read(data, pos);
        byte[] payload = Arrays.copyOfRange(data, pos[0], data.length);
        return new Envelope(protocol, type, flags, payload);
    }

    static byte[] deflate(byte[] raw) {
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 2 + 16);
            byte[] buf = new byte[8192];
            while (!deflater.finished()) {
                out.write(buf, 0, deflater.deflate(buf));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    static byte[] inflate(byte[] packed) throws ProtocolException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(packed);
            ByteArrayOutputStream out = new ByteArrayOutputStream(packed.length * 3 + 16);
            byte[] buf = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw new ProtocolException("truncated deflate stream");
                }
                out.write(buf, 0, n);
                if (out.size() > MAX_INFLATED) {
                    throw new ProtocolException("payload too large after inflating");
                }
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new ProtocolException("corrupt deflate stream: " + e.getMessage());
        } finally {
            inflater.end();
        }
    }

    @Override
    public String toString() {
        return "Envelope[" + type + ", proto=" + protocol + ", " + payload.length + " bytes]";
    }
}
