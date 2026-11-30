package com.pintland.log.server.region;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FirstVisitTrackerTest {

    final FirstVisitTracker t = new FirstVisitTracker(List.of("^__global__$", "^plot_"), Map.of("sackbeards", "Sackbeard's Tavern"));

    @Test
    void newRegionFiresOnceEvenAfterLeavingAndComingBack() {
        t.loadSeen("p", Set.of());
        assertEquals(Set.of("aleforge"), t.update("p", Set.of("aleforge", "__global__")));
        assertEquals(Set.of(), t.update("p", Set.of("aleforge")));   // still inside
        assertEquals(Set.of(), t.update("p", Set.of()));             // left
        assertEquals(Set.of(), t.update("p", Set.of("aleforge")));   // back again: not first any more
    }

    @Test
    void alreadyDiscoveredPlacesDoNotFire() {
        t.loadSeen("p", Set.of("rum_ridge"));
        assertEquals(Set.of(), t.update("p", Set.of("rum_ridge")));
    }

    @Test
    void ignoredRegionsNeverCount() {
        t.loadSeen("p", Set.of());
        assertEquals(Set.of(), t.update("p", Set.of("__global__", "plot_12")));
    }

    @Test
    void loggingInInsideANewRegionStillCountsOnceLoaded() {
        // Moves before the database has answered must not hide the region.
        assertEquals(Set.of(), t.update("p", Set.of("providence")));
        t.loadSeen("p", Set.of());
        assertEquals(Set.of("providence"), t.update("p", Set.of("providence")));
    }

    @Test
    void creativeFlyByDoesNotUseUpTheFirstVisit() {
        t.loadSeen("p", Set.of());
        assertEquals(Set.of(), t.update("p", Set.of("shanty_town"), false)); // flew through in creative
        assertEquals(Set.of(), t.update("p", Set.of(), true));               // left, now in survival
        assertEquals(Set.of("shanty_town"), t.update("p", Set.of("shanty_town"), true)); // real arrival
    }

    @Test
    void switchingToSurvivalInsideANewPlaceCountsAsArriving() {
        t.loadSeen("p", Set.of());
        t.update("p", Set.of("providence"), false); // building there in creative
        t.update("p", Set.of("providence"), false);
        assertEquals(Set.of("providence"), t.update("p", Set.of("providence"), true)); // /gamemode survival
        assertEquals(Set.of(), t.update("p", Set.of("providence"), true));
    }

    @Test
    void creativeAfterAVisitDoesNotFireItAgain() {
        t.loadSeen("p", Set.of());
        assertEquals(Set.of("aleforge"), t.update("p", Set.of("aleforge"), true));
        t.update("p", Set.of("aleforge"), false); // creative wipes the position memory...
        assertEquals(Set.of(), t.update("p", Set.of("aleforge"), true)); // ...but seen still blocks a repeat
    }

    @Test
    void displayNames() {
        assertEquals("Rum Ridge", t.displayName("rum_ridge"));
        assertEquals("Shanty Town", t.displayName("shanty-town"));
        assertEquals("Sackbeard's Tavern", t.displayName("sackbeards"));
    }
}
