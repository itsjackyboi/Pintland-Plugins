package com.pintland.log.client;

import com.google.gson.JsonObject;
import com.pintland.log.client.screen.IdentityScreen;
import com.pintland.log.client.screen.LogBookScreen;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Png;
import com.pintland.log.common.Sketch;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development-only end-to-end check, used by the {@code testClient} Gradle run. Does nothing
 * unless the JVM was started with {@code -Dpintland.log.autopilot=true}, which a normal game
 * never is.
 *
 * <p>Plays through the whole log like a player would: claims a King if needed, chats and saves a
 * quote, presses a flower, records a lore voyage and gets its chart, receives EssentialsX mail,
 * writes a page, saves a sketch, places a sticker, changes a setting, founds a crew, designs a
 * stamp, searches and exports, with screenshots of the results. (The test player must be op.)
 */
final class DevAutopilot {
    private DevAutopilot() {}

    static final boolean ENABLED = Boolean.getBoolean("pintland.log.autopilot");
    /** Instead of the play-through: build daylight scenes and capture them as test pictures for the sketch looks. */
    static final boolean SCENES = Boolean.getBoolean("pintland.log.autopilot.scenes");
    /** Art preview run: screenshots of the book with whatever art the test server's bundle has (label = file prefix). */
    static final String PREVIEW = System.getProperty("pintland.log.autopilot.preview");
    /** With the preview: show Minecraft items as tab icons (the tabs' own "item" setting), then put the old icons back. */
    static final boolean PREVIEW_ITEMS = Boolean.getBoolean("pintland.log.autopilot.items");
    private static com.google.gson.JsonObject savedTabs, savedStyle;
    private static final String CLAIM = System.getProperty("pintland.log.autopilot.claim", "example_captain");
    private static int ticks = -1;
    private static String pageId;
    /** Xaero share lines the server sent us (only seen if Xaero doesn't swallow them first). */
    private static final List<String> shares = new java.util.concurrent.CopyOnWriteArrayList<>();

