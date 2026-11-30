package com.pintland.econ.pricing;

import com.pintland.econ.treasury.EconomyRecords.Flow;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobalDriftTest {

    static final PricingSettings S = new PricingSettings(true, 60, 24, 0.25, 0.15, 0.25, 64);
    static final Map<String, Set<String>> CATALOG = Map.of(
            "aleforge", Set.of("IRON_INGOT"), "providence", Set.of("IRON_INGOT"), "roto_kaiishi", Set.of("IRON_INGOT"));

    static List<Flow> buys(String town, int qty) {
        return List.of(new Flow(0, town + "_shop", town, "IRON_INGOT", qty, 0, "p"));
    }

    @Test
    void aBuyingRunInOneTownNudgesTheOthersButNotItself() {
        var f = GlobalDrift.update(buys("aleforge", 1000), CATALOG, Map.of(), S);
        assertEquals(1.0, f.get("aleforge").get("IRON_INGOT"), "own trades are ESGUI's job (local pricing)");
        double prov = f.get("providence").get("IRON_INGOT");
        assertTrue(prov > 1.0 && prov <= 1.0 + 0.25 * 0.25 + 1e-9, "one update closes a quarter of the gap: " + prov);
        assertEquals(prov, f.get("roto_kaiishi").get("IRON_INGOT"));
    }

    @Test
    void driftIsSlowAndCapped() {
        Map<String, Map<String, Double>> f = Map.of();
        List<Double> path = new ArrayList<>();
        for (int hour = 0; hour < 48; hour++) {
            f = GlobalDrift.update(buys("aleforge", 10_000), CATALOG, f, S);
            path.add(f.get("providence").get("IRON_INGOT"));
        }
        assertTrue(path.get(0) < 1.07, "first hour: small");
        assertTrue(path.get(47) <= 1.15 + 1e-9, "never past max-drift");
        assertTrue(path.get(47) > 1.2 - 0.06, "but it gets close to the spill target (1.25 capped to 1.15)");
    }

    @Test
    void smallVolumesBarelyMovePrices() {
        var f = GlobalDrift.update(buys("aleforge", 3), CATALOG, Map.of(), S);
        assertTrue(f.get("providence").get("IRON_INGOT") < 1.003, "3 items vs min-volume 64");
    }

    @Test
    void sellingGlutsPushPricesDownAndQuietMarketsRelaxBack() {
        Map<String, Map<String, Double>> f = Map.of();
        for (int i = 0; i < 10; i++) {
            f = GlobalDrift.update(buys("roto_kaiishi", -5_000), CATALOG, f, S);
        }
        assertTrue(f.get("aleforge").get("IRON_INGOT") < 0.95);
        for (int i = 0; i < 30; i++) {
            f = GlobalDrift.update(List.of(), CATALOG, f, S);
        }
        assertEquals(1.0, f.get("aleforge").get("IRON_INGOT"), 0.002, "no trading -> back to the roster base");
    }

    @Test
    void changeDetection() {
        Map<String, Map<String, Double>> a = new HashMap<>(Map.of("aleforge", Map.of("IRON_INGOT", 1.0)));
        assertFalse(GlobalDrift.changed(a, Map.of("aleforge", Map.of("IRON_INGOT", 1.004)), 0.005));
        assertTrue(GlobalDrift.changed(a, Map.of("aleforge", Map.of("IRON_INGOT", 1.006)), 0.005));
    }
}
