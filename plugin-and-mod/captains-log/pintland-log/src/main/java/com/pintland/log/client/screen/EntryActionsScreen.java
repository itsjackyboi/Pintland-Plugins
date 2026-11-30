package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import com.pintland.log.common.RichText;
import java.io.IOException;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * More things to do with one page (the page editor's "More..."): tear it out as a real book (a
 * copy), send a copy, post it to Discord (your click only), decorate it, seal it in a bottle, tear
 * out a treasure map, seal it as a time capsule, put the spread on a lectern, or bin it.
 */
public final class EntryActionsScreen extends Screen {

    /** Time capsule choices: label, milliseconds (real) or Pintland days. */
    private static final String[] CAPSULE = {"1 day", "1 week", "1 month", "7 Pintland days"};

    private final Messages.Entry entry;
    private final String tab;
    private final Screen back;
    private EditBox sendTo;
    private boolean discordArmed, trashArmed, capsuleArmed;
    private int capsuleIdx;

    public EntryActionsScreen(Messages.Entry entry, String tab) {
        this(entry, tab, null);
    }

    public EntryActionsScreen(Messages.Entry entry, String tab, Screen back) {
        super(Component.literal("Page"));
        this.entry = entry;
        this.tab = tab;
        this.back = back;
    }

    @Override
    protected void init() {
        LogClient lc = LogClient.get();
        int x = width / 2 - 150, y = Math.max(104, height / 2 - 6);
        int row = 0;
        addRenderableWidget(Button.builder(Component.literal("Tear out (a copy as a book)"), b -> {
            lc.entryAction("tear-out", entry.id(), null);
            onClose();
        }).bounds(x, y, 145, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Decorate this page"), b -> minecraft.setScreen(new DecorScreen(entry, tab)))
                .bounds(x + 155, y, 145, 20).build());
        row += 24;
        sendTo = new EditBox(font, x, y + row + 1, 90, 18, Component.literal("Player"));
        sendTo.setHint(Component.literal("player name"));
        addRenderableWidget(sendTo);
        addRenderableWidget(Button.builder(Component.literal("Send a copy"), b -> {
            if (!sendTo.getValue().isBlank()) {
                lc.entryAction("send", entry.id(), sendTo.getValue().strip());
                onClose();
            }
        }).bounds(x + 95, y + row, 50, 20).build());
        addRenderableWidget(Button.builder(Component.literal(discordArmed ? "Click again to post" : "Post to Discord"), b -> {
            if (!discordArmed) {
                discordArmed = true;
                rebuildWidgets();
                return;
            }
            lc.entryAction("discord", entry.id(), null);
            onClose();
        }).bounds(x + 155, y + row, 145, 20).build());
        row += 24;
        if (!"trash".equals(tab)) {
            addRenderableWidget(Button.builder(Component.literal("Seal in a bottle"), b -> {
                lc.pageAction("bottle", entry.id(), null, null, false, null);
                lc.showNotice("A bottle with a copy of this page is in your hand. Throw it into the sea.");
                onClose();
            }).bounds(x, y + row, 145, 20).build());
            boolean map = "treasure-map".equals(entry.type());
            Button tear = Button.builder(Component.literal(map ? "Tear out the treasure map" : "Treasure map: make one here"), b -> {
                if (map) {
                    lc.pageAction("map", entry.id(), null, null, false, null);
                    lc.showNotice("The map is in your hand. Hide it, gift it or trade it.");
                } else {
                    lc.pageAction("map-make", null, null, null, false, null);
                    lc.showNotice("A treasure map of where you stand is going into your book.");
                }
                onClose();
            }).bounds(x + 155, y + row, 145, 20).build();
            addRenderableWidget(tear);
            row += 24;
            addRenderableWidget(Button.builder(Component.literal("Opens in: " + CAPSULE[capsuleIdx]), b -> {
                capsuleIdx = (capsuleIdx + 1) % CAPSULE.length;
                capsuleArmed = false;
                rebuildWidgets();
            }).bounds(x, y + row, 145, 20).build());
            addRenderableWidget(Button.builder(Component.literal(capsuleArmed ? "Click again to seal" : "Seal as a time capsule"), b -> {
                if (!capsuleArmed) {
                    capsuleArmed = true;
                    rebuildWidgets();
                    return;
                }
                boolean pintland = capsuleIdx == 3;
                long until = switch (capsuleIdx) {
                    case 0 -> System.currentTimeMillis() + 86_400_000L;
                    case 1 -> System.currentTimeMillis() + 7 * 86_400_000L;
                    case 2 -> System.currentTimeMillis() + 30 * 86_400_000L;
                    default -> 7; // Pintland days from today: the server counts them
                };
                lc.pageAction("capsule", entry.id(), null, until, pintland, null);
                lc.showNotice("Sealed. It opens in " + CAPSULE[capsuleIdx] + ".");
                onClose();
            }).bounds(x + 155, y + row, 145, 20).build());
            row += 24;
            addRenderableWidget(Button.builder(Component.literal("Put this page on a lectern"), b -> {
                lc.pageAction("lectern", null, List.of(entry.id()), null, false, null);
                lc.showNotice("Look at a lectern within reach: the page is placed on it for everyone to read.");
                onClose();
            }).bounds(x, y + row, 145, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Take back from lectern"), b -> {
                lc.pageAction("lectern-take", null, null, null, false, null);
                onClose();
            }).bounds(x + 155, y + row, 145, 20).build());
            row += 24;
            addRenderableWidget(Button.builder(Component.literal(trashArmed ? "Click again to bin it" : "Move to Trash"), b -> {
                if (!trashArmed) {
                    trashArmed = true;
                    rebuildWidgets();
                    return;
                }
                try {
                    lc.hide(entry.id());
                    lc.showNotice("Moved to the Trash. Restore it from there any time.");
                } catch (IOException e) {
                    lc.showNotice("Could not save locally: " + e.getMessage());
                }
                onClose();
            }).bounds(x, y + row, 145, 20).build());
        } else {
            addRenderableWidget(Button.builder(Component.literal("Restore"), b -> {
                try {
                    lc.restore(entry.id());
                    lc.showNotice("Restored to where it was.");
                } catch (IOException e) {
                    lc.showNotice("Could not save locally: " + e.getMessage());
                }
                onClose();
            }).bounds(x, y + row, 145, 20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(x + 155, y + row, 145, 20).build());
        if (isChart()) {
            // A lore event chart: offer its stops, as Xaero's Minimap waypoints when installed.
            row += 24;
            String label = LogClient.hasXaero() ? "Add these stops to Xaero's map" : "List the stops to retrace this voyage";
            addRenderableWidget(Button.builder(Component.literal(label), b -> {
                lc.entryAction("waypoints", entry.id(), null);
                lc.showNotice(LogClient.hasXaero() ? "Click [Add] on each waypoint in chat." : "The stops are in chat.");
                onClose();
            }).bounds(x, y + row, 300, 20).build());
        }
    }

    private boolean isChart() {
        // Only real charts: seeded Concept pages also carry an "event" id but have no route.
        return "route-map".equals(entry.type()) && entry.meta() != null && entry.meta().has("event");
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back != null ? back : new LogBookScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = width / 2 - 160, y = Math.max(4, Math.max(104, height / 2 - 6) - 100);
        g.fill(x, y, x + 320, y + 96, 0xF0402818);
        g.fill(x + 8, y + 8, x + 312, y + 90, 0xFFE8D6AC);
        String head = entry.meta() != null && entry.meta().has("title") ? entry.meta().get("title").getAsString()
                : entry.pintlandDate() == null ? "" : entry.pintlandDate();
        g.drawString(font, head, x + 14, y + 12, 0xFF5E1E14, false);
        int ly = y + 24;
        String body = entry.text() == null ? "[picture]" : RichText.plain(entry.text());
        for (FormattedCharSequence l : font.split(Component.literal(body), 290)) {
            if (ly > y + 80) {
                break;
            }
            g.drawString(font, l, x + 14, ly, 0xFF3A2414, false);
            ly += 10;
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
