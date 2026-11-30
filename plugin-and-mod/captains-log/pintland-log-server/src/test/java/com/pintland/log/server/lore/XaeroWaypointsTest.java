package com.pintland.log.server.lore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The share lines must match what Xaero's WaypointSharingHandler parses (9+ colon fields). */
class XaeroWaypointsTest {

    @Test
    void shareLineMatchesXaeroLayout() {
        String line = XaeroWaypoints.share(new XaeroWaypoints.Waypoint("Rum Ridge", "2", 120, -340, "minecraft:overworld", 6));
        assertEquals("xaero-waypoint:Rum Ridge:2:120:~:-340:6:false:0:Internal-overworld-waypoints", line);
        String[] parts = line.substring(line.indexOf(XaeroWaypoints.PREFIX)).split(":");
        assertTrue(parts.length >= 9, "Xaero rejects fewer than 9 parts");
        assertEquals("Internal-overworld-waypoints", parts[9]);
    }

    @Test
    void netherAndEndUseXaeroDirectoryNames() {
        assertEquals("the_nether", XaeroWaypoints.dimension("minecraft:the_nether"));
        assertEquals("the_end", XaeroWaypoints.dimension("minecraft:the_end"));
        assertEquals("overworld", XaeroWaypoints.dimension(null));
    }

    @Test
    void colonsAreEscapedAndAwkwardMarksDropped() {
        assertEquals("Concept V^col^ The Trials", XaeroWaypoints.safeName("Concept V: The Trials"));
        assertEquals("Rum Ridge", XaeroWaypoints.safeName("Rum-Ridge"));
        assertEquals("Sackbeard's", XaeroWaypoints.safeName("Sackbeard's*"));
        assertEquals("Waypoint", XaeroWaypoints.safeName("***"));
        // An escaped name never adds a field.
        String line = XaeroWaypoints.share(new XaeroWaypoints.Waypoint("a:b:c", null, 1, 2, null, 0));
        assertEquals(10, line.split(":").length);
    }

    @Test
    void initialsAreOneOrTwoCharacters() {
        assertEquals("12", XaeroWaypoints.safeInitials("12", "x"));
        assertEquals("R", XaeroWaypoints.safeInitials(null, "rum ridge").substring(0, 1));
        assertEquals("W", XaeroWaypoints.safeInitials("--", "--"));
    }

    @Test
    void colourIsAlwaysAChatColour() {
        String line = XaeroWaypoints.share(new XaeroWaypoints.Waypoint("x", "x", 0, 0, null, 21));
        assertEquals("5", line.split(":")[6]);
    }

    @Test
    void playerListHasStopsInOrderThenTrackThenDeaths() {
        var stops = List.of(new XaeroWaypoints.NamedStop("The Dock", 0, 0, "minecraft:overworld"),
                new XaeroWaypoints.NamedStop("The Cave", 50, 60, "minecraft:overworld"));
        var track = new XaeroWaypoints.Track(1, 2, "minecraft:overworld", 70, 80, "minecraft:overworld");
        var deaths = List.of(new XaeroWaypoints.NamedStop("fell here", 40, 40, "minecraft:overworld"));
        var w = XaeroWaypoints.forPlayer("The Test Voyage", stops, track, deaths, 20);
        assertEquals(5, w.size());
        assertEquals("1", w.get(0).initials());
        assertEquals("The Test Voyage, The Cave", w.get(1).name());
        assertEquals("S", w.get(2).initials());
        assertEquals("E", w.get(3).initials());
        assertEquals("X", w.get(4).initials());
        assertEquals(2, XaeroWaypoints.forPlayer("t", stops, track, deaths, 2).size());
    }
}
