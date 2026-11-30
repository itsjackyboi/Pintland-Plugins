package com.pintland.titles.client;

import com.pintland.titles.common.Messages;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development-only end-to-end check for the {@code testClient} Gradle run. Does nothing unless the
 * JVM was started with {@code -Dpintland.titles.autopilot=true}, which a normal game never is.
 *
 * <p>Joining the test server inside Aleforge shows its first-visit card. Each card is screenshotted
 * while it fades in and once it is complete. Then the autopilot runs the next command (a teleport
 * into another region, or a /titles preview) and does the same, and quits at the end.
 */
final class DevAutopilot {
    private DevAutopilot() {}

    static final boolean ENABLED = Boolean.getBoolean("pintland.titles.autopilot");
    /**
     * Run in order, each after the previous card has finished. The tester is op on the test server.
     * A leading "!" means no card is expected, so the next command follows a second later. A
     * leading "&" is sent while the previous card is still playing (to check cards queue, not overlap).
     */
    private static final Deque<String> COMMANDS = new ArrayDeque<>(List.of(
            "!titles reset",                      // so a re-run still gets first-visit cards
            "!tp TitleTester 0 -60 400",          // out of Aleforge
            "titles preview day",                 // the day card...
            "&tp TitleTester 0 -60 0",            // ...and walk into Aleforge during it: its card must wait its turn
            "tp TitleTester 1000 -60 1000",       // into rotto: Roto Kaiishi, carved, brush wipe
            "titles preview new_haven",           // New Haven: amethyst, shimmer
            "titles preview save_point_tavern",   // a tavern: the hanging sign swings in
            "titles preview save_point_tavern return", // its small re-entry sign
            "titles preview providence",          // atlas, stamp
            "titles preview owe_block",           // wordmark, spray dissolve
            "titles preview shanty_town",         // wordmark, carve glow
            "titles preview fenwick",             // carved with moss, fade
            "titles preview the_cloister",        // point of interest template
            "titles preview aleforge return"));   // the corner scroll

    private static Messages.Show current;
    private static int[] shotsAt = {};
    private static int shotIndex;
    private static long idleSince = -1;
    private static long lastCommand;
    private static int count;

    static void install() {
        if (!ENABLED) return;
        TitlesClient.LOG.warn("Pintland Titles autopilot is ON (dev test run)");
        ClientTickEvents.END_CLIENT_TICK.register(DevAutopilot::tick);
    }

    static void welcomed() {
        if (ENABLED) {
            TitlesClient.LOG.info("autopilot: welcomed, waiting for the first card");
            idleSince = System.currentTimeMillis();
        }
    }

    static void cardStarted(Messages.Show show) {
        if (!ENABLED) return;
        current = show;
        shotIndex = 0;
        count++;
        // mid fade, nearly in, and complete
        shotsAt = "return".equals(show.kind()) ? new int[] {250, 900} : "day".equals(show.kind()) ? new int[] {350, 1000, 2400} : new int[] {300, 750, 2300};
        TitlesClient.LOG.info("autopilot: card {} ({}, effect {}) started", show.place(), show.kind(), show.effect());
    }

    private static void tick(Minecraft mc) {
        if (mc.player != null) {
            mc.options.pauseOnLostFocus = false; // the test window is rarely focused; keep the pause menu off the shots
            if (mc.screen != null) mc.setScreen(null);
        }
        CardPlayer player = TitlesClient.get().player();
        if (current != null && mc.player != null && COMMANDS.peek() != null && COMMANDS.peek().startsWith("&")
                && System.currentTimeMillis() - lastCommand > 1200) {
            String cmd = COMMANDS.poll().substring(1);
            TitlesClient.LOG.info("autopilot: /{} (during the card)", cmd);
            mc.player.connection.sendCommand(cmd);
            lastCommand = System.currentTimeMillis();
        }
        if (current != null) {
            long t = player.elapsedMs();
            if (shotIndex < shotsAt.length && t >= shotsAt[shotIndex]) {
                String name = String.format("%02d-%s-%s-%04dms.png", count, current.place(), current.kind(), shotsAt[shotIndex]);
                Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), 1,
                        msg -> TitlesClient.LOG.info("autopilot screenshot: {}", msg.getString()));
                shotIndex++;
            }
            if (!player.playing()) {
                current = null;
                idleSince = System.currentTimeMillis();
            }
            return;
        }
        if (idleSince < 0 || System.currentTimeMillis() - idleSince < 1500 || mc.player == null) return;
        if (COMMANDS.isEmpty()) {
            TitlesClient.LOG.info("autopilot: done, {} card(s) shown", count);
            idleSince = -1;
            if (Boolean.getBoolean("pintland.titles.autopilot.quit")) mc.stop();
            return;
        }
        String cmd = COMMANDS.poll();
        boolean quiet = cmd.startsWith("!");
        if (quiet) cmd = cmd.substring(1);
        TitlesClient.LOG.info("autopilot: /{}", cmd);
        mc.player.connection.sendCommand(cmd);
        lastCommand = System.currentTimeMillis();
        // wait for the card; a missing one does not stall the run
        idleSince = System.currentTimeMillis() + (quiet ? -500 : 6000);
    }
}
