package com.pintland.regiontool.client;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Picking;
import com.pintland.regiontool.common.geom.SampleCities;
import com.pintland.regiontool.common.geom.V3;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import com.pintland.regiontool.client.render.RegionColours;
import com.pintland.regiontool.client.render.ToolHud;
import com.pintland.regiontool.client.screen.EditorScreenAccess;

/**
 * Development-only end-to-end check for the {@code testClient} Gradle run. Does nothing unless the
 * JVM was started with {@code -Dpintland.regiontool.autopilot=true}, which a normal game never is.
 *
 * <p>It drives the real tool: it aims the player at blocks and handles and presses a virtual mouse
 * button, so the raycast, picking, snapping and dragging code all run exactly as for a person. After
 * each part it asks the server ({@code /regiontool selection}) what WorldEdit now holds and compares.
 * Results go to the log and to {@code run-test/autopilot-result.txt}.
 *
 * <p>The test server (see TESTING.md) is superflat, so the ground blocks are at y = -61, with a
 * neighbour polygon {@code west_town} (priority 0) whose east edge is x = -10, and {@code tavern}
 * (priority 10) inside where the test town goes.
 */
final class DevAutopilot {
    private DevAutopilot() {}

    /** Which part of the test to do: "regions" (everything 0.2 could do) or "arenas" (play areas, needs the first part's towns). */
    private static final String PART = System.getProperty("pintland.regiontool.autopilot.part", "regions");
    static final boolean ENABLED = Boolean.getBoolean("pintland.regiontool.autopilot");
    static final String ME = "RegionTester";
    static final double GROUND = -60.05; // just under the top of the grass, so the ray hits that block

    private interface Step {
        /** Called every tick until it returns true. */
        boolean run(Minecraft mc);
    }

    private static final Deque<Step> steps = new ArrayDeque<>();
    private static final List<String> chat = new ArrayList<>();
    private static final List<String> results = new ArrayList<>();
    private static boolean welcomed;
    private static int regionLists;
    private static int fails;
    private static int shots;
    private static long stepStarted;
    private static int guard;

