package com.pintland.regiontool.common.net;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Shape;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EnvelopeTest {

    private static <T> T trip(String type, Object body, Class<T> cls) throws ProtocolException {
        byte[] wire = Envelope.json(type, body).encode();
        Envelope back = Envelope.decode(wire);
        assertEquals(type, back.type());
        assertEquals(Protocol.VERSION, back.protocol());
        return back.read(cls);
    }

    @Test
    void helloAndWelcomeSurvive() throws Exception {
        assertEquals(new Messages.Hello(1, "0.1.0"), trip(Protocol.HELLO, new Messages.Hello(1, "0.1.0"), Messages.Hello.class));
        Messages.Welcome w = new Messages.Welcome(1, 1, true, "world", -64, 319);
        assertEquals(w, trip(Protocol.WELCOME, w, Messages.Welcome.class));
    }

    @Test
    void polygonSelectionSurvives() throws Exception {
        Shape poly = Shape.polygon(List.of(new Col(0, 0), new Col(10, 0), new Col(10, 7), new Col(-3, 12)), -64, 319);
        Messages.Selection sel = new Messages.Selection("world", poly, "tool", null);
        Messages.Selection back = trip(Protocol.SELECTION, sel, Messages.Selection.class);
        assertEquals(poly, back.shape());
        assertNull(back.shape().problem());
        assertTrue(back.shape().isPolygon());
    }

    @Test
    void clearedSelectionHasNoShape() throws Exception {
        Messages.Selection back = trip(Protocol.SELECTION, new Messages.Selection("world", null, "worldedit", null), Messages.Selection.class);
        assertNull(back.shape());
    }

    @Test
    void defineWithAndWithoutPrioritySurvives() throws Exception {
        Shape box = Shape.cuboid(5, 70, 5, -5, 60, -5);
        Messages.Define d = new Messages.Define("town_a", "define", 10, "world", box);
        assertEquals(d, trip(Protocol.DEFINE, d, Messages.Define.class));
        Messages.Define none = new Messages.Define("town_a", "redefine", null, "world", box);
        assertNull(trip(Protocol.DEFINE, none, Messages.Define.class).priority());
    }

    @Test
    void bigRegionListIsDeflatedAndSurvives() throws Exception {
        List<Messages.Region> regions = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            List<Col> pts = new ArrayList<>();
            for (int k = 0; k < 12; k++) pts.add(new Col(i * 100 + k * 7, k * k));
            regions.add(new Messages.Region("town_" + i, Shape.polygon(pts, -64, 319), i % 3, null, "auto"));
        }
        Messages.Regions msg = new Messages.Regions("world", 0, 0, 2048, regions);
        Envelope env = Envelope.json(Protocol.REGIONS, msg);
        assertEquals(Envelope.FLAG_DEFLATED, env.flags() & Envelope.FLAG_DEFLATED);
        Messages.Regions back = Envelope.decode(env.encode()).read(Messages.Regions.class);
        assertEquals(msg, back);
    }

    @Test
    void resultWithClashesSurvives() throws Exception {
        Messages.Result r = new Messages.Result("overlap", "town_b", "Overlaps town_a", 0,
                List.of(new Messages.Clash("town_a", 0, 3, -64, 319, List.of(new Col(1, 1), new Col(1, 2), new Col(1, 3)))));
        assertEquals(r, trip(Protocol.RESULT, r, Messages.Result.class));
    }

    @Test
    void unknownFieldsAreIgnored() throws Exception {
        byte[] json = "{\"proto\":1,\"modVersion\":\"9.9\",\"futureThing\":[1,2,3]}".getBytes(StandardCharsets.UTF_8);
        Envelope env = new Envelope(1, Protocol.HELLO, 0, json);
        assertEquals("9.9", Envelope.decode(env.encode()).read(Messages.Hello.class).modVersion());
    }

    @Test
    void garbageIsRejected() {
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[0]));
        assertThrows(ProtocolException.class, () -> Envelope.decode(new byte[] {1, (byte) 200}));
        Envelope notJson = new Envelope(1, Protocol.DEFINE, 0, "{{{".getBytes(StandardCharsets.UTF_8));
        assertThrows(ProtocolException.class, () -> Envelope.decode(notJson.encode()).read(Messages.Define.class));
        Envelope badDeflate = new Envelope(1, Protocol.REGIONS, Envelope.FLAG_DEFLATED, new byte[] {1, 2, 3});
        assertThrows(ProtocolException.class, () -> Envelope.decode(badDeflate.encode()).read(Messages.Regions.class));
    }

    @Test
    void aBigPolygonStillFitsInOneClientMessage() {
        List<Col> pts = new ArrayList<>();
        for (int i = 0; i < Shape.MAX_POINTS; i++) pts.add(new Col(-29_999_000 + i, 29_999_000 - i));
        byte[] wire = Envelope.json(Protocol.DEFINE, new Messages.Define("a_long_region_name_here", "define", 100,
                "world_the_end", Shape.polygon(pts, -64, 319))).encode();
        assertTrue(wire.length < Protocol.MAX_C2S_BYTES, wire.length + " bytes");
    }
}
