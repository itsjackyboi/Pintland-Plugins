package com.pintland.titles.common;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class EnvelopeTest {

    @Test
    void helloRoundTrips() throws Exception {
        Messages.Hello hello = new Messages.Hello(Protocol.VERSION, "0.2.0", Protocol.clientCapabilities());
        Envelope got = Envelope.decode(Envelope.json(Protocol.HELLO, hello).encode());
        assertEquals(Protocol.HELLO, got.type());
        assertEquals(hello, got.read(Messages.Hello.class));
    }

    @Test
    void bigShowIsDeflatedAndSurvives() throws Exception {
        List<Messages.Layer> layers = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            layers.add(new Messages.Layer("line", "0123456789abcdef0123456789abcdef0123456" + (i % 10), 10, 20 + i, 300, 18));
        }
        Messages.Show show = new Messages.Show("aleforge", "first", 640, 360, new Messages.Rect(150, 60, 340, 140), layers, "ink",
                new Messages.Stagger(600, 1100, 450, 650, 800, 220, 600), 0, 4500, 800,
                List.of(new Messages.Sound("minecraft:item.book.page_turn", 0.8f, 0.8f, 0)));
        Envelope sent = Envelope.json(Protocol.SHOW, show);
        assertEquals(Envelope.FLAG_DEFLATED, sent.flags());
        assertEquals(show, Envelope.decode(sent.encode()).read(Messages.Show.class));
    }

    /** A newer server may add fields; an older mod must still read what it knows. */
    @Test
    void unknownFieldsAreIgnoredAndMissingOnesAreEmpty() throws Exception {
        String json = "{\"place\":\"fenwick\",\"kind\":\"first\",\"sparkles\":true}";
        Envelope e = new Envelope(Protocol.VERSION + 3, Protocol.SHOW, 0, json.getBytes(StandardCharsets.UTF_8));
        Messages.Show show = Envelope.decode(e.encode()).read(Messages.Show.class);
        assertEquals("fenwick", show.place());
        assertNull(show.layers());
        assertEquals(0, show.holdMs());
    }

    @Test
    void garbageIsRejectedNotCrashed() {
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[0]));
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[] {1, 100, 'x'}));
    }

    @Test
    void chunkedImageReassemblesInAnyOrder() throws Exception {
        byte[] png = new byte[700_000];
        new Random(7).nextBytes(png);
        List<byte[]> parts = Chunks.encode(png, Protocol.CHUNK_S2C_BYTES);
        assertEquals(3, parts.size());
        Chunks.Chunk first = Chunks.decode(parts.get(2));
        Chunks.Assembler a = new Chunks.Assembler(first.sha1(), first.total());
        assertTrue(!a.add(first));
        a.add(Chunks.decode(parts.get(0)));
        assertTrue(a.add(Chunks.decode(parts.get(1))));
        assertArrayEquals(png, a.result());
        assertEquals(Chunks.sha1Hex(png), a.sha1());
    }
}
