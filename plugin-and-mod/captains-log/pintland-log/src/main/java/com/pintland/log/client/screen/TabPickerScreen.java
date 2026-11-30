package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.BookTabs;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * "Select tab for entry": shown whenever a photo or sketch is saved or left, so every picture lands
 * where the player means it to (it also always goes to the Gallery). Escape goes back to the
 * picture; "Throw it away" discards it.
 */
public final class TabPickerScreen extends Screen {

    private final Screen back;
    private final String suggested;
    private final Consumer<String> chosen;
    /** The picture is already in the Gallery: no throwing away here, and leaving keeps it there. */
    private final boolean saved;

    public TabPickerScreen(Screen back, String suggested, Consumer<String> chosen) {
        this(back, suggested, chosen, false);
    }

    public TabPickerScreen(Screen back, String suggested, Consumer<String> chosen, boolean saved) {
        super(Component.literal("Select tab for entry"));
        this.back = back;
        this.suggested = suggested;
        this.chosen = chosen;
        this.saved = saved;
    }

    private List<BookTabs.Tab> tabs() {
        return BookTabs.destinations().stream().filter(t -> !"photos".equals(t.id())).toList();
    }

    @Override
    protected void init() {
        List<BookTabs.Tab> tabs = tabs();
        int cols = 2, bw = 130, x0 = width / 2 - bw - 4, y0 = height / 2 - (tabs.size() / cols + 1) * 11 - 10;
        for (int i = 0; i < tabs.size(); i++) {
            BookTabs.Tab t = tabs.get(i);
            String label = (t.id().equals(suggested) ? "> " : "") + t.title();
            addRenderableWidget(Button.builder(Component.literal(label), b -> chosen.accept(t.id()))
                    .bounds(x0 + (i % cols) * (bw + 8), y0 + (i / cols) * 22, bw, 20).build());
        }
        int by = y0 + ((tabs.size() + 1) / cols) * 22 + 8;
        if (saved) {
            addRenderableWidget(Button.builder(Component.literal("Just the Gallery"), b -> chosen.accept("photos")).bounds(x0 + (bw + 8) / 2, by, bw, 20).build());
        } else {
            addRenderableWidget(Button.builder(Component.literal("Gallery only"), b -> chosen.accept("photos")).bounds(x0, by, bw, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Throw it away"), b -> chosen.accept(null)).bounds(x0 + bw + 8, by, bw, 20).build());
        }
    }

    @Override
    public void onClose() {
        if (saved) {
            chosen.accept("photos"); // it's in the Gallery already: leaving keeps it just there
        } else {
            minecraft.setScreen(back);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xC0201410);
        List<BookTabs.Tab> tabs = tabs();
        int y0 = height / 2 - (tabs.size() / 2 + 1) * 11 - 10;
        g.drawCenteredString(font, saved ? "Add it to a tab too?" : "Select tab for entry", width / 2, y0 - 26, 0xFFE6D6B4);
        g.drawCenteredString(font, saved ? "It's saved in your Gallery. It will go on the last page of the tab you pick."
                : "It will also be kept in your Gallery.", width / 2, y0 - 14, 0xFFB8A888);
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawCenteredString(font, n, width / 2, height - 14, 0xFFE0C890);
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
