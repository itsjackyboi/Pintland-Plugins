package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

/**
 * K: pick one of the last chat lines you saw and save it to Quotes word for word. The list comes
 * from the server's own record, so a quote is always what was really said.
 */
public final class QuotePickerScreen extends Screen {

    private static final int W = 340, H = 210, PER_PAGE = 7;
    private int page;
    private String saved;

    public QuotePickerScreen() {
        super(Component.literal("Save a quote"));
    }

    public void linesChanged() {
        rebuildWidgets();
    }

    @Override
    protected void init() {
        if (saved == null && page == 0 && LogClient.get().quoteLines() == null) {
            LogClient.get().requestQuotes();
        }
        List<Messages.QuoteLine> lines = LogClient.get().quoteLines();
        int x = (width - W) / 2 + 20, y = (height - H) / 2 + 40;
        if (lines != null) {
            int from = page * PER_PAGE;
            for (int i = from; i < Math.min(lines.size(), from + PER_PAGE); i++) {
                Messages.QuoteLine l = lines.get(i);
                String label = l.who() + ": " + l.text();
                if (font.width(label) > 290) {
                    label = font.plainSubstrByWidth(label, 280) + "...";
                }
                addRenderableWidget(Button.builder(Component.literal(label), b -> {
                    LogClient.get().saveQuote(l.id());
                    saved = l.who() + ": " + l.text();
                    rebuildWidgets();
                }).bounds(x, y + (i - from) * 20, 300, 18).tooltip(Tooltip.create(Component.literal(l.text()))).build());
            }
            if (page > 0) {
                addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; rebuildWidgets(); })
                        .bounds(x, y + PER_PAGE * 20 + 4, 20, 18).build());
            }
            if ((page + 1) * PER_PAGE < lines.size()) {
                addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; rebuildWidgets(); })
                        .bounds(x + 280, y + PER_PAGE * 20 + 4, 20, 18).build());
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = (width - W) / 2, y = (height - H) / 2;
        if (LogClient.get().bundle().isActive()) {
            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/spread"), x, y, 0, 0, W, H, W, H);
        } else {
            g.fill(x, y, x + W, y + H, 0xFFE8D6AC);
        }
        g.drawString(font, Component.literal("Write down what was said"), x + 20, y + 18, 0xFF5E1E14, false);
        List<Messages.QuoteLine> lines = LogClient.get().quoteLines();
        String note = saved != null ? "Saved to your Quotes: " + saved
                : lines == null ? "Remembering what was said..."
                : lines.isEmpty() ? "Nobody has said anything worth writing down yet." : "Pick a line.";
        g.drawString(font, Component.literal(font.plainSubstrByWidth(note, 300)), x + 20, y + 28, saved != null ? 0xFF2F5A3A : 0xFF7A5B3E, false);
        super.render(g, mouseX, mouseY, delta);
    }
}
