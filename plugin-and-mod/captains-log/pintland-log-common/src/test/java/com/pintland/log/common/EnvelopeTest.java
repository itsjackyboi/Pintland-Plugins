package com.pintland.log.common;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class EnvelopeTest {

    @Test
    void smallJsonRoundTripsUncompressed() throws Exception {
        Messages.Hello hello = new Messages.Hello(1, "0.2.0", Protocol.CLIENT_CAPABILITIES, "abc", 3);
        Envelope sent = Envelope.json(Protocol.HELLO, hello);
        assertEquals(0, sent.flags());
        Envelope got = Envelope.decode(sent.encode());
        assertEquals(Protocol.HELLO, got.type());
        assertEquals(Protocol.VERSION, got.protocol());
        assertEquals(hello, got.read(Messages.Hello.class));
    }

    @Test
    void largeJsonIsDeflatedAndRestoredExactly() throws Exception {
        String text = "Fell from Rum Ridge. ".repeat(500);
        Messages.Op op = new Messages.Op("op-1", "CREATE", "item-1", "journal", "journal-page", null, text, 42L);
        Envelope sent = Envelope.json(Protocol.OP, op);
        assertEquals(Envelope.FLAG_DEFLATED, sent.flags());
        assertTrue(sent.payload().length < text.length() / 4, "repetitive text should compress well");
        assertEquals(text, Envelope.decode(sent.encode()).read(Messages.Op.class).body());
    }

    @Test
    void unknownFieldsFromANewerServerAreIgnored() throws Exception {
        String json = "{\"opId\":\"x\",\"ok\":true,\"rev\":2,\"someFutureField\":{\"a\":1}}";
        Envelope e = new Envelope(Protocol.VERSION + 5, Protocol.ACK, 0, json.getBytes(StandardCharsets.UTF_8));
        Messages.Ack ack = Envelope.decode(e.encode()).read(Messages.Ack.class);
        assertEquals("x", ack.opId());
        assertTrue(ack.ok());
        assertEquals(2, ack.rev());
        assertNull(ack.error());
    }

    @Test
    void unknownMessageTypeStillDecodes() throws Exception {
        Envelope e = Envelope.binary("route_v9", new byte[] {1, 2, 3});
        Envelope got = Envelope.decode(e.encode());
        assertEquals("route_v9", got.type()); // receivers decide to ignore it; decoding must not fail
    }

    @Test
    void garbageIsRejectedNotCrashed() {
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[0]));
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[] {1, 100, 'a'}));
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 1}));
        Envelope corrupt = new Envelope(1, Protocol.OP, Envelope.FLAG_DEFLATED, new byte[] {9, 9, 9});
        assertThrows(ProtocolException.class, () -> corrupt.read(Messages.Op.class));
        Envelope notJson = new Envelope(1, Protocol.OP, 0, "{not json".getBytes(StandardCharsets.UTF_8));
        assertThrows(ProtocolException.class, () -> notJson.read(Messages.Op.class));
    }

    @Test
    void chunksReassembleInAnyOrderAndVerify() throws Exception {
        byte[] blob = new byte[100_000];
        new java.util.Random(7).nextBytes(blob);
        List<byte[]> parts = Chunks.encode(blob, 30_000);
        assertEquals(4, parts.size());
        Chunks.Chunk first = Chunks.decode(parts.get(0));
        Chunks.Assembler asm = new Chunks.Assembler(first.sha1(), first.total());
        assertFalse(asm.add(Chunks.decode(parts.get(3))));
        assertFalse(asm.add(Chunks.decode(parts.get(1))));
        assertFalse(asm.add(Chunks.decode(parts.get(1)))); // duplicate is harmless
        assertFalse(asm.add(first));
        assertTrue(asm.add(Chunks.decode(parts.get(2))));
        assertArrayEquals(blob, asm.result());
    }

    @Test
    void corruptedChunkFailsChecksum() throws Exception {
        byte[] blob = "parchment".repeat(1000).getBytes(StandardCharsets.UTF_8);
        List<byte[]> parts = Chunks.encode(blob, 4000);
        parts.get(1)[parts.get(1).length - 1] ^= 0x55;
        Chunks.Chunk c0 = Chunks.decode(parts.get(0));
        Chunks.Assembler asm = new Chunks.Assembler(c0.sha1(), c0.total());
        for (byte[] p : parts) {
            asm.add(Chunks.decode(p));
        }
        assertThrows(ProtocolException.class, asm::result);
    }
}
