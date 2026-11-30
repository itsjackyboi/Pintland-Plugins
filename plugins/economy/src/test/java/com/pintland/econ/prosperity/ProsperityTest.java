package com.pintland.econ.prosperity;

import com.pintland.econ.prosperity.ProsperitySettings.Band;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterShop;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProsperityTest {

    static final ProsperitySettings S = ProsperitySettings.DEFAULTS;
    static final long HEALTHY = 10_000_00;

    static Band band(String n) {
        return Prosperity.named(n, S);
    }

    @Test
    void indexBlendsTreasuryFlowAndVolume() {
        double rich = Prosperity.index(15_000_00, HEALTHY, 5_000_00, 30_000_00, S);
        double broke = Prosperity.index(0, HEALTHY, -10_000_00, 0, S);
        double flat = Prosperity.index(HEALTHY, HEALTHY, 0, 7 * 1_000_00, S);
        assertTrue(rich > 0.85, "rich, growing, busy: " + rich);
        assertTrue(broke < 0.10, "empty, shrinking, idle: " + broke);
        assertTrue(flat > 0.4 && flat < 0.65, "healthy, flat, half-busy is steady: " + flat);
    }

    @Test
    void bandsDropImmediatelyButClimbWithAMargin() {
        assertEquals("steady", Prosperity.band(0.50, null, S).name());
        assertEquals("poor", Prosperity.band(0.39, band("steady"), S).name(), "down: immediate");
        assertEquals("poor", Prosperity.band(0.42, band("poor"), S).name(), "0.42 < 0.40 + 0.05 margin");
        assertEquals("steady", Prosperity.band(0.46, band("poor"), S).name());
        assertEquals("thriving", Prosperity.band(0.71, band("destitute"), S).name(), "big recoveries jump bands");
        assertEquals("destitute", Prosperity.band(0.0, band("booming"), S).name());
    }

    @Test
    void wobblingDoesNotFlapTheBand() {
        Band b = band("steady");
        int changes = 0;
        for (int i = 0; i < 100; i++) {
            Band n = Prosperity.band(i % 2 == 0 ? 0.399 : 0.43, b, S);
            if (!n.name().equals(b.name())) {
                changes++;
            }
            b = n;
        }
        assertEquals(1, changes, "one drop to poor, then it stays until it clears the margin");
    }

    @Test
    void restockTimersScaleByBand() {
        assertEquals(43_200, Prosperity.seconds("12h"));
        assertEquals(129_600, Prosperity.seconds("1d 12h"));
        assertEquals("1d", Prosperity.scale("12h", 0.5), "poor: twice as long");
        assertEquals("8h", Prosperity.scale("12h", 1.5), "booming: a third shorter");
        assertEquals("2d", Prosperity.scale("12h", 0.25), "floor band: four times as long, never infinite");
        assertEquals("12h", Prosperity.scale("12h", 1.0));
        assertEquals("1m", Prosperity.scale("30s", 1.5), "never below a minute");
        assertEquals("weird", Prosperity.scale("weird", 0.5), "unparseable stays as written");
    }

    @Test
    void writerScalesTimersPicksBandSchedulesAndWritesAntiFarmCaps() throws Exception {
        RosterItem wheat = new RosterItem("wheat", "WHEAT", 4, 1.5, 512, "12h", null, true, 64, "1d", null, List.of(),
                Map.of(), Map.of(), 32, "1d", null, null);
        RosterItem barrel = new RosterItem("barrel", "BARREL", 30, -1, 32, null, "0 0 6 * * ?", null, null, null, null,
                List.of(), Map.of(), Map.of("poor", "0 0 6 ? * MON"), null, null, null, null);
        RosterShop shop = new RosterShop("aleforge", "aleforge_lane", "Lane", "BARREL", List.of(), 6, List.of(wheat, barrel));
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(com.pintland.econ.roster.EsguiShopWriterAccess.render(shop, band("poor")));
        String w = "pages.page1.items.wheat.";
        assertEquals("1d", y.getString(w + "auto-restock-global"));
        assertEquals("2d", y.getString(w + "auto-restock-global-sell"));
        assertEquals(32, y.getInt(w + "sell-limit-player"));
        assertEquals("2d", y.getString(w + "auto-restock-player-sell"));
        assertEquals("0 0 6 ? * MON", y.getString("pages.page1.items.barrel.auto-restock-global-frequency"));

        y.loadFromString(com.pintland.econ.roster.EsguiShopWriterAccess.render(shop, band("booming")));
        assertEquals("8h", y.getString(w + "auto-restock-global"));
        assertEquals("0 0 6 * * ?", y.getString("pages.page1.items.barrel.auto-restock-global-frequency"),
                "no 'booming' entry: default cron");
    }
}
