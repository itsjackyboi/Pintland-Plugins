package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.Sounds;
import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * A quick note over the game: one line (or a snapshot) straight into the Scratch Pad, without
 * opening the book. Enter saves; Escape closes. Saved through the offline queue like any page.
 */
public final class QuickNoteScreen extends Screen {

    private EditBox box;

    public QuickNoteScreen() {
        super(Component.literal("Quick note"));
    }

    @Override
    protected void init() {
        int w = Math.min(320, width - 40), x = (width - w) / 2, y = height / 2 - 20;
        box = new EditBox(font, x, y, w, 18, Component.literal("Note"));
        box.setHint(Component.literal("Jot it down before you forget..."));
        box.setMaxLength(400);
        box.setResponder(v -> Sounds.scratch());
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(Component.literal("Save to Scratch Pad"), b -> save()).bounds(x, y + 24, w / 2 - 2, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Quick photo"), b -> {
            minecraft.setScreen(null);
            ViewfinderScreen.open(scratchPad());
        }).bounds(x + w / 2 + 2, y + 24, w / 2 - 2, 18).build());
    }

    /** The Scratch Pad, or wherever its pages went if the player deleted it. */
    private static String scratchPad() {
        com.pintland.log.client.custom.BookTabs.Tab t = com.pintland.log.client.custom.BookTabs.get("quotes");
        if (t != null && t.removed()) {
            return t.into() != null ? t.into() : "journal";
        }
        return "quotes";
    }

    private void save() {
        String text = box.getValue().strip();
        if (!text.isEmpty()) {
            try {
                LogClient.get().createPage(scratchPad(), text);
                LogClient.get().showNotice("Jotted down in your Scratch Pad.");
                LogClient.get().scrapEvent("quick-notes", java.util.UUID.randomUUID().toString());
            } catch (IOException e) {
                LogClient.get().showNotice("Could not save locally: " + e.getMessage());
            }
        }
        onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.key() == GLFW.GLFW_KEY_ENTER || e.key() == GLFW.GLFW_KEY_KP_ENTER) {
            save();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int w = Math.min(320, width - 40), x = (width - w) / 2, y = height / 2 - 20;
        g.fill(x - 8, y - 22, x + w + 8, y + 50, 0xE0402818);
        g.drawString(font, "Quick note (Scratch Pad)", x, y - 14, 0xFFE6D6B4, false);
        super.render(g, mouseX, mouseY, delta);
    }
}