    static void install() {
        if (!ENABLED) return;
        ToolClient.LOG.warn("Pintland Region Tool autopilot is ON (dev test run)");
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (!overlay) chat.add(msg.getString());
        });
        ClientTickEvents.END_CLIENT_TICK.register(DevAutopilot::tick);
        plan();
    }

    static void welcomed() {
        if (ENABLED) welcomed = true;
    }

    static void regionsArrived() {
        if (ENABLED) regionLists++;
    }

    private static SelectionTool tool() {
        return SelectionTool.get();
    }

    // ---- the plan -----------------------------------------------------------------------------

    private static void plan() {
        add(mc -> welcomed && ToolClient.get().allowed() && mc.player != null || timedOut(1200));
        log("welcomed and allowed");
        cmd("gamemode creative");
        waitTicks(10);
        add(mc -> {
            tool().forceActive();
            return tool().active();
        });
        add(mc -> regionLists > 0 || timedOut(200));
        run(() -> tool().openEditor());
        waitTicks(5);
        check("the editor opens", () -> EditorScreenAccess.open());
        run(() -> results.add("INFO play areas on this server: " + ToolClient.get().arenas()));
        check("the switch shows only when the server has play areas", () -> EditorScreenAccess.has("mode:arenas") == ToolClient.get().arenas());
        if (PART.equals("arenas")) arenas();
        else regions();
        finish();
    }

    private static void regions() {
        add(mc -> {
            if (!ToolClient.get().arenas()) { // an older plugin: the key does nothing
                tool().switchArenas();
                if (tool().arenaMode()) fail("Play areas opened on a server that has none");
            }
            return true;
        });

        // 1. Box: drag from one block to another, then drag the east face out and the top face up.
        cmd("tp " + ME + " 95 -45 -5");
        waitTicks(20);
        ui("tool1"); // the Box tool button
        drag(new Vec3(60.5, GROUND, -9.5), new Vec3(70.5, GROUND, 0.5));
        check("box drawn from block to block", () -> Shape.cuboid(60, -61, -10, 70, -61, 0).equals(tool().shape()));
        drag(new Vec3(71.0, -60.5, -4.5), new Vec3(75.0, -60.5, -4.5));
        check("east face dragged out on its own", () -> Shape.cuboid(60, -61, -10, 74, -61, 0).equals(tool().shape()));
        drag(new Vec3(65.5, -60.0, -4.5), new Vec3(65.5, -50.3, -4.5));
        Shape box = Shape.cuboid(60, -61, -10, 74, -51, 0);
        check("top face dragged up on its own", () -> box.equals(tool().shape()));
        shot("box");
        ui("send");
        add(mc -> tool().synced() || timedOut(100));
        serverSelection("box is the WorldEdit selection", box);
        ui("undo");
        check("undo brings back the previous box", () -> Shape.cuboid(60, -61, -10, 74, -61, 0).equals(tool().shape()));
        ui("redo");
        check("redo brings it back again", () -> box.equals(tool().shape()));

        // 2. Polygon beside west_town: corners clicked on and inside its edge snap one block clear of it.
        cmd("tp " + ME + " 15 -30 -45");
        waitTicks(20);
        ui("tool0"); // the Polygon tool button
        click(new Vec3(-9.5, GROUND, -19.5));  // on west_town's edge column (x = -10): must snap to -9
        click(new Vec3(-11.5, GROUND, 20.5));  // two blocks inside it: must snap to -9
        click(new Vec3(40.5, GROUND, 20.5));
        click(new Vec3(40.5, GROUND, -19.5));
        check("corners on and inside the neighbour snapped one block clear", () -> tool().draft() != null
                && tool().draft().equals(List.of(new Col(-9, -20), new Col(-9, 20), new Col(40, 20), new Col(40, -20))));
        click(new Vec3(-8.5, -52, -19.5));     // the first corner's pillar closes it
        int lo = -64, hi = 2031; // the test world is as tall as Minecraft allows
        check("clicking the first corner closes the polygon, full height",
                () -> Shape.polygon(List.of(new Col(-9, -20), new Col(-9, 20), new Col(40, 20), new Col(40, -20)), lo, hi).equals(tool().shape()));
        dragCorner(new Vec3(40.5, -52, 20.5), 45.5, 25.5);
        Shape town = Shape.polygon(List.of(new Col(-9, -20), new Col(-9, 20), new Col(45, 25), new Col(40, -20)), lo, hi);
        check("corner dragged to a new spot", () -> town.equals(tool().shape()));
        waitTicks(10);
        check("no overlap: west_town is a block away and the tavern has another priority", () -> tool().clashes().isEmpty());
        shot("polygon");
        ui("send");
        add(mc -> tool().synced() || timedOut(100));
        serverSelection("polygon is the WorldEdit selection", town);

        // 3. Define it, as the player, through WorldGuard.
        typeRegion("rt_town", "");
        resultAfter(() -> EditorScreenAccess.click("define"), "ok", "define rt_town from the Region panel");

        // 4. Drag a corner deep into west_town: shown in red, and the server refuses at the same priority.
        dragCorner(new Vec3(-8.5, -52, -19.5), -24.5, -19.5);
        add(mc -> !tool().liveClashes().isEmpty() || timedOut(100));
        check("overlap with west_town shows while editing", () -> tool().clashes().stream().anyMatch(c -> c.regionId().equals("west_town")));
        shot("overlap-red");
        typeRegion("rt_town", "");
        resultAfter(() -> EditorScreenAccess.click("redefine"), "overlap", "redefine refused because it would share blocks with west_town");
        check("the refusal names west_town and where", () -> {
            Messages.Result r = ToolClient.get().lastResult();
            return r.clashes() != null && r.clashes().stream().anyMatch(c -> c.regionId().equals("west_town") && !c.samples().isEmpty());
        });
        shot("overlap-refused");
        typeRegion("rt_town", "5");
        resultAfter(() -> EditorScreenAccess.click("redefine"), "ok", "redefine with priority 5 nests it instead");

        // 5. A selection made with WorldEdit commands shows up in the tool.
        cmd("/sel cuboid");
        cmd("/pos1 100,-61,100");
        cmd("/pos2 105,-55,108");
        add(mc -> Shape.cuboid(100, -61, 100, 105, -55, 108).equals(tool().shape()) || timedOut(200));
        check("//pos1 and //pos2 show up as the box", () -> Shape.cuboid(100, -61, 100, 105, -55, 108).equals(tool().shape()));

        // 6. The overlay: point at west_town's corner, read the explainer, flip its neighbour setting, load it.
        ui("overlay"); // the Show regions checkbox
        cmd("tp " + ME + " 5 -40 -60");
        waitTicks(30);
        aim(new Vec3(-9.5, -50, -29.5));
        waitTicks(5);
        check("pointing at west_town's corner picks it", () -> tool().hoverRegion() != null && tool().hoverRegion().id().equals("west_town"));
        shot("overlay-explainer");
        ui("border:west_town"); // its toggle in the Regions nearby list
        add(mc -> border("west_town").equals("on") || timedOut(100));
        check("neighbour setting goes to always", () -> border("west_town").equals("on"));
        ui("border:west_town");
        waitTicks(10);
        ui("border:west_town");
        add(mc -> border("west_town").equals("auto") || timedOut(100));
        check("and round to auto again (by priority)", () -> border("west_town").equals("auto"));

        // 7. Highlight all: one button, every region nearby in its own colour.
        ui("tool15");
        check("the highlight button turns highlighting on", () -> tool().highlightAll());
        check("every region nearby gets a clearly different colour", () -> {
            List<Integer> cs = ToolClient.get().regions().stream().map(r -> RegionColours.of(r.id())).toList();
            for (int i = 0; i < cs.size(); i++) {
                for (int j = i + 1; j < cs.size(); j++) {
                    int a = cs.get(i), b = cs.get(j);
                    int d = Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) + Math.abs((a & 255) - (b & 255));
                    if (d < 90) return false;
                }
            }
            return cs.size() >= 3;
        });
        shot("highlight-all");
        press();
        release();
        check("clicking a region loads it for editing", () -> tool().shape() != null && "west_town".equals(tool().editingId())
                && tool().shape().points().contains(new Col(-10, -30)));
        shot("loaded-west-town");

        // 8. Strange town shapes, through the plugin, WorldEdit and WorldGuard for real.
        //    First a harbour round a bay, clicked corner by corner with the free cursor.
        ui("tool0");
        cmd("tp " + ME + " 340 -25 -20");
        waitTicks(30);
        Shape harbour = SampleCities.harbour();
        for (Col c : harbour.points()) click(new Vec3(c.x() + 0.5, GROUND, c.z() + 0.5));
        Col first = harbour.points().get(0);
        click(new Vec3(first.x() + 0.5, -55, first.z() + 0.5)); // its knob closes the outline
        check("harbour drawn by hand round its bay, 12 corners", () -> harbour.withY(lo, hi).equals(tool().shape()));
        typeRegion("harbour", "0");
        resultAfter(() -> EditorScreenAccess.click("define"), "ok", "define harbour");

        //    The serpentine's top edge lies on a chunk line (z = 80), which WorldGuard 7 skips. The editor
        //    must flag exactly those 40 blocks, and Fix must clear them.
        run(() -> tool().testLoad(SampleCities.serpentine()));
        add(mc -> tool().chunkMisses().size() == 40 || timedOut(100));
        check("the editor flags the 40 blocks on the chunk line WorldGuard skips", () -> tool().chunkMisses().size() == 40
                && tool().chunkMisses().stream().allMatch(c -> c.z() == 80));
        cmd("tp " + ME + " 448 -30 40");
        waitTicks(30);
        run(() -> {
            cursorTarget = null;
            aimTarget = new Vec3(448, -61, 82);
        });
        waitTicks(10);
        shot("chunk-line-warning");
        ui("fixchunks");
        add(mc -> tool().chunkMisses().isEmpty() || timedOut(100));
        check("Fix moves the edge to z = 79 and nothing is skipped any more",
                () -> tool().shape() != null && tool().shape().maxZ() == 79 && tool().chunkMisses().isEmpty());
        ui("undo");

        //    Then the rest: a winding band, interlocking combs, a ring town round a core town, a
        //    200-corner coastline and a star. All priority 0, so every pair must pass the no-overlap rule.
        for (var city : SampleCities.all().entrySet()) {
            run(() -> tool().testLoad(city.getValue()));
            typeRegion(city.getKey(), "0");
            resultAfter(() -> EditorScreenAccess.click("define"), "ok", "define " + city.getKey()
                    + " (" + city.getValue().points().size() + " corners)");
        }
        //    A box cutting into the serpentine's first column must be refused.
        run(() -> tool().testLoad(Shape.cuboid(424, SampleCities.LO, 0, 440, SampleCities.HI, 10)));
        typeRegion("bad_town", "0");
        resultAfter(() -> EditorScreenAccess.click("define"), "overlap", "a box cutting into the serpentine is refused");

        //    WorldGuard hands back exactly what was drawn, keyhole slit and all 200 corners included.
        regionReadBack("coast_town", SampleCities.coast());
        regionReadBack("ring_town", SampleCities.ring());
        regionReadBack("harbour", harbour.withY(lo, hi));
        //    And WorldGuard's own block lookup, with every region's chunks loaded (so its per-chunk lists
        //    are in use), agrees with the tool everywhere: the only differences are the chunk-line
        //    blocks the tool predicted, and no blocks are shared between neighbours.
        run(chat::clear);
        run(() -> Minecraft.getInstance().player.connection.sendCommand("regiontool verify " + ToolClient.get().world() + " load"));
        add(mc -> chat.stream().anyMatch(l -> l.startsWith("verify " + ToolClient.get().world() + ": ")) || timedOut(400));
        run(() -> {
            // how many blocks the tool predicts WorldGuard skips, town by town
            results.add("  predicted chunk-line blocks: harbour " + WgChunkCache.missed(harbour).size());
            SampleCities.all().forEach((id, s) -> results.add("  predicted chunk-line blocks: " + id + " " + WgChunkCache.missed(s).size()));
        });
        check("WorldGuard's lookup matches the tool on every block except the predicted chunk-line ones, nothing shared", () -> {
            int predicted = WgChunkCache.missed(harbour).size();
            for (Shape s : SampleCities.all().values()) predicted += WgChunkCache.missed(s).size();
            String want = " mismatches (" + predicted + " on chunk lines WorldGuard skips, 0 unexplained), 0 shared between neighbours";
            return chat.stream().anyMatch(l -> l.startsWith("verify " + ToolClient.get().world() + ": ") && l.contains(want));
        });
        run(() -> chat.stream().filter(l -> l.startsWith("verify " + ToolClient.get().world() + ": ")).forEach(l -> results.add("  server: " + l)));

        // 9. A box becomes a polygon when its border is clicked.
        run(() -> tool().clear());
        ui("tool1");
        cmd("tp " + ME + " 880 -45 -25");
        waitTicks(30);
        drag(new Vec3(870.5, GROUND, 0.5), new Vec3(890.5, GROUND, 20.5));
        run(() -> EditorScreenAccess.height(true, -50));
        check("a height typed on the panel sets the top of a box", () -> Shape.cuboid(870, -61, 0, 890, -50, 20).equals(tool().shape()));
        click(new Vec3(877.5, -49, 0)); // the top border line on the north side
        check("clicking a box's border line adds a corner there and makes it a polygon", () -> Shape.polygon(List.of(new Col(870, 0), new Col(877, 0),
                new Col(890, 0), new Col(890, 20), new Col(870, 20)), -61, -50).equals(tool().shape()));
        dragCorner(new Vec3(877.5, -54, 0.5), 877.5, -7.5);
        check("and the new corner can be dragged out", () -> tool().shape().points().contains(new Col(877, -8)));

        // 10. Underhill, whose underground runs under Hilltown. Everything through the editor.
        run(() -> tool().testLoad(SampleCities.hilltown()));
        typeRegion("hilltown", "0");
        resultAfter(() -> EditorScreenAccess.click("define"), "ok", "define hilltown, straight up and down");
        run(() -> tool().testLoad(SampleCities.underhillStreets()));
        ui("addpart");
        ui("snap"); // drawing under Hilltown on purpose
        run(() -> {
            EditorScreenAccess.height(false, -40);
            EditorScreenAccess.height(true, 19);
        });
        cmd("tp " + ME + " 990 -10 -30");
        waitTicks(30);
        Shape under = SampleCities.underhillUnderground();
        for (Col c : under.points()) click(new Vec3(c.x() + 0.5, GROUND, c.z() + 0.5));
        click(new Vec3(930.5, -56, 5.5));
        check("the underground is a second part, at the heights typed beforehand", () -> tool().parts().size() == 2
                && Shape.polygon(under.points(), -40, 19).equals(tool().shape()));
        ui("onecorner");
        for (int i = 0; i < under.points().size(); i++) {
            int at = i;
            Col c = under.points().get(i);
            click(new Vec3(c.x() + 0.5, -30, c.z() + 0.5)); // pick the corner with the Height tool
            run(() -> {
                EditorScreenAccess.height(false, under.bottomAt(at));
                if (at != 2) EditorScreenAccess.height(true, under.topAt(at));
            });
            waitTicks(2);
        }
        // the third corner's ceiling by hand: drag its handle down, then finish with the wheel
        grabHandle(2, true);
        press();
        run(() -> cursorTarget = new Vec3(1050.5, -13.9, 15.5));
        waitTicks(4);
        release();
        check("dragging a height handle sets that corner only", () -> tool().shape().topAt(2) == -15 && tool().shape().topAt(1) == 19);
        grabHandle(2, true);
        run(() -> {
            for (int i = 0; i < 5; i++) EditorScreenAccess.scroll(1);
        });
        waitTicks(3);
        check("scrolling on a handle moves it a block at a time, and the underground is as planned", () -> under.equals(tool().shape()));
        shot("underhill-heights");
        add(mc -> !tool().liveClashes().isEmpty() || timedOut(100));
        check("it runs into Hilltown", () -> tool().clashes().stream().anyMatch(c -> c.regionId().equals("hilltown") && c.maxY() <= 19));
        typeRegion("underhill", "0");
        resultAfter(() -> EditorScreenAccess.click("define"), "overlap", "refused until it is settled who keeps the shared blocks");
        shot("underhill-who-keeps");
        ui("mine:hilltown");
        add(mc -> tool().clashes().isEmpty() || timedOut(100));
        check("once Underhill keeps them, nothing is shared", () -> tool().clashes().isEmpty());
        typeRegion("underhill", "0");
        resultAfter(() -> EditorScreenAccess.click("define"), "ok", "define underhill, two parts with a sloping underground");
        at(1030, -30, 30, "underhill", "under Hilltown is Underhill");
        at(1030, 300, 30, "hilltown", "above it is still Hilltown, high up too");
        at(1030, -62, 30, "hilltown", "and so is the rock below the sloping floor");
        at(960, 100, 30, "underhill", "Underhill's streets");
        at(990, 10, 65, "", "outside both");
        shot("underhill-under-hilltown");

        // 11. Change Hilltown afterwards: it still makes room, and its wall is pushed with the wheel.
        ui("snap");
        ui("region:hilltown");
        waitTicks(2);
        check("loading Hilltown puts its name in the id field", () -> "hilltown".equals(EditorScreenAccess.id()));
        ui("undo");
        waitTicks(2);
        check("undoing that brings back Underhill, name and parts", () -> "underhill".equals(EditorScreenAccess.id()) && tool().parts().size() == 2);
        ui("redo");
        waitTicks(2);
        check("and redo is Hilltown again", () -> "hilltown".equals(EditorScreenAccess.id()) && tool().parts().size() == 1);
        cmd("tp " + ME + " 1120 -40 40");
        waitTicks(30);
        ui("tool0");
        aim(new Vec3(1080.5, -48, 30));
        waitTicks(4);
        run(() -> {
            EditorScreenAccess.scroll(1);
            EditorScreenAccess.scroll(1);
        });
        waitTicks(3);
        check("scrolling on a polygon's wall pushes it out", () -> tool().shape().maxX() == 1082 && tool().shape().minX() == 1000);
        shot("hilltown-wall");
        typeRegion("hilltown", "0");
        resultAfter(() -> EditorScreenAccess.click("redefine"), "ok", "redefine hilltown");
        at(1082, 0, 30, "hilltown", "the pushed wall is saved");
        at(1030, -30, 30, "underhill", "and Underhill keeps its underground");
        run(chat::clear);
        run(() -> Minecraft.getInstance().player.connection.sendCommand("regiontool verify " + ToolClient.get().world() + " load"));
        add(mc -> chat.stream().anyMatch(l -> l.startsWith("verify " + ToolClient.get().world() + ": ")) || timedOut(800));
        check("WorldGuard agrees with the tool on every floor and ceiling, nothing shared", () -> chat.stream().anyMatch(l ->
                l.startsWith("verify " + ToolClient.get().world() + ": ") && l.contains(" 0 unexplained), 0 shared between neighbours")));
        run(() -> chat.stream().filter(l -> l.startsWith("verify " + ToolClient.get().world() + ": ")).forEach(l -> results.add("  server: " + l)));

        //    A look from above with every region highlighted.
        run(() -> tool().clear());
        run(() -> {
            if (!tool().highlightAll()) tool().toggleHighlightAll();
        });
        cmd("tp " + ME + " 470 5 -170");
        waitTicks(40);
        run(() -> {
            cursorTarget = null;
            aimTarget = new Vec3(470, -61, -30);
        });
        waitTicks(10);
        shot("strange-cities-west");
        cmd("tp " + ME + " 545 15 110");
        waitTicks(40);
        run(() -> aimTarget = new Vec3(560, -61, 255));
        waitTicks(10);
        shot("strange-cities-coast-star");
        cmd("tp " + ME + " 1010 -5 -70");
        waitTicks(40);
        run(() -> aimTarget = new Vec3(1010, -40, 30));
        waitTicks(10);
        shot("underhill-and-hilltown-highlighted");
    }

    // ---- play areas ---------------------------------------------------------------------------

    private static Messages.Arena arena(String id) {
        return ToolClient.get().arenaList().stream().filter(a -> a.id().equals(id)).findFirst().orElse(null);
    }

    /** Does something, waits for the server's answer about play areas, and checks how it went. */
    private static void arenaAfter(Runnable action, String status, String name) {
        Messages.ArenaResult[] before = new Messages.ArenaResult[1];
        run(() -> before[0] = ToolClient.get().lastArenaResult());
        run(action);
        add(mc -> ToolClient.get().lastArenaResult() != before[0] || timedOut(200));
        check(name + " (" + status + ")", () -> ToolClient.get().lastArenaResult() != before[0] && status.equals(ToolClient.get().lastArenaResult().status()));
        run(() -> {
            Messages.ArenaResult r = ToolClient.get().lastArenaResult();
            if (r != null) results.add("  server: " + r.status() + ": " + r.message());
        });
        waitTicks(4);
    }

    private static void press(String id, String name) {
        waitTicks(2);
        arenaAfter(() -> {
            if (!EditorScreenAccess.click(id)) fail("no button '" + id + "' in the editor");
        }, "ok", name);
    }

    private static void type(boolean town, String text) {
        waitTicks(2);
        run(() -> EditorScreenAccess.arena(town, text));
        waitTicks(2);
    }

    private static void arenas() {
        // your WorldEdit selection, and a half-drawn region: neither may notice anything of what follows
        Shape mine = Shape.cuboid(900, -61, -40, 910, -50, -30);
        cmd("/pos1 900,-61,-40");
        cmd("/pos2 910,-50,-30");
        serverSelection("a WorldEdit selection made beforehand", mine);
        cmd("tp " + ME + " 1025 -20 -30");
        waitTicks(40);
        ui("tool0");
        click(new Vec3(1005.5, GROUND, -20.5));
        click(new Vec3(1020.5, GROUND, -22.5));
        click(new Vec3(1030.5, GROUND, -12.5));
        List<Col> half = List.of(new Col(1005, -21), new Col(1020, -23), new Col(1030, -13));
        check("a region is half drawn", () -> half.equals(tool().draft()));
        ui("mode:arenas");
        check("the switch goes to Play areas, with an empty drawing of its own", () -> tool().arenaMode() && tool().draft() == null && tool().parts().isEmpty());
        ui("mode:regions");
        check("and back: the half-drawn region is still there", () -> !tool().arenaMode() && half.equals(tool().draft()));
        run(() -> tool().switchArenas());
        add(mc -> ToolClient.get().games() != null || timedOut(100));
        check("the games installed are known by name", () -> ToolClient.get().games().stream().map(Messages.Game::name).toList().equals(List.of("Probe Hunt", "Probe Race")));
        check("no region tools here", () -> !EditorScreenAccess.has("send") && !EditorScreenAccess.has("define") && !EditorScreenAccess.has("priority") && !EditorScreenAccess.has("tool12"));
        shot("play-areas-empty");

        // 1. Whole towns, copied from their regions: one with parts and slopes, one with room cut out of it.
        ui("regionlist");
        ui("pick:underhill");
        shot("play-areas-picked");
        press("useregion", "Underhill's region copied");
        check("two parts, slopes and all, as the full town", () -> tool().parts().equals(List.of(SampleCities.underhillStreets().withY(20, 2031), SampleCities.underhillUnderground()))
                || tool().parts().size() == 2 && tool().parts().get(1).equals(SampleCities.underhillUnderground()));
        check("named after the town, saved, for every game", () -> tool().form().name().equals("Underhill") && tool().form().town().equals("Underhill")
                && tool().form().full() && tool().form().games() == null && tool().form().enabled() && tool().arenaSaved());
        ui("newarena");
        run(() -> {
            if (!tool().overlay()) tool().toggleOverlay();
        });
        cmd("tp " + ME + " 1110 -40 95");
        waitTicks(40);
        ui("tool3");
        click(new Vec3(1082.5, -48, 70.5));
        check("clicking a real region's corner picks it, and loads nothing", () -> "hilltown".equals(tool().pickedRegion()) && tool().parts().isEmpty());
        press("useregion", "Hilltown's region copied");
        check("with Underhill cut out of it", () -> tool().parts().size() == 1 && tool().parts().get(0).maxX() == 1082
                && tool().cuts().contains(SampleCities.underhillUnderground()));
        shot("play-areas-whole-town");

        // 2. Two smaller ones inside it that overlap each other.
        cmd("tp " + ME + " 1025 -25 -15");
        waitTicks(40);
        ui("newarena");
        ui("tool0");
        run(() -> {
            EditorScreenAccess.height(false, -61);
            EditorScreenAccess.height(true, -40);
        });
        for (int[] c : new int[][] {{1010, 12}, {1040, 12}, {1040, 40}, {1025, 48}, {1010, 40}, {1010, 12}}) click(new Vec3(c[0] + 0.5, GROUND, c[1] + 0.5));
        Shape council = Shape.polygon(List.of(new Col(1010, 12), new Col(1040, 12), new Col(1040, 40), new Col(1025, 48), new Col(1010, 40)), -61, -40);
        check("a small one drawn inside, right over the real regions", () -> council.equals(tool().shape()) && tool().clashes().isEmpty());
        check("the town it lies in is filled in", () -> tool().form().town().equals("Hilltown") && !tool().form().full());
        ui("save");
        check("it wants a name first", () -> !tool().arenaSaved() && tool().arenaId() == null);
        type(false, "Council Rooms");
        ui("allgames");
        ui("game:probe_hunt");
        check("only one game ticked", () -> List.of("probe_race").equals(tool().form().games()));
        press("save", "the first small one saved");
        check("it has a permanent id", () -> "council_rooms".equals(tool().arenaId()) && tool().arenaSaved());
        add(mc -> tool().standChecked() || timedOut(200));
        check("and nothing to complain about", () -> tool().arenaWarnings().isEmpty());
        shot("play-areas-small");

        ui("newarena");
        ui("tool1");
        drag(new Vec3(1060.5, GROUND, 60.5), new Vec3(1030.5, GROUND, 30.5)); // (starting on the first one's name would load it)
        drag(new Vec3(1045.5, -60.0, 45.5), new Vec3(1045.5, -44.3, 45.5));
        Shape streets = Shape.cuboid(1030, -61, 30, 1060, -45, 60);
        check("the second overlaps the first and nothing minds", () -> streets.equals(tool().shape()) && tool().clashes().isEmpty());
        type(false, "Back Streets");
        press("save", "the second small one saved");
        check("listed under their town, the whole town first", () -> ToolClient.get().arenaList().stream().filter(a -> "Hilltown".equals(a.town())).map(Messages.Arena::name).toList()
                .equals(List.of("Hilltown", "Back Streets", "Council Rooms")));

        // 3. Rename, copy, switch off, delete, restore; and undo.
        ui("arena:council_rooms");
        check("a click in the list loads it", () -> council.equals(tool().shape()) && tool().form().name().equals("Council Rooms"));
        type(false, "Council Hall");
        check("a new name isn't saved until you say so", () -> !tool().arenaSaved());
        press("save", "renamed");
        check("its id stays", () -> "council_rooms".equals(tool().arenaId()) && arena("council_rooms").name().equals("Council Hall"));
        press("copyarena", "copied");
        check("the copy is another one with the same shape and games", () -> "council_hall_copy".equals(tool().arenaId()) && council.equals(tool().shape())
                && List.of("probe_race").equals(tool().form().games()));
        press("switch:council_hall_copy", "switched off");
        check("off in the panel too", () -> !tool().form().enabled() && !arena("council_hall_copy").enabled());
        ui("deletearena");
        check("delete asks first", () -> arena("council_hall_copy") != null && EditorScreenAccess.has("deleteyes"));
        shot("play-areas-delete");
        press("deleteyes", "deleted");
        check("gone from the list and the screen, kept under Recently deleted", () -> arena("council_hall_copy") == null && tool().parts().isEmpty()
                && ToolClient.get().deletedArenas().stream().anyMatch(a -> a.id().equals("council_hall_copy")));
        press("restore:council_hall_copy", "brought back");
        check("as it was", () -> "council_hall_copy".equals(tool().arenaId()) && council.equals(tool().shape()) && !tool().form().enabled());
        ui("deletearena");
        press("deleteyes", "and deleted again");
        ui("arena:back_streets");
        ui("redraw");
        check("Draw again keeps the name", () -> tool().parts().isEmpty() && tool().form().name().equals("Back Streets") && "back_streets".equals(tool().arenaId()));
        ui("undo");
        check("undo brings the outline back", () -> streets.equals(tool().shape()) && tool().arenaSaved());

        // 4. Bad ones are pointed out.
        ui("newarena");
        run(() -> tool().testLoad(Shape.polygon(List.of(new Col(1000, -30), new Col(1030, -5), new Col(1030, -30), new Col(1000, -5)), -61, -50)));
        waitTicks(3);
        check("an outline that crosses itself", () -> tool().arenaWarnings().stream().anyMatch(w -> w.contains("crosses itself")));
        ui("newarena");
        run(() -> tool().testLoad(Shape.cuboid(1000, -61, -20, 1003, -50, -10)));
        waitTicks(3);
        check("a tiny one", () -> tool().arenaWarnings().stream().anyMatch(w -> w.contains("very small")));
        ui("newarena");
        run(() -> tool().testLoad(Shape.cuboid(1000, -64, -30, 1030, -62, -5)));
        add(mc -> tool().standChecked() || timedOut(400));
        check("one that is all solid rock", () -> tool().arenaWarnings().stream().anyMatch(w -> w.contains("nowhere to stand")));
        shot("play-areas-warning");
        ui("newarena");

        // 5. The server checks what it is sent, whatever the mod thinks.
        Shape ok = Shape.cuboid(0, 0, 0, 20, 9, 20);
        refused("a wrong world", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave("elsewhere", sent(null, "X", ok, null), 0));
        refused("a broken outline", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent(null, "X", Shape.polygon(List.of(new Col(0, 0), new Col(1, 1)), 0, 5), null), 0));
        refused("an endless one", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent(null, "X", Shape.cuboid(0, 0, 0, 900_000, 5, 5), null), 0));
        refused("no shape at all", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent(null, "X", null, null), 0));
        refused("a made-up id", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent("../../x", "X", ok, null), 0));
        refused("a strange game", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent(null, "X", ok, List.of("Not A Game!")), 0));
        refused("a name that is taken", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent(null, "back streets", ok, null), 0));
        refused("a region that isn't there", Protocol.ARENA_COPY, () -> new Messages.ArenaCopy(ToolClient.get().world(), "no_such_region", null, 0));
        refused("the whole world's region", Protocol.ARENA_COPY, () -> new Messages.ArenaCopy(ToolClient.get().world(), "__global__", null, 0));
        refused("something it can't do", Protocol.ARENA_DO, () -> new Messages.ArenaDo(ToolClient.get().world(), "back_streets", "explode", 0));

        // 6. Crosshair mode, and all of them in colour.
        run(() -> tool().toggleHighlightAll());
        cmd("tp " + ME + " 1025 0 -60");
        waitTicks(40);
        run(() -> {
            cursorTarget = null;
            aimTarget = new Vec3(1030, -50, 25);
        });
        waitTicks(10);
        shot("play-areas-highlighted");
        run(() -> tool().crosshairMode());
        waitTicks(10);
        check("crosshair mode is still Play areas", () -> !EditorScreenAccess.open() && tool().active() && tool().arenaMode());
        shot("play-areas-crosshair");
        run(() -> tool().toggleHighlightAll());
        run(() -> tool().openEditor());
        waitTicks(5);

        // 7. Without the permission there is no switch, and the server says no.
        cmd("arenaprobe deny " + ME);
        add(mc -> !ToolClient.get().arenas() || timedOut(200));
        waitTicks(5);
        check("without the permission: back in Regions, no switch", () -> !ToolClient.get().arenas() && !tool().arenaMode() && !EditorScreenAccess.has("mode:arenas"));
        run(() -> tool().switchArenas());
        check("and the key does nothing", () -> !tool().arenaMode());
        refused("saving without the permission", Protocol.ARENA_SAVE, () -> new Messages.ArenaSave(ToolClient.get().world(), sent(null, "Sneaky", ok, null), 0));
        refused("copying a region without it", Protocol.ARENA_COPY, () -> new Messages.ArenaCopy(ToolClient.get().world(), "hilltown", null, 0));
        refused("deleting without it", Protocol.ARENA_DO, () -> new Messages.ArenaDo(ToolClient.get().world(), "back_streets", "delete", 0));
        cmd("arenaprobe allow " + ME);
        add(mc -> ToolClient.get().arenas() || timedOut(200));
        waitTicks(5);
        check("with it again, the switch is back", () -> EditorScreenAccess.has("mode:arenas"));

        // 8. And the real regions' side noticed nothing.
        check("the half-drawn region is still half drawn", () -> !tool().arenaMode() && half.equals(tool().draft()));
        serverSelection("the WorldEdit selection is what it was", mine);
        shot("regions-as-left");
    }

    private static Messages.Arena sent(String id, String name, Shape shape, List<String> games) {
        return new Messages.Arena(id, name, null, false, shape == null ? null : List.of(shape), null, games, true);
    }

    private static void refused(String what, String type, Supplier<Object> body) {
        arenaAfter(() -> ToolClient.get().sendAnyway(type, body.get()), "error", "refused: " + what);
    }

    private static void finish() {
        run(() -> {
            String summary = fails == 0 ? "ALL PASSED" : fails + " FAILED";
            ToolClient.LOG.info("autopilot: done, {} ({} checks)", summary, results.size());
            results.add("RESULT " + summary);
            try {
                Files.write(Path.of("autopilot-result.txt"), results, StandardCharsets.UTF_8);
            } catch (IOException e) {
                ToolClient.LOG.warn("autopilot: could not write the result file", e);
            }
        });
        waitTicks(20);
        run(() -> {
            if (Boolean.getBoolean("pintland.regiontool.autopilot.quit")) Minecraft.getInstance().stop();
        });
    }

    // ---- building blocks ----------------------------------------------------------------------

    private static void add(Step s) {
        steps.add(s);
    }

    private static void run(Runnable r) {
        add(mc -> {
            r.run();
            return true;
        });
    }

    private static void log(String msg) {
        run(() -> ToolClient.LOG.info("autopilot: {}", msg));
    }

    private static void cmd(String c) {
        run(() -> {
            ToolClient.LOG.info("autopilot: /{}", c);
            Minecraft.getInstance().player.connection.sendCommand(c);
        });
        waitTicks(4);
        if (c.startsWith("tp ")) { // on a busy computer the ground can take a while to arrive
            String[] to = c.split(" ");
            int cx = Integer.parseInt(to[2]) >> 4, cz = Integer.parseInt(to[4]) >> 4;
            add(mc -> {
                boolean here = mc.player.chunkPosition().x == cx && mc.player.chunkPosition().z == cz;
                for (int i = 0; here && i < 169; i++) here = mc.level.hasChunk(cx + i % 13 - 6, cz + i / 13 - 6);
                return here || timedOut(600);
            });
        }
    }

    private static void waitTicks(int n) {
        int[] left = {n};
        add(mc -> --left[0] <= 0);
    }

    private static boolean timedOut(int ticks) {
        return System.currentTimeMillis() - stepStarted > ticks * 50L;
    }

    /** Where the autopilot is looking. Re-applied every tick, so nothing can turn the view before a press. */
    private static Vec3 aimTarget;

    /** Where the free cursor is put (projected onto the screen every tick), or null. */
    private static Vec3 cursorTarget;

    private static void aim(Vec3 target) {
        run(() -> {
            aimTarget = target.add(0, 4, 0);
            cursorTarget = target;
            lookAt(aimTarget);
        });
    }

    private static void lookAt(Vec3 target) {
        var p = Minecraft.getInstance().player;
        Vec3 eye = p.getEyePosition();
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
    }

    private static void press() {
        run(() -> {
            ToolClient.LOG.info("autopilot: press, cursor on {} -> hover {} block {}", cursorTarget, tool().hover(), tool().hoverBlock());
            if (!EditorScreenAccess.mouse(0, true)) tool().autoLeft = true;
        });
        waitTicks(3);
    }

    private static void release() {
        run(() -> {
            if (!EditorScreenAccess.mouse(0, false)) tool().autoLeft = false;
        });
        waitTicks(3);
    }

    private static void click(Vec3 at) {
        aim(at);
        waitTicks(3);
        press();
        release();
    }

    private static void drag(Vec3 from, Vec3 to) {
        aim(from);
        waitTicks(3);
        press();
        aim(to);
        waitTicks(4);
        release();
    }

    /** Grabs a corner pillar, then aims at (x, z) on the plane it was grabbed at. */
    private static void dragCorner(Vec3 pillar, double x, double z) {
        aim(pillar);
        waitTicks(3);
        press();
        add(mc -> {
            double y = tool().grabY();
            if (Double.isNaN(y)) {
                fail("no corner was grabbed at " + pillar);
                return true;
            }
            cursorTarget = new Vec3(x, y, z);
            aimTarget = cursorTarget.add(0, 4, 0);
            lookAt(aimTarget);
            return true;
        });
        waitTicks(4);
        release();
    }

    /** Types into the Region panel, then lets it redraw so its buttons catch up. */
    private static void typeRegion(String id, String priority) {
        run(() -> EditorScreenAccess.type(id, priority));
        waitTicks(3);
    }

    private static void ui(String id) {
        waitTicks(2); // let the panel draw once so its buttons exist
        run(() -> {
            if (!EditorScreenAccess.click(id)) fail("no button '" + id + "' in the editor");
        });
        waitTicks(2);
    }

    private static void check(String name, BooleanSupplier ok) {
        run(() -> {
            boolean pass;
            try {
                pass = ok.getAsBoolean();
            } catch (RuntimeException e) {
                pass = false;
            }
            if (pass) {
                results.add("PASS " + name);
                ToolClient.LOG.info("autopilot CHECK PASS: {}", name);
            } else {
                fail(name + " (shape now " + tool().shape() + ", draft " + tool().draft() + ")");
            }
        });
    }

    private static void fail(String what) {
        fails++;
        results.add("FAIL " + what);
        ToolClient.LOG.error("autopilot CHECK FAIL: {}", what);
    }

    /** Asks the server what the player's WorldEdit selection is and compares it with {@code expected}. */
    private static void serverSelection(String name, Shape expected) {
        run(chat::clear);
        cmd("regiontool selection " + ME);
        String prefix = "selection " + ME + ": ";
        add(mc -> chat.stream().anyMatch(l -> l.startsWith(prefix)) || timedOut(100));
        check(name + " (server says so)", () -> chat.stream().filter(l -> l.startsWith(prefix))
                .anyMatch(l -> l.startsWith(prefix + expected + " ")));
        run(() -> chat.stream().filter(l -> l.startsWith(prefix)).forEach(l -> results.add("  server: " + l)));
    }

    /** Asks the server for a region and checks WorldGuard holds exactly this shape. */
    private static void regionReadBack(String id, Shape expected) {
        run(chat::clear);
        run(() -> Minecraft.getInstance().player.connection.sendCommand("regiontool region " + id + " " + ToolClient.get().world()));
        String prefix = "region " + id + ": ";
        add(mc -> chat.stream().anyMatch(l -> l.startsWith(prefix)) || timedOut(100));
        check(id + " reads back from WorldGuard exactly as drawn",
                () -> chat.stream().anyMatch(l -> l.startsWith(prefix + expected + " priority")));
    }

    /** Which region WorldGuard says owns a block. */
    private static void at(int x, int y, int z, String expected, String name) {
        run(chat::clear);
        cmd("regiontool at " + x + " " + y + " " + z);
        String prefix = "at " + x + " " + y + " " + z + ": ";
        add(mc -> chat.stream().anyMatch(l -> l.startsWith(prefix.trim())) || timedOut(100));
        check(name + " (" + x + " " + y + " " + z + ")", () -> chat.stream().anyMatch(l -> l.trim().equals((prefix + expected).trim())));
    }

    /** Puts the cursor on a corner's height handle, wherever it is being shown. */
    private static void grabHandle(int corner, boolean high) {
        run(() -> {
            Vec3 eye = Minecraft.getInstance().player.getEyePosition();
            Shape s = tool().shape();
            double[] c = Picking.cornerXZ(s, corner);
            cursorTarget = new Vec3(c[0], Picking.handleY(s, corner, high, new V3(eye.x, eye.y, eye.z)), c[1]);
            aimTarget = cursorTarget.add(0, 4, 0);
        });
        waitTicks(4);
    }

    private static void resultAfter(Runnable action, String status, String name) {
        Messages.Result[] before = new Messages.Result[1];
        run(() -> before[0] = ToolClient.get().lastResult());
        run(action);
        add(mc -> ToolClient.get().lastResult() != before[0] || timedOut(300));
        check(name + " (status " + status + ")", () -> ToolClient.get().lastResult() != null && status.equals(ToolClient.get().lastResult().status()));
        run(() -> {
            Messages.Result r = ToolClient.get().lastResult();
            if (r != null) results.add("  server: " + r.status() + ": " + r.message());
        });
    }

    private static String border(String id) {
        for (Messages.Region r : ToolClient.get().regions()) {
            if (r.id().equals(id)) return r.border() == null ? "auto" : r.border();
        }
        return "?";
    }

    private static void shot(String name) {
        waitTicks(6);
        run(() -> {
            Minecraft mc = Minecraft.getInstance();
            String file = String.format("%02d-%s.png", ++shots, name);
            Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), 1,
                    msg -> ToolClient.LOG.info("autopilot screenshot: {}", msg.getString()));
        });
        waitTicks(4);
    }

    // ---- the loop -----------------------------------------------------------------------------

    private static void tick(Minecraft mc) {
        if (mc.player != null) {
            mc.options.pauseOnLostFocus = false; // the test window is rarely focused
            if (mc.screen != null && !EditorScreenAccess.open() && !(mc.screen instanceof com.pintland.regiontool.client.screen.DefineScreen)) mc.setScreen(null);
            if (mc.player.getAbilities().mayfly) mc.player.getAbilities().flying = true; // hover where we're put
        }
        if (aimTarget != null && mc.player != null) lookAt(aimTarget);
        if (cursorTarget != null) EditorScreenAccess.cursorAt(cursorTarget);
        Step s = steps.peek();
        if (s == null || mc.player == null && welcomed) return;
        if (mc.player == null) return;
        if (tool().arenaMode() && ++guard % 20 == 0 && tool().synced()) fail("a play area counts as sent to WorldEdit");
        if (s.run(mc)) {
            steps.poll();
            stepStarted = System.currentTimeMillis();
        }
    }
}
