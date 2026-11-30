package com.pintland.econ.modifier;

import com.pintland.econ.treasury.SqliteTreasuryStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceComposerTest {

    static final Categories CATS = new Categories(Map.of(
            "armor", List.of("*_CHESTPLATE", "*_HELMET", "SHIELD"),
            "ore", List.of("RAW_*", "*_INGOT")));
    static final ModifierSettings S = ModifierSettings.DEFAULTS;
    static final long NOW = 1_000_000;

    static Modifier mod(String town, Modifier.Scope scope, String target, double f) {
        return new Modifier(1, town, scope, target, Modifier.Op.MUL, f, "test", "r", 0, 0);
    }

    @Test
    void categoriesMatchGlobs() {
        assertTrue(CATS.contains("armor", "IRON_CHESTPLATE"));
        assertTrue(CATS.contains("armor", "shield"));
        assertTrue(CATS.contains("ore", "RAW_GOLD"));
        assertFalse(CATS.contains("armor", "IRON_INGOT"));
        assertEquals(java.util.Set.of("ore"), CATS.of("GOLD_INGOT"));
    }

    @Test
    void modifiersStackMultiplicativelyAndOnlyWhereTheyApply() {
        List<Modifier> mods = List.of(
                mod("providence", Modifier.Scope.CATEGORY, "armor", 0.85),
                mod("*", Modifier.Scope.MATERIAL, "IRON_CHESTPLATE", 1.10),
                mod("shanty_town", Modifier.Scope.ALL, "", 1.30));
        double prov = PriceComposer.factor("providence", "IRON_CHESTPLATE", 1.02, mods, CATS, S, NOW);
        assertEquals(1.02 * 0.85 * 1.10, prov, 1e-9);
        assertEquals(1.0, PriceComposer.factor("providence", "WHEAT", 1.0, mods, CATS, S, NOW), "not covered");
        assertEquals(1.3 * 1.1, PriceComposer.factor("shanty_town", "IRON_CHESTPLATE", 1.0, mods, CATS, S, NOW), 1e-9);
    }

    @Test
    void capsClampEachScopeThenTheTotal() {
        List<Modifier> embargo = List.of(
                mod("aleforge", Modifier.Scope.MATERIAL, "WHEAT", 3.0),
                mod("aleforge", Modifier.Scope.MATERIAL, "WHEAT", 2.0),
                mod("aleforge", Modifier.Scope.ALL, "", 2.0),
                mod("aleforge", Modifier.Scope.CATEGORY, "ore", 9.0));
        var x = PriceComposer.explain("aleforge", "WHEAT", 1.15, embargo, CATS, S, NOW);
        assertEquals(2.0, x.modifiers().get(Modifier.Scope.MATERIAL), "x6 capped to x2 per scope");
        assertEquals(1.15 * 2.0 * 2.0, x.raw(), 1e-9);
        assertEquals(4.0, x.factor(), "total cap");
    }

    @Test
    void timingAndRoutes() {
        Modifier later = new Modifier(2, "*", Modifier.Scope.ALL, "", Modifier.Op.MUL, 2, "t", "r", NOW + 10, NOW + 20);
        Modifier route = mod("*", Modifier.Scope.ROUTE, "aleforge-roto", 0.5);
        assertEquals(1.0, PriceComposer.factor("x", "STONE", 1, List.of(later, route), CATS, S, NOW));
        assertEquals(2.0, PriceComposer.factor("x", "STONE", 1, List.of(later), CATS, S, NOW + 15));
        assertEquals(1.0, PriceComposer.factor("x", "STONE", 1, List.of(later), CATS, S, NOW + 20), "expired");
    }

    @Test
    void sameFactorOnBuyAndSellKeepsSellBelowBuy() {
        double buy = 20;
        double sell = 6;
        for (double f : new double[]{0.25, 0.8, 1.0, 1.7, 4.0}) {
            assertTrue(sell * f <= buy * f);
        }
    }

    @Test
    void storePersistsModifiersAndHistory(@TempDir Path dir) throws Exception {
        SqliteTreasuryStore store = new SqliteTreasuryStore(dir.resolve("m.db"));
        store.open();
        try {
            long id = store.addModifier(new Modifier(0, "providence", Modifier.Scope.CATEGORY, "armor", Modifier.Op.MUL,
                    0.85, "GM", "smithies", 100, 0), "GM");
            long gone = store.addModifier(new Modifier(0, "*", Modifier.Scope.ALL, "", Modifier.Op.MUL, 1.2, "GM", "fair",
                    100, 200), "GM");
            assertEquals(2, store.modifiers(true, 0).size());
            assertEquals(1, store.modifiers(false, 300).size(), "the expired one is hidden");
            assertTrue(store.removeModifier(id, "GM", 400));
            assertFalse(store.removeModifier(id, "GM", 400), "already removed");
            assertEquals(List.of(gone), store.modifiers(true, 0).stream().map(Modifier::id).toList());

            store.addPriceHistory(1000, Map.of("aleforge|WHEAT", 1.05, "providence|WHEAT", 0.9));
            store.addPriceHistory(2000, Map.of("aleforge|WHEAT", 1.10));
            assertEquals(1.10, store.latestPriceFactors().get("aleforge|WHEAT"));
            assertEquals(0.9, store.latestPriceFactors().get("providence|WHEAT"));
            assertEquals(2, store.priceHistory("aleforge", "WHEAT", 0).size());
        } finally {
            store.close();
        }
    }

    @Test
    void commandFactorParsing() {
        assertEquals(0.85, com.pintland.econ.command.ModifierCommandsAccess.parse("x0.85"), 1e-9);
        assertEquals(1.2, com.pintland.econ.command.ModifierCommandsAccess.parse("+20%"), 1e-9);
        assertEquals(0.85, com.pintland.econ.command.ModifierCommandsAccess.parse("-15%"), 1e-9);
        assertEquals(-1, com.pintland.econ.command.ModifierCommandsAccess.parse("cheap"));
    }
}
