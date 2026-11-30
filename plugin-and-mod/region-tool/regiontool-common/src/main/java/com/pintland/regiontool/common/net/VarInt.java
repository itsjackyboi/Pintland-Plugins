package com.pintland.regiontool.common.net;

import java.io.ByteArrayOutputStream;

/** Minecraft-style unsigned LEB128 varints, max 5 bytes. */
public final class VarInt {
    private VarInt() {}

    public static void write(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    /** Reads a varint at {@code pos[0]} and advances it. */
    public static int read(byte[] data, int[] pos) throws ProtocolException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            if (pos[0] >= data.length) {
                throw new ProtocolException("truncated varint");
            }
            byte b = data[pos[0]++];
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new ProtocolException("varint too long");
    }
}