    static void install() {
        if (!ENABLED) {
            return;
        }
        LogClient.LOG.warn("Captain's Log autopilot is ON (dev test run)");
        ClientTickEvents.END_CLIENT_TICK.register(DevAutopilot::tick);
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            String t = msg.getString();
            int at = t.indexOf("xaero-waypoint:");
            if (at >= 0) {
                shares.add(t.substring(at));
            }
        });
    }

    /** Called when the welcome arrives. */
    static void start() {
        if (ENABLED && ticks < 0) {
            ticks = 0;
        }
    }

    private static void cmd(Minecraft mc, String c) {
        LogClient.LOG.warn("autopilot: /{}", c);
        mc.player.connection.sendCommand(c);
    }

    private static void tick(Minecraft mc) {
        if (ticks < 0 || mc.player == null) {
            return;
        }
        ticks++;
        LogClient lc = LogClient.get();
        if (SCENES) {
            scenes(mc, lc);
            return;
        }
        if (PREVIEW != null) {
            preview(mc, lc);
            return;
        }
        try {
            switch (ticks) {
                case 40 -> {
                    if (lc.identity() != null && !lc.identity().claimed()) {
                        lc.claimIdentity(CLAIM);
                    }
                }
                // The dev client has no Mojang profile keys, so the game refuses to send chat
                // ("Chat disabled in client options"). Quotes are only checked here for the empty
                // list; save a real quote by hand (see TESTING.md).
                case 80 -> lc.requestQuotes();
                case 100 -> {
                    List<Messages.QuoteLine> lines = lc.quoteLines();
                    if (lines != null && !lines.isEmpty()) {
                        lc.saveQuote(lines.get(0).id());
                    }
                }
                case 110 -> cmd(mc, "gamemode survival");
                case 120 -> cmd(mc, "give @s poppy");
                case 140 -> cmd(mc, "log press");
                case 160 -> cmd(mc, "log event start voyage-test The Test Voyage players " + mc.player.getName().getString());
                case 200 -> cmd(mc, "tp @s ~40 ~ ~25"); // sampled every 5 s, so hold each spot ~7 s
                case 340 -> cmd(mc, "tp @s ~30 ~ ~-35");
                case 480 -> cmd(mc, "tp @s ~-20 ~ ~40");
                case 300 -> cmd(mc, "log event route add voyage-test The Old Pier");
                case 640 -> cmd(mc, "log event stop voyage-test");
                // Retrace it: the server offers the stops, Xaero (if installed) shows [Add] prompts.
                case 690 -> {
                    LogClient.LOG.warn("autopilot: Xaero's Minimap installed = {}", LogClient.hasXaero());
                    cmd(mc, "log waypoints voyage-test");
                }
                case 705 -> shot(mc, "waypoints offered in chat");
                case 720 -> {
                    // Press [Add] the way Xaero's button does: it sends "xaero_waypoint_add:<same
                    // fields>", which Xaero catches before it leaves the client and opens its own
                    // pre-filled Add Waypoint screen.
                    LogClient.LOG.warn("autopilot: saw {} share line(s) before Xaero handled them", shares.size());
                    if (!shares.isEmpty()) {
                        String add = "xaero_waypoint_add:" + shares.get(0).substring("xaero-waypoint:".length());
                        LogClient.LOG.warn("autopilot: {}", add);
                        mc.player.connection.sendChat(add);
                    }
                }
                case 735 -> {
                    LogClient.LOG.warn("autopilot: screen after [Add] = {}", mc.screen == null ? null : mc.screen.getClass().getName());
                    shot(mc, "Xaero add waypoint screen");
                }
                case 745 -> clickButton(mc, net.minecraft.client.resources.language.I18n.get("gui.xaero_confirm"));
                case 750 -> LogClient.LOG.warn("autopilot: screen after confirm = {}", mc.screen == null ? null : mc.screen.getClass().getName());
                case 760 -> cmd(mc, "mail send " + mc.player.getName().getString() + " Ahoy Captain, the third barrel is under the pier.");
                case 780 -> pageId = lc.createPage("journal", "Autopilot page: the barrel was under the pier all along.");
                case 800 -> {
                    Sketch s = new Sketch();
                    s.strokes.add(new Sketch.Stroke("pen", Sketch.INKS[0], 3, new int[] {20, 150, 80, 60, 140, 140, 200, 50}));
                    s.strokes.add(new Sketch.Stroke("charcoal", Sketch.INKS[2], 6, new int[] {40, 40, 220, 40}));
                    lc.uploadSketch(UUID.randomUUID().toString(), null, "photos", "The pier, from the dock", s.encode());
                }
                case 820 -> lc.saveSetting("hand", "imfell");
                case 830 -> lc.crewAction("create", null, "The Test Crew", null);
                case 840 -> {
                    int[] px = new int[16 * 16];
                    for (int i = 0; i < px.length; i++) {
                        int x = i % 16, y = i / 16;
                        px[i] = Math.abs(x - 8) + Math.abs(y - 8) < 7 ? 0xFF8C1E14 : 0;
                    }
                    lc.cosmeticAction("save", null, "stamp", "Test Seal", Base64.getEncoder().encodeToString(Png.encode(16, 16, px)), null);
                }
                case 860 -> {
                    Messages.TabPage journal = lc.page("journal");
                    if (journal != null && journal.items() != null && !journal.items().isEmpty()) {
                        JsonObject m = new JsonObject();
                        m.addProperty("page", journal.items().get(0).id());
                        m.addProperty("kind", "sticker");
                        m.addProperty("ref", "pintland_log:gui/icon_star");
                        m.addProperty("x", 110);
                        m.addProperty("y", 40);
                        m.addProperty("rot", 20);
                        m.addProperty("size", 18);
                        lc.placeDecor(m);
                    }
                }
                case 870 -> lc.hide(pageId); // tear it out...
                case 880 -> lc.requestExport();
                case 900 -> lc.restore(pageId); // ...and put it back from the Trash
                case 920 -> mc.setScreen(new LogBookScreen("journal"));
                case 980 -> shot(mc, "journal with letter and chart");
                case 1000 -> book(mc, b -> b.turnPage(30)); // to the end of the journal
                case 1040 -> shot(mc, "end of journal");
                case 1045 -> {
                    // The "Add these stops to Xaero's map" button on a chart page.
                    Messages.TabPage journal = lc.page("journal");
                    if (journal != null && journal.items() != null) {
                        for (var e : journal.items()) {
                            if ("route-map".equals(e.type()) && e.meta() != null && e.meta().has("event")) {
                                LogClient.LOG.warn("autopilot: waypoints button on chart {}", e.id());
                                lc.entryAction("waypoints", e.id(), null);
                                break;
                            }
                        }
                    }
                }
                case 1060 -> book(mc, b -> b.showTab("artifacts"));
                case 1120 -> shot(mc, "artifacts opener");
                case 1140 -> book(mc, b -> b.showTab("fieldguide"));
                case 1180 -> shot(mc, "field guide");
                case 1200 -> book(mc, b -> b.showTab("quotes"));
                case 1240 -> shot(mc, "quotes");
                case 1260 -> book(mc, b -> b.showTab("crew"));
                case 1300 -> shot(mc, "ship's log");
                case 1320 -> lc.search("barrel");
                case 1330 -> book(mc, b -> b.showTab("search"));
                case 1370 -> shot(mc, "search barrel");
                // ---- customization (protocol 2) ------------------------------------------------
                case 1400 -> mc.setScreen(null);
                case 1405 -> {
                    com.google.gson.JsonObject st = preset("naturalists-kit");
                    st.addProperty("glint", true);
                    st.addProperty("corner", "copper");
                    st.addProperty("corner-since", System.currentTimeMillis() - 45L * 86_400_000L); // well weathered
                    com.pintland.log.client.custom.JournalStyle.save(st);
                }
                case 1420 -> mc.setScreen(new LogBookScreen("fieldguide"));
                case 1460 -> shot(mc, "naturalist kit, oxidized copper, glint");
                case 1470 -> com.pintland.log.client.custom.JournalStyle.save(preset("travelers-scrapbook"));
                case 1480 -> mc.setScreen(new LogBookScreen("journal"));
                case 1520 -> shot(mc, "travelers scrapbook journal");
                case 1530 -> {
                    var tabs = new java.util.ArrayList<>(com.pintland.log.client.custom.BookTabs.all());
                    tabs.add(Math.max(0, tabs.size() - 1), new com.pintland.log.client.custom.BookTabs.Tab("u-treasure", "Treasure", 0xFFB08A14,
                            null, "minecraft:gold_ingot", false, false, null, true, "journal"));
                    com.pintland.log.client.custom.BookTabs.save(tabs, null);
                    com.google.gson.JsonObject ev = com.google.gson.JsonParser.parseString(
                            "{\"types\":{\"notable-item\":{\"tab\":\"u-treasure\",\"toast\":true},\"death\":{\"on\":false}}}").getAsJsonObject();
                    lc.saveProfileDoc(com.pintland.log.common.Protocol.DOC_EVENTS, ev);
                    com.google.gson.JsonObject wd = com.google.gson.JsonParser.parseString(
                            "{\"types\":{\"notable-item\":[\"Pocketed {item} near {location}. Mine now, by the law of finders.\"]}}").getAsJsonObject();
                    lc.saveProfileDoc(com.pintland.log.common.Protocol.DOC_WORDING, wd);
                }
                case 1560 -> {
                    mc.setScreen(null);
                    look(mc, 0, 0);
                }
                case 1580 -> cmd(mc, "summon item ~ ~ ~ {Item:{id:\"minecraft:totem_of_undying\",count:1},PickupDelay:0}");
                case 1600 -> cmd(mc, "kill @s");
                case 1615 -> {
                    if (mc.player.isDeadOrDying()) {
                        mc.player.respawn();
                    }
                    mc.setScreen(null);
                }
                case 1650 -> mc.setScreen(new LogBookScreen("u-treasure"));
                case 1690 -> shot(mc, "own tab, own words, item icon");
                case 1700 -> book(mc, b -> b.showTab("log"));
                case 1730 -> shot(mc, "log after dying with deaths off");
                case 1740 -> {
                    mc.setScreen(null);
                    look(mc, 0, 5);
                }
                case 1750 -> cmd(mc, "place feature minecraft:birch ~2 ~ ~10");
                case 1755 -> cmd(mc, "summon fox ~ ~ ~4 {NoAI:1b,Rotation:[180f,0f]}");
                case 1770 -> com.pintland.log.client.screen.ViewfinderScreen.open("photos");
                case 1800 -> shot(mc, "viewfinder");
                case 1810 -> com.pintland.log.client.screen.ViewfinderScreen.shootNow();
                case 1850 -> shot(mc, "developing an instant photo");
                case 1860 -> clickButton(mc, "Add to a tab...");
                case 1875 -> shot(mc, "select tab for entry");
                case 1880 -> clickLike(mc, "Journal");
                case 1940 -> book(mc, b -> b.showTab("photos"));
                case 1990 -> shot(mc, "photos with field notes");
                case 2000 -> {
                    mc.setScreen(null);
                    com.pintland.log.client.screen.ViewfinderScreen.openForSketch(
                            shot -> mc.setScreen(com.pintland.log.client.screen.SketchScreen.fromShot(shot, "journal")));
                }
                case 2020 -> com.pintland.log.client.screen.ViewfinderScreen.shootNow();
                case 2060 -> shot(mc, "sketch from life, pencil");
                case 2065 -> clickButton(mc, "Pen sketch");
                case 2072 -> shot(mc, "sketch from life, pen and ink");
                case 2075 -> clickButton(mc, "Watercolour");
                case 2090 -> shot(mc, "sketch from life, watercolour");
                case 2095 -> clickButton(mc, "Save...");
                case 2105 -> clickLike(mc, "Journal");
                case 2120 -> cmd(mc, "give @s poppy 3");
                case 2130 -> lc.press("minecraft:poppy");
                case 2140 -> lc.press("minecraft:poppy");
                case 2200 -> mc.setScreen(new LogBookScreen("fieldguide"));
                case 2210 -> book(mc, b -> b.turnPage(40));
                case 2250 -> shot(mc, "pressed poppy plate");
                case 2255 -> lc.moveEntry(pageId, "quotes"); // a page to carry along when Quotes is deleted
                case 2260 -> {
                    lc.deleteTab("quotes", "u-treasure");
                    var tabs = new java.util.ArrayList<com.pintland.log.client.custom.BookTabs.Tab>();
                    for (var t : com.pintland.log.client.custom.BookTabs.all()) {
                        tabs.add("quotes".equals(t.id()) ? new com.pintland.log.client.custom.BookTabs.Tab(t.id(), t.title(), t.color(), t.icon(),
                                t.iconItem(), false, true, "u-treasure", t.custom(), t.kind()) : t);
                    }
                    com.pintland.log.client.custom.BookTabs.save(tabs, null);
                }
                case 2300 -> mc.setScreen(new LogBookScreen("u-treasure"));
                case 2340 -> shot(mc, "quotes moved into Treasure, Quotes tab gone");
                case 2350 -> {
                    String err = com.pintland.log.client.screen.PhotoScreen.fromFile(java.nio.file.Path.of(
                            System.getProperty("pintland.log.autopilot.upload", "upload-test.png")), "photos");
                    if (err != null) {
                        LogClient.LOG.warn("autopilot: upload failed: {}", err);
                    }
                }
                case 2380 -> shot(mc, "uploaded picture, block print");
                case 2385 -> clickButton(mc, "Look: Plain");
                case 2390 -> clickButton(mc, "Look: Instant photo");
                case 2395 -> clickButton(mc, "Look: Tintype");
                case 2400 -> clickButton(mc, "Look: Black and white");
                case 2405 -> clickButton(mc, "Look: Postcard");
                case 2410 -> shot(mc, "uploaded picture as a postcard... then block print");
                case 2420 -> clickButton(mc, "Put it in the book...");
                case 2440 -> clickButton(mc, "Gallery only");
                case 2460 -> {
                    com.google.gson.JsonObject st = preset("captains-log");
                    com.pintland.log.client.custom.JournalStyle.save(st);
                    mc.setScreen(new LogBookScreen("photos"));
                }
                case 2500 -> book(mc, b -> mc.setScreen(new com.pintland.log.client.screen.PageEditorScreen("photos", 0, b.arrangeContents(), null)));
                case 2520 -> shot(mc, "page editor");
                case 2525 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotDemo();
                    }
                }
                case 2540 -> shot(mc, "editor: pushed aside, bold red, new chapter");
                case 2545 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotSave();
                    }
                }
                case 2600 -> shot(mc, "arranged page in the book");
                case 2610 -> mc.setScreen(new com.pintland.log.client.screen.StyleScreen("journal"));
                case 2650 -> shot(mc, "journal style screen");
                case 2660 -> mc.setScreen(new com.pintland.log.client.screen.LoggingScreen("journal"));
                case 2700 -> shot(mc, "what my book records");
                case 2710 -> mc.setScreen(new com.pintland.log.client.screen.TabsScreen("journal"));
                case 2750 -> shot(mc, "tabs");
                case 2760 -> mc.setScreen(new com.pintland.log.client.screen.CosmeticScreen("journal"));
                case 2780 -> clickButton(mc, "Shape: round");
                case 2785 -> clickButton(mc, "Shape: oval");
                case 2790 -> clickButton(mc, "Shape: rect");
                case 2795 -> clickButton(mc, "Build stamp (held item in the middle)");
                case 2820 -> shot(mc, "postage stamp builder");
                case 2830 -> mc.setScreen(new com.pintland.log.client.screen.PressScreen("journal"));
                case 2860 -> shot(mc, "flower press");
                // ---- 0.4.0: inbox, editor, quick note, ribbons, search, stickers, map, capsule, lectern, bottle ----
                case 2900 -> mc.setScreen(new com.pintland.log.client.screen.InboxScreen("log"));
                case 2940 -> {
                    LogClient.LOG.warn("autopilot: inbox holds {} entries", lc.inbox().size());
                    shot(mc, "review inbox");
                }
                case 2945 -> clickButton(mc, "Toss");
                case 2955 -> clickButton(mc, "Keep");
                case 2970 -> shot(mc, "inbox after one tossed, one kept");
                case 2975 -> clickButton(mc, "Keep all");
                case 3000 -> mc.setScreen(new LogBookScreen("log"));
                case 3040 -> shot(mc, "log opener: the scrapbook");
                case 3045 -> book(mc, b -> b.turnPage(1));
                case 3060 -> shot(mc, "log pages with achievements and times");
                case 3065 -> book(mc, b -> b.showTab("fieldguide"));
                case 3100 -> shot(mc, "field guide contents and counters");
                case 3105 -> book(mc, b -> b.showTab("photos"));
                case 3140 -> shot(mc, "gallery");
                case 3150 -> {
                    mc.setScreen(null);
                    look(mc, 180, 70); // away from the fox, down at the grass: the held shell is the subject
                }
                case 3155 -> cmd(mc, "minecraft:item replace entity @s weapon.mainhand with nautilus_shell[custom_name=\"Tidecaller\",lore=[\"Sings of the drowned under the pier\"]]");
                case 3170 -> com.pintland.log.client.screen.ViewfinderScreen.open("artifacts");
                case 3200 -> shot(mc, "viewfinder: held artifact");
                case 3210 -> com.pintland.log.client.screen.ViewfinderScreen.shootNow();
                case 3250 -> clickButton(mc, "Add to a tab...");
                case 3260 -> clickLike(mc, "Artifacts");
                case 3320 -> mc.setScreen(new com.pintland.log.client.screen.InboxScreen("artifacts"));
                case 3340 -> shot(mc, "inbox: artifact and field notes");
                case 3345 -> clickButton(mc, "Keep all");
                case 3360 -> mc.setScreen(new LogBookScreen("artifacts"));
                case 3365 -> book(mc, b -> b.turnPage(1));
                case 3390 -> shot(mc, "artifacts page with lore");
                case 3400 -> mc.setScreen(new LogBookScreen("journal"));
                case 3420 -> book(mc, b -> mc.setScreen(new com.pintland.log.client.screen.PageEditorScreen("journal", 1,
                        b.arrangeContents(), null)));
                case 3440 -> shot(mc, "page editor on the journal");
                case 3445 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotDemo();
                    }
                }
                case 3460 -> shot(mc, "journal editor: chapter added");
                case 3462 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotScrapbook();
                    }
                }
                case 3470 -> shot(mc, "desk: a scrapbook page (realistic)");
                case 3472 -> {
                    com.google.gson.JsonObject st = com.pintland.log.client.custom.JournalStyle.current().editable();
                    st.addProperty("art-style", "pixel");
                    com.pintland.log.client.custom.JournalStyle.save(st);
                }
                case 3480 -> shot(mc, "desk: the same page in pixel art");
                case 3482 -> {
                    com.google.gson.JsonObject st = com.pintland.log.client.custom.JournalStyle.current().editable();
                    st.addProperty("art-style", "realistic");
                    com.pintland.log.client.custom.JournalStyle.save(st);
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotTray("stamp", "ship");
                    }
                }
                case 3488 -> shot(mc, "desk: tray search 'ship'");
                case 3490 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotSave();
                    }
                }
                case 3495 -> mc.setScreen(new com.pintland.log.client.screen.AchievementsScreen(null));
                case 3498 -> shot(mc, "achievements");
                case 3500 -> mc.setScreen(new LogBookScreen("journal"));
                case 3510 -> book(mc, LogBookScreen::autopilotShowScrapbookPage);
                case 3520 -> shot(mc, "the scrapbook page in the book");
                case 3525 -> book(mc, b -> b.turnPage(-100000));
                case 3530 -> shot(mc, "journal opener: chapter in the contents");
                case 3540 -> mc.setScreen(new com.pintland.log.client.screen.QuickNoteScreen());
                case 3550 -> {
                    for (char ch : "Buy rum. Fix the jib. Ask the barkeep about the kraken.".toCharArray()) {
                        mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent(ch, 0));
                    }
                }
                case 3560 -> shot(mc, "quick note");
                case 3565 -> clickButton(mc, "Save to Scratch Pad");
                case 3600 -> mc.setScreen(new LogBookScreen("quotes"));
                case 3640 -> shot(mc, "scratch pad with the quick note");
                case 3645 -> book(mc, b -> b.turnPage(1));
                case 3650 -> book(mc, LogBookScreen::autopilotRibbon);
                case 3660 -> mc.setScreen(null);
                case 3670 -> mc.setScreen(lc.resumeScreen("log"));
                case 3700 -> shot(mc, "reopened where it was closed, ribbon tail");
                case 3705 -> book(mc, b -> b.showTab("journal"));
                case 3720 -> book(mc, b -> b.autopilotJumpRibbon(0));
                case 3750 -> shot(mc, "jumped back by the ribbon");
                case 3760 -> book(mc, b -> b.autopilotSearch("barrel", 1));
                case 3800 -> shot(mc, "search: pages only");
                case 3805 -> book(mc, LogBookScreen::autopilotOpenFirstResult);
                case 3840 -> shot(mc, "jumped to the result, lit up");
                case 3850 -> {
                    mc.setScreen(null);
                    cmd(mc, "log sticker give " + mc.player.getName().getString() + " kraken");
                }
                case 3870 -> holdAndUse(mc, net.minecraft.world.item.Items.PAPER);
                case 3900 -> LogClient.LOG.warn("autopilot: stickers collected = {}", lc.stickers() == null ? 0 : lc.stickers().size());
                case 3910 -> mc.setScreen(new LogBookScreen("journal"));
                case 3930 -> book(mc, b -> mc.setScreen(new com.pintland.log.client.screen.PageEditorScreen("journal", 1,
                        b.arrangeContents(), null)));
                case 3950 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotPlaceSticker();
                    }
                }
                case 3970 -> shot(mc, "sticker placed in the editor");
                case 3975 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotSave();
                    }
                }
                case 4000 -> {
                    mc.setScreen(null);
                    lc.pageAction("map-make", null, null, null, false, "Under the old pier, three paces from the post.");
                }
                case 4040 -> {
                    Messages.Entry map = findType(lc, "journal", "treasure-map");
                    if (map != null) {
                        mapX = map.meta().get("tx").getAsInt();
                        mapZ = map.meta().get("tz").getAsInt();
                        lc.pageAction("map", map.id(), null, null, false, null);
                    } else {
                        LogClient.LOG.warn("autopilot: no treasure map page yet");
                    }
                }
                case 4060 -> holdItem(mc, net.minecraft.world.item.Items.PAPER);
                case 4070 -> cmd(mc, "tp @s ~40 ~ ~");
                case 4110 -> shot(mc, "treasure map hint far away");
                case 4120 -> cmd(mc, "tp @s " + mapX + " ~ " + (mapZ + 2));
                case 4150 -> shot(mc, "treasure map hint at the X");
                case 4155 -> holdAndUse(mc, net.minecraft.world.item.Items.PAPER);
                case 4180 -> shot(mc, "X marks the spot");
                case 4200 -> {
                    capsuleId = pageId;
                    lc.pageAction("capsule", capsuleId, null, System.currentTimeMillis() + 20_000L, false, null);
                }
                case 4220 -> mc.setScreen(new LogBookScreen("journal"));
                case 4240 -> book(mc, b -> b.autopilotShow(capsuleId));
                case 4260 -> shot(mc, "sealed time capsule");
                case 4300 -> {
                    mc.setScreen(null);
                    look(mc, 0, 40);
                }
                case 4305 -> cmd(mc, "setblock ~ ~ ~2 lectern[facing=north]");
                case 4330 -> {
                    Messages.Entry first = findType(lc, "journal", "journal-page");
                    lc.pageAction("lectern", null, List.of(first != null ? first.id() : pageId), null, false, null);
                }
                case 4360 -> cmd(mc, "data get block ~ ~ ~2 Book.components");
                case 4370 -> shot(mc, "lectern holds a written book");
                case 4380 -> {
                    if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh) {
                        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, bh);
                    }
                }
                case 4420 -> shot(mc, "lectern pages, read only");
                case 4430 -> mc.setScreen(null);
                case 4500 -> look(mc, 0, 30);
                case 4505 -> cmd(mc, "fill ~-4 ~-1 ~1 ~4 ~-1 ~9 water");
                case 4520 -> {
                    Messages.Entry first = findType(lc, "journal", "journal-page");
                    if (first != null) {
                        lc.pageAction("bottle", first.id(), null, null, false, null);
                    }
                }
                case 4540 -> holdItem(mc, net.minecraft.world.item.Items.GLASS_BOTTLE);
                case 4545 -> {
                    cmd(mc, "data get entity @s Pos");
                    mc.player.drop(false); // thrown into the sea
                }
                case 4600 -> shot(mc, "bottle thrown");
                case 4700 -> cmd(mc, "data get entity @e[type=item,limit=1,sort=nearest,nbt={Glowing:1b}] Pos");
                case 4720 -> cmd(mc, "execute at @e[type=item,limit=1,sort=nearest,nbt={Glowing:1b}] run tp @s ~ ~ ~");
                case 4760 -> shot(mc, "washed-up bottle");
                case 4800 -> mc.setScreen(new com.pintland.log.client.screen.InboxScreen("log"));
                case 4840 -> shot(mc, "inbox: the bottle letter");
                case 4845 -> clickButton(mc, "Keep all");
                case 4860 -> mc.setScreen(new com.pintland.log.client.screen.LoggingScreen("journal"));
                case 4890 -> shot(mc, "what my book records: review, auto, off");
                case 4900 -> mc.setScreen(new com.pintland.log.client.screen.StyleScreen("journal"));
                case 4910 -> clickButton(mc, "Writing");
                case 4930 -> shot(mc, "journal style: writing, sound volume");
                case 5600 -> mc.setScreen(new LogBookScreen("journal"));
                case 5620 -> book(mc, b -> b.autopilotShow(capsuleId));
                case 5650 -> shot(mc, "time capsule opened");
                // ---- 0.5.2: quick snap, night exposure, flash, the desk's Gallery, contents, the tour ----
                case 5652 -> {
                    if (mc.player != null && !mc.player.isAlive()) {
                        mc.player.respawn(); // an earlier step may have left the tester dead
                    }
                }
                case 5656 -> {
                    mc.setScreen(null);
                    cmd(mc, "gamemode creative");
                }
                case 5660 -> cmd(mc, "time set midnight");
                case 5670 -> {
                    mc.setScreen(null);
                    com.pintland.log.client.screen.ViewfinderScreen.openQuick();
                }
                case 5700 -> shot(mc, "quick snap at midnight (viewfinder)");
                case 5705 -> com.pintland.log.client.screen.ViewfinderScreen.shootNow();
                case 5745 -> shot(mc, "quick snap: saved to gallery pop-up");
                case 5760 -> {
                    com.pintland.log.client.screen.ViewfinderScreen.setFlash(true);
                    com.pintland.log.client.screen.ViewfinderScreen.openQuick();
                }
                case 5790 -> com.pintland.log.client.screen.ViewfinderScreen.shootNow();
                case 5830 -> {
                    com.pintland.log.client.screen.ViewfinderScreen.setFlash(false);
                    cmd(mc, "time set noon");
                }
                case 5840 -> mc.setScreen(new LogBookScreen("photos"));
                case 5870 -> book(mc, b -> b.turnPage(100000));
                case 5890 -> shot(mc, "gallery: midnight quick snap and flash shot");
                case 5900 -> mc.setScreen(new LogBookScreen("journal"));
                case 5920 -> book(mc, b -> mc.setScreen(new com.pintland.log.client.screen.PageEditorScreen("journal", 0, b.arrangeContents(), null)));
                case 5940 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotGallery();
                    }
                }
                case 5960 -> shot(mc, "desk: the Gallery tray, a photo pinned");
                case 5965 -> {
                    if (mc.screen instanceof com.pintland.log.client.screen.PageEditorScreen a) {
                        a.autopilotSave();
                    }
                }
                case 5990 -> mc.setScreen(new LogBookScreen("journal"));
                case 6010 -> book(mc, b -> b.turnPage(-100000));
                case 6030 -> shot(mc, "journal contents: with the how-to chapter");
                case 6040 -> mc.setScreen(new LogBookScreen("log"));
                case 6060 -> book(mc, b -> mc.setScreen(new com.pintland.log.client.screen.TourScreen(b)));
                case 6080 -> shot(mc, "tour 1: welcome");
                case 6085 -> clickButton(mc, "Next");
                case 6095 -> shot(mc, "tour 2: tabs");
                case 6100 -> clickButton(mc, "Next");
                case 6105 -> clickButton(mc, "Next");
                case 6115 -> shot(mc, "tour 4: the desk");
                case 6120 -> clickButton(mc, "Next");
                case 6125 -> clickButton(mc, "Next");
                case 6135 -> shot(mc, "tour 6: the camera");
                case 6140 -> clickButton(mc, "Skip tour");
                case 6200 -> {
                    LogClient.LOG.warn("autopilot: done. identity={}, queue={}, crews={}, cosmetics={}",
                            lc.identity() == null ? null : lc.identity().profileId(), lc.queued(), lc.crews().size(), lc.cosmetics().size());
                    if (Boolean.getBoolean("pintland.log.autopilot.quit")) {
                        mc.stop();
                    }
                }
                default -> { }
            }
        } catch (Exception e) {
            LogClient.LOG.error("autopilot step {} failed", ticks, e);
        }
    }

    /** Viewpoints: x, y, z, yaw, pitch. */
    private static final double[][] VIEWS = {
            {3000, -52, 3000, 0, 14}, {3000, -59, 3001, 0, 4}, {3045, -44, 2990, 35, 24},
            {3003.5, -59, 3005, 0, 28}, {2955, -55, 3012, -35, 10}, {3060, -57, 2982, 0, 8}, {3015, -40, 3075, 160, 20}};

    private static final java.util.Map<String, String> TAB_ITEMS = java.util.Map.ofEntries(
            java.util.Map.entry("log", "minecraft:writable_book"), java.util.Map.entry("journal", "minecraft:book"),
            java.util.Map.entry("artifacts", "minecraft:nether_star"), java.util.Map.entry("places", "minecraft:map"),
            java.util.Map.entry("people", "minecraft:name_tag"), java.util.Map.entry("ledger", "minecraft:emerald"),
            java.util.Map.entry("fieldguide", "minecraft:poppy"), java.util.Map.entry("crew", "minecraft:oak_boat"),
            java.util.Map.entry("photos", "minecraft:spyglass"), java.util.Map.entry("quotes", "minecraft:feather"),
            java.util.Map.entry("trash", "minecraft:lava_bucket"));

    private static void preview(Minecraft mc, LogClient lc) {
        switch (ticks) {
            case 40 -> {
                if (lc.identity() != null && !lc.identity().claimed()) {
                    lc.claimIdentity(CLAIM);
                }
            }
            case 150 -> {
                if ("variants".equals(PREVIEW)) { // try the new style choices; the old style comes back at the end
                    savedStyle = lc.profileDoc(com.pintland.log.common.Protocol.DOC_STYLE).deepCopy();
                    com.google.gson.JsonObject st = com.pintland.log.client.custom.JournalStyle.current().editable();
                    st.addProperty("cover", "oak_photo");
                    st.addProperty("corner", "copper_swirl");
                    st.addProperty("frame", "tape_washi");
                    st.addProperty("tab-marker", "washi");
                    st.addProperty("cover-frame", "leather");
                    st.addProperty("paper", "parchment_a");
                    com.pintland.log.client.custom.JournalStyle.save(st);
                }
            }
            case 160 -> {
                if (PREVIEW_ITEMS) {
                    savedTabs = lc.profileDoc(com.pintland.log.common.Protocol.DOC_TABS).deepCopy();
                    List<com.pintland.log.client.custom.BookTabs.Tab> tabs = new java.util.ArrayList<>();
                    for (var t : com.pintland.log.client.custom.BookTabs.all()) {
                        String item = TAB_ITEMS.get(t.id());
                        tabs.add(new com.pintland.log.client.custom.BookTabs.Tab(t.id(), t.title(), t.color(), t.icon(), item != null ? item : t.iconItem(),
                                t.hidden(), t.removed(), t.into(), t.custom(), t.kind()));
                    }
                    com.pintland.log.client.custom.BookTabs.save(tabs, null);
                }
            }
            case 220 -> mc.setScreen(new LogBookScreen("journal"));
            case 260 -> shot(mc, PREVIEW + ": journal");
            case 270 -> book(mc, LogBookScreen::autopilotShowScrapbookPage);
            case 300 -> shot(mc, PREVIEW + ": scrapbook page");
            case 310 -> mc.setScreen(new LogBookScreen("photos"));
            case 350 -> shot(mc, PREVIEW + ": gallery");
            case 360 -> mc.setScreen(new LogBookScreen("log"));
            case 400 -> shot(mc, PREVIEW + ": log");
            case 410 -> mc.setScreen(new com.pintland.log.client.screen.StyleScreen("journal"));
            case 420 -> clickButton(mc, "Cover");
            case 450 -> shot(mc, PREVIEW + ": cover style");
            case 460 -> clickButton(mc, "Paper");
            case 490 -> shot(mc, PREVIEW + ": paper style");
            case 500 -> {
                if (savedTabs != null) {
                    lc.saveProfileDoc(com.pintland.log.common.Protocol.DOC_TABS, savedTabs);
                }
                if (savedStyle != null) {
                    lc.saveProfileDoc(com.pintland.log.common.Protocol.DOC_STYLE, savedStyle);
                }
                mc.setScreen(null);
            }
            case 560 -> {
                LogClient.LOG.warn("autopilot: preview done");
                if (Boolean.getBoolean("pintland.log.autopilot.quit")) {
                    mc.stop();
                }
            }
            default -> { }
        }
    }

    private static void scenes(Minecraft mc, LogClient lc) {
        switch (ticks) {
            case 40 -> {
                if (lc.identity() != null && !lc.identity().claimed()) {
                    lc.claimIdentity(CLAIM);
                }
            }
            case 60 -> cmd(mc, "gamemode creative");
            case 65 -> cmd(mc, "minecraft:time set 6000");
            case 70 -> cmd(mc, "weather clear");
            case 80 -> cmd(mc, "minecraft:tp @s 3000 -50 3000");
            case 160 -> cmd(mc, "place structure minecraft:village_plains 3000 -60 3040");
            case 200 -> cmd(mc, "place structure minecraft:village_taiga 2930 -60 3050");
            case 240 -> cmd(mc, "place structure minecraft:pillager_outpost 3060 -60 3010");
            case 260 -> cmd(mc, "place feature minecraft:fancy_oak 2990 -60 3016");
            case 265 -> cmd(mc, "place feature minecraft:birch 3012 -60 3013");
            case 270 -> cmd(mc, "place feature minecraft:spruce 3022 -60 3020");
            case 275 -> cmd(mc, "place feature minecraft:cherry 2982 -60 3026");
            case 280 -> cmd(mc, "summon cow 3004 -60 3011 {NoAI:1b,Rotation:[160f,0f]}");
            case 285 -> cmd(mc, "summon villager 2998 -60 3009 {NoAI:1b,Rotation:[200f,0f]}");
            case 290 -> cmd(mc, "summon sheep 3008 -60 3008 {NoAI:1b,Rotation:[180f,0f]}");
            case 295 -> cmd(mc, "summon fox 3002 -60 3007 {NoAI:1b,Rotation:[180f,0f]}");
            default -> {
                int k = (ticks - 400) / 80, phase = (ticks - 400) % 80;
                if (ticks < 400) {
                    return;
                }
                if (k >= VIEWS.length) { // then the book: front, and the newest pages at the back
                    int t = ticks - 400 - VIEWS.length * 80;
                    switch (t) {
                        case 0 -> mc.setScreen(new LogBookScreen("journal"));
                        case 40 -> shot(mc, "journal front");
                        case 45 -> book(mc, b -> b.turnPage(100000));
                        case 80 -> shot(mc, "journal last page (newest)");
                        case 90 -> {
                            LogClient.LOG.warn("autopilot: scenes done");
                            mc.stop();
                        }
                        default -> { }
                    }
                    return;
                }
                double[] v = VIEWS[k];
                switch (phase) {
                    case 0 -> {
                        cmd(mc, "minecraft:time set 6000");
                        cmd(mc, "minecraft:tp @s " + v[0] + " " + v[1] + " " + v[2]);
                    }
                    case 10 -> {
                        mc.player.getAbilities().flying = true; // hover at the viewpoint (creative)
                        mc.player.onUpdateAbilities();
                        look(mc, (float) v[3], (float) v[4]);
                    }
                    case 60 -> mc.options.hideGui = true;
                    case 64 -> shot(mc, "scene " + (k + 1));
                    case 70 -> mc.options.hideGui = false;
                    default -> { }
                }
            }
        }
    }

    /** Face a direction (EssentialsX's /tp ignores rotation, so turn the camera here). */
    private static void look(Minecraft mc, float yaw, float pitch) {
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        mc.player.yRotO = yaw;
        mc.player.xRotO = pitch;
    }

    private static int mapX, mapZ;
    private static String capsuleId;

    private static Messages.Entry findType(LogClient lc, String tab, String type) {
        Messages.TabPage page = lc.page(tab);
        if (page == null || page.items() == null) {
            return null;
        }
        Messages.Entry found = null;
        for (Messages.Entry e : page.items()) {
            if (type.equals(e.type()) && !e.hidden()) {
                found = e; // the newest wins
            }
        }
        return found;
    }

    /** Put the first hotbar stack of this item in hand. */
    private static boolean holdItem(Minecraft mc, net.minecraft.world.item.Item item) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).is(item)) {
                inv.setSelectedSlot(i);
                mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(i));
                return true;
            }
        }
        LogClient.LOG.warn("autopilot: no {} in the hotbar", item);
        return false;
    }

    private static void holdAndUse(Minecraft mc, net.minecraft.world.item.Item item) {
        if (holdItem(mc, item)) {
            mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
        }
    }

    /** Click the first button whose label is, ends with or starts with this text (tab pickers mark the suggestion). */
    private static void clickLike(Minecraft mc, String label) {
        if (mc.screen == null) {
            LogClient.LOG.warn("autopilot: no screen to click \"{}\" on", label);
            return;
        }
        for (var child : mc.screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget w) {
                String m = w.getMessage().getString();
                if (m.equals(label) || m.equals("> " + label) || m.startsWith(label)) {
                    clickButton(mc, m);
                    return;
                }
            }
        }
        LogClient.LOG.warn("autopilot: nothing like \"{}\" on {}", label, mc.screen.getClass().getSimpleName());
    }

    /** A preset's style from the server's layout.yml. */
    private static com.google.gson.JsonObject preset(String id) {
        for (var e : com.pintland.log.client.custom.JournalStyle.arr(LogClient.get().config(), "presets")) {
            if (e.isJsonObject() && id.equals(e.getAsJsonObject().get("id").getAsString())) {
                return e.getAsJsonObject().getAsJsonObject("style").deepCopy();
            }
        }
        LogClient.LOG.warn("autopilot: no preset {}", id);
        return new com.google.gson.JsonObject();
    }

    private static void book(Minecraft mc, java.util.function.Consumer<LogBookScreen> action) {
        if (mc.screen instanceof LogBookScreen s) {
            action.accept(s);
        } else if (mc.screen instanceof IdentityScreen) {
            LogClient.LOG.warn("autopilot: still on the identity screen");
        }
    }

    /** Click the button with this label on the open screen, like a player would. */
    private static void clickButton(Minecraft mc, String label) {
        if (mc.screen == null) {
            LogClient.LOG.warn("autopilot: no screen to click \"{}\" on", label);
            return;
        }
        for (var child : mc.screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.getMessage().getString().equals(label)) {
                double x = w.getX() + w.getWidth() / 2.0, y = w.getY() + w.getHeight() / 2.0;
                var e = new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(0, 0));
                var screen = mc.screen;
                screen.mouseClicked(e, false);
                screen.mouseReleased(e); // the click may already have closed it
                LogClient.LOG.warn("autopilot: clicked \"{}\"", label);
                return;
            }
        }
        LogClient.LOG.warn("autopilot: no \"{}\" button on {}", label, mc.screen.getClass().getSimpleName());
    }

    private static void shot(Minecraft mc, String what) {
        Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                msg -> LogClient.LOG.warn("autopilot screenshot ({}): {}", what, msg.getString()));
    }
}
