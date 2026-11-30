package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import java.io.IOException;
import java.text.NumberFormat;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Writing one journal page. The left page is the text (cursor, selection, copy and paste, word
 * wrap from Minecraft's own multi-line editor); the right page shows the title, the character
 * count against the server's limit, the save state and the buttons.
 *
 * <p>Autosave: 1.5 s after the last keystroke, or every 10 s while typing non-stop, and always on
 * close. Every save goes through the offline queue (disk first), so nothing typed is lost even if
 * the game or connection dies mid-sentence. Text over the limit is never cut: it waits, flagged,
 * until the page is shortened.
 */
public final class JournalEditScreen extends Screen {

    private static final int BOOK_W = 340, BOOK_H = 210;
    private static final int INK = 0xFF3A2414, HEADING = 0xFF5E1E14, FADED = 0xFF7A5B3E, WARN = 0xFF8C1E14, OK = 0xFF2F5A3A;
    private static final long IDLE_MS = 1500, MAX_MS = 10_000;

    private final String tab;
    private final String title;
    private final String initialText;
    private String itemId;
    private int rev;
    private MultiLineEditBox box;
    private String savedText;
    private long lastEdit, firstDirty;
    private boolean dirty, trashArmed;
    private String status = "";

    /** @param existing the page to edit, or null for a new page */
    public JournalEditScreen(Messages.Entry existing, String tab) {
        super(Component.literal("Journal page"));
        this.tab = tab;
        if (existing != null) {
            itemId = existing.id();
            rev = existing.rev();
            initialText = existing.text() == null ? "" : existing.text();
            title = existing.meta() != null && existing.meta().has("title") ? existing.meta().get("title").getAsString() : null;
        } else {
            initialText = "";
            title = null;
        }
        savedText = initialText;
    }

    private int bx() {
        return (width - BOOK_W) / 2;
    }

    private int by() {
        return (height - BOOK_H) / 2;
    }

    @Override
    protected void init() {
        int x = bx(), y = by();
        String text = box == null ? initialText : box.getValue(); // survive a window resize
        box = MultiLineEditBox.builder()
                .setX(x + 16).setY(y + 14)
                .setShowBackground(false).setShowDecorations(true)
                .setTextColor(INK).setTextShadow(false).setCursorColor(INK)
                .setPlaceholder(Component.literal("Write here..."))
                .build(font, 146, 182, Component.literal("Journal page"));
        box.setValue(text);
        box.setValueListener(v -> {
            long now = System.currentTimeMillis();
            dirty = !v.equals(savedText);
            lastEdit = now;
            if (firstDirty == 0) {
                firstDirty = now;
            }
            trashArmed = false;
        });
        addRenderableWidget(box);
        setFocused(box);

        int rx = x + 182;
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(rx, y + 150, 138, 18).build());
        if (itemId != null) {
            addRenderableWidget(Button.builder(Component.literal(trashArmed ? "Click again to bin it" : "Move to Trash"), b -> {
                if (!trashArmed) {
                    trashArmed = true;
                    rebuildWidgets();
                    return;
                }
                try {
                    save(true);
                    LogClient.get().hide(itemId);
                    status = "Moved to the Trash. You can restore it from there.";
                } catch (IOException e) {
                    status = "Could not save: " + e.getMessage();
                }
                minecraft.setScreen(new LogBookScreen(tab));
            }).bounds(rx, y + 172, 138, 18).build());
        }
    }

    @Override
    public void tick() {
        if (!dirty) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastEdit >= IDLE_MS || now - firstDirty >= MAX_MS) {
            save(false);
        }
    }

    /** @param force save even when over the limit (on close: the server keeps it flagged, nothing is lost) */
    private void save(boolean force) {
        String text = box.getValue();
        int limit = LogClient.get().pageLimit();
        if (text.length() > limit && !force) {
            status = "Over the page limit. It will save once it is shorter.";
            return;
        }
        try {
            if (itemId == null) {
                if (text.isBlank()) {
                    return;
                }
                itemId = LogClient.get().createPage(tab, text);
                rev = 1;
                rebuildWidgets(); // the Trash button appears once the page exists
            } else if (!text.equals(savedText)) {
                LogClient.get().editPage(itemId, rev, text);
                rev++;
            }
            savedText = text;
            dirty = false;
            firstDirty = 0;
            status = LogClient.get().connected() ? "Saved" : "Saved here. It will sync when the server is reachable.";
        } catch (IOException e) {
            status = "Could not save locally: " + e.getMessage();
        }
    }

    @Override
    public void onClose() {
        if (dirty) {
            save(true);
        }
        minecraft.setScreen(new LogBookScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = bx(), y = by();
        if (LogClient.get().bundle().isActive()) {
            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/spread"), x, y, 0, 0, BOOK_W, BOOK_H, BOOK_W, BOOK_H);
        } else {
            g.fill(x, y, x + BOOK_W, y + BOOK_H, 0xFF5A2C18);
            g.fill(x + 8, y + 6, x + BOOK_W - 8, y + BOOK_H - 6, 0xFFE8D6AC);
        }
        int rx = x + 182, ry = y + 18;
        g.drawString(font, Component.literal(title != null ? title : itemId == null ? "A new page" : "Journal page"), rx, ry, HEADING, false);
        int len = box.getValue().length(), limit = LogClient.get().pageLimit();
        String count = NumberFormat.getIntegerInstance(Locale.US).format(len) + " / " + NumberFormat.getIntegerInstance(Locale.US).format(limit);
        int countColor = len > limit ? WARN : len > limit * 9 / 10 ? 0xFFB06A14 : FADED;
        g.drawString(font, Component.literal(count + " characters"), rx, ry + 16, countColor, false);
        if (len > limit) {
            wrap(g, "This page is " + (len - limit) + " characters too long. Nothing is cut: shorten it or carry on in a new page.", rx, ry + 30, WARN);
        } else if (len > limit * 9 / 10) {
            wrap(g, "Nearly full. Carry on in a new page soon.", rx, ry + 30, 0xFFB06A14);
        }
        String state = dirty ? "Writing..." : status;
        wrap(g, state, rx, ry + 70, dirty ? FADED : state.startsWith("Saved") ? OK : WARN);
        wrap(g, "Autosaves as you write. Esc or Done to return to the book.", rx, ry + 110, FADED);
        super.render(g, mouseX, mouseY, delta);
    }

    private void wrap(GuiGraphics g, String s, int x, int y, int color) {
        for (FormattedCharSequence l : font.split(Component.literal(s), 138)) {
            g.drawString(font, l, x, y, color, false);
            y += 10;
        }
    }
}
