package com.pintland.econ.roster;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RosterTest {

    private static final Logger LOG = Logger.getAnonymousLogger();
    private static final Set<String> TOWNS = Set.of("aleforge", "providence", "shanty_town", "roto_kaiishi");

    private final RosterLoader loader = new RosterLoader(LOG, TOWNS::contains,
            m -> m.matches("[A-Z_]+") && !m.equals("NOT_A_BLOCK"), Set.of("blocks", "farming"));

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    @Test
    void shippedExampleParses() throws Exception {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/rosters/_example.yml"));
        List<RosterShop> shops = loader.loadFile("_example.yml", y);
        assertEquals(2, shops.size());
        RosterShop lane = shops.get(0);
        assertEquals("aleforge_brewers_lane", lane.section());
        assertEquals(List.of(12), lane.npcs());
        assertEquals(4, lane.items().size());
        RosterItem wheat = lane.items().get(0);
        assertEquals("wheat", wheat.key());
        assertEquals(512, wheat.stock());
        assertEquals("12h", wheat.restock());
        assertTrue(wheat.refillOnSell());
        assertEquals("0 0 6 * * ?", lane.items().get(1).restockSchedule());
        assertEquals("aleforge_finest", lane.items().get(3).key());
        assertEquals("strength", lane.items().get(3).extra().get("potiontypes"));
    }

    @Test
    void badLinesAreSkippedNotFatal() throws Exception {
        List<RosterShop> shops = loader.loadFile("t.yml", yaml("""
                town: providence
                shops:
                  providence_armory:
                    items:
                      - { material: IRON_SWORD, buy: 50, sell: 20 }
                      - { material: NOT_A_BLOCK, buy: 1, sell: 0 }
                      - { material: DIAMOND, buy: 10, sell: 99 }
                      - { material: GOLD_INGOT, buy: -1, sell: -1 }
                      - { material: IRON_SWORD, buy: 70, sell: 25 }
                      - { material: BREAD, buy: 2, sell: 1, restock: "soon" }
                  farming:
                    items:
                      - { material: WHEAT, buy: 1, sell: 0 }
                """));
        assertEquals(1, shops.size(), "reserved vanilla id 'farming' is refused");
        List<RosterItem> items = shops.get(0).items();
        assertEquals(List.of("iron_sword", "iron_sword_2", "bread"), items.stream().map(RosterItem::key).toList());
        assertNull(items.get(2).restock(), "bad duration ignored, item kept");
    }

    @Test
    void unknownTownSkipsFile() throws Exception {
        assertTrue(loader.loadFile("v.yml", yaml("town: vodkonia\nshops: {}")).isEmpty());
    }

    @Test
    void rendersEsguiShopWithStockKeysAndPages() throws Exception {
        List<RosterItem> items = new ArrayList<>();
        for (int i = 0; i < 46; i++) {
            items.add(new RosterItem("item_" + i, "STONE", 1, 0.25, i == 0 ? 64 : null, i == 0 ? "12h" : null,
                    null, i == 0 ? true : null, null, null, null, List.of(), Map.of()));
        }
        RosterShop shop = new RosterShop("aleforge", "aleforge_quarry", "&7Quarry", "STONE", List.of(), 6, items);
        String text = EsguiShopWriter.renderShop(shop);
        assertTrue(text.startsWith("# " + EsguiShopWriter.MARKER));
        YamlConfiguration y = yaml(text);
        assertEquals(6, y.getInt("pages.page1.gui-rows"));
        assertEquals(64, y.getInt("pages.page1.items.item_0.stock-limit-global"));
        assertEquals("12h", y.getString("pages.page1.items.item_0.auto-restock-global"));
        assertTrue(y.getBoolean("pages.page1.items.item_0.refill-stock"));
        assertFalse(y.contains("pages.page1.items.item_1.stock-limit-global"), "unlimited items get no stock keys");
        assertTrue(y.contains("pages.page1.items.item_44"));
        assertTrue(y.contains("pages.page2.items.item_45"), "45 items per 6-row page");

        YamlConfiguration section = yaml(EsguiShopWriter.renderSection(shop, 3, true));
        assertTrue(section.getBoolean("enable"));
        assertTrue(section.getBoolean("hidden"));
        assertEquals("STONE", section.getString("item.material"));
    }

    @Test
    void pushNeverTouchesForeignFilesAndOnlyDisablesVanilla(@TempDir Path esgui) throws Exception {
        Path sections = Files.createDirectories(esgui.resolve("sections"));
        Files.createDirectories(esgui.resolve("shops"));
        Files.writeString(sections.resolve("Blocks.yml"), "enable: true\nslot: 19\n");
        Files.writeString(sections.resolve("aleforge_bazzar.yml"), "enable: true\n# someone's hand-made file\n");

        RosterItem bread = new RosterItem("bread", "BREAD", 2, 1, null, null, null, null, null, null, null, List.of(), Map.of());
        RosterShop lane = new RosterShop("aleforge", "aleforge_lane", "Lane", "BARREL", List.of(12), 6, List.of(bread));
        RosterShop bazzar = new RosterShop("aleforge", "aleforge_bazzar", "Bazzar", "CHEST", List.of(13), 6, List.of(bread));
        EsguiShopWriter writer = new EsguiShopWriter(esgui.toFile(), LOG);

        EsguiShopWriter.Result r = writer.push(List.of(lane, bazzar), true, true,
                Set.of("aleforge_lane", "aleforge_bazzar"), List.of("Blocks", "Farming"));
        assertEquals(1, r.written());
        assertEquals(List.of("aleforge_bazzar"), r.refused());
        assertEquals(1, r.disabledVanilla(), "Farming.yml doesn't exist, so only Blocks");
        assertFalse(YamlConfiguration.loadConfiguration(sections.resolve("Blocks.yml").toFile()).getBoolean("enable"));
        assertTrue(Files.readString(sections.resolve("aleforge_bazzar.yml")).contains("hand-made"));

        // Second push: nothing changed, so ESGUI wouldn't be reloaded.
        assertFalse(writer.push(List.of(lane), true, true, Set.of("aleforge_lane"), List.of("Blocks")).changed());

        // Lane dropped from the rosters: retired (enable: false), file kept.
        EsguiShopWriter.Result retire = writer.push(List.of(), true, true, Set.of(), List.of());
        assertEquals(1, retire.retired());
        File laneFile = sections.resolve("aleforge_lane.yml").toFile();
        assertTrue(laneFile.exists());
        assertFalse(YamlConfiguration.loadConfiguration(laneFile).getBoolean("enable"));
    }
}
