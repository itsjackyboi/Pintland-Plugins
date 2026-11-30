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
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * "Who are you, sailor?" Shown the first time a player opens the book, once, before anything
 * else. Choosing is permanent (only an admin can undo it), so there is a confirm step. The
 * choices come from the server; the client never decides who someone is.
 */
public final class IdentityScreen extends Screen {

    // Laid out like the open book: the question on the left page, the Kings down the right page.
    private static final int PANEL_W = 340, PANEL_H = 210;
    private static final int LEFT_X = 20, RIGHT_X = 182, PAGE_Y = 18, PAGE_W = 138, PAGE_H = 172;
    private static final int INK = 0xFF3A2414, HEADING = 0xFF5E1E14, FADED = 0xFF7A5B3E, PARCHMENT = 0xFFE8D6AC;

    private Messages.ProfileChoice pending; // chosen, waiting for "yes, that's me"
    private boolean waiting;                // claim sent, waiting for the server

    public IdentityScreen() {
        super(Component.literal("Who are you?"));
    }

    /** New identity state or an error arrived from the server. */
    public void stateChanged() {
        waiting = false;
        rebuildWidgets();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int left() {
        return (width - PANEL_W) / 2;
    }

    private int top() {
        return (height - PANEL_H) / 2;
    }

    @Override
    protected void init() {
        Messages.IdentityState state = LogClient.get().identity();
        if (state == null || state.choices() == null) {
            return;
        }
        int x = left() + RIGHT_X, y = top() + PAGE_Y + 4, colW = PAGE_W;
        if (pending == null) {
            List<Messages.ProfileChoice> choices = state.choices();
            for (int i = 0; i < choices.size(); i++) {
                Messages.ProfileChoice c = choices.get(i);
                String label = c.taken() ? c.name() + " (claimed)" : c.name();
                Button b = Button.builder(Component.literal(label), btn -> choose(c))
                        .bounds(x, y + i * 22, colW, 20)
                        .tooltip(Tooltip.create(Component.literal(c.blurb() + (c.playedBy().isEmpty() ? "" : "\nPlayed by " + c.playedBy()))))
                        .build();
                b.active = !c.taken() && !waiting;
                addRenderableWidget(b);
            }
            Button sailor = Button.builder(Component.literal("A new sailor"),
                            btn -> choose(new Messages.ProfileChoice(Messages.IdentityClaim.NEW_SAILOR, "a new sailor", "", "", false)))
                    .bounds(x, y + choices.size() * 22 + 6, colW, 20)
                    .tooltip(Tooltip.create(Component.literal("Start with a blank journal.")))
                    .build();
            sailor.active = !waiting;
            addRenderableWidget(sailor);
        } else {
            Button yes = Button.builder(Component.literal(confirmLabel()), btn -> {
                waiting = true;
                LogClient.get().claimIdentity(pending.id());
                rebuildWidgets();
            }).bounds(x, top() + PAGE_Y + 60, colW, 20).build();
            yes.active = !waiting;
            addRenderableWidget(yes);
            addRenderableWidget(Button.builder(Component.literal("Back"), btn -> {
                pending = null;
                rebuildWidgets();
            }).bounds(x, top() + PAGE_Y + 86, colW, 20).build());
        }
    }

    private String confirmLabel() {
        if (Messages.IdentityClaim.NEW_SAILOR.equals(pending.id())) {
            return "Yes, I'm new";
        }
        String first = pending.name().split(" ")[0].replace("'", "");
        return "Yes, I'm " + first;
    }

    private void choose(Messages.ProfileChoice c) {
        pending = c;
        rebuildWidgets();
    }

    private Style hand() {
        if (!LogClient.get().bundle().isActive()) {
            return Style.EMPTY;
        }
        return Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("pintland_log", "hand_caveat")));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = left(), y = top();
        if (LogClient.get().bundle().isActive()) {
            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/spread"), x, y, 0, 0, PANEL_W, PANEL_H, 340, 210);
        } else {
            g.fill(x, y, x + PANEL_W, y + PANEL_H, PARCHMENT);
        }
        int textX = x + LEFT_X, w = PAGE_W;
        int mid = x + LEFT_X + PAGE_W / 2;
        Messages.IdentityState state = LogClient.get().identity();
        if (pending == null) {
            centered(g, "Who are you,", mid, y + PAGE_Y + 4, HEADING, 1.4f);
            centered(g, "sailor?", mid, y + PAGE_Y + 22, HEADING, 1.4f);
            line(g, "Pick your Liquor King, or start fresh as a new sailor with a blank journal.", textX, y + PAGE_Y + 48, w, INK);
            line(g, "Choose carefully: once your name is in the book, it stays there.", textX, y + PAGE_Y + 98, w, FADED);
        } else if (Messages.IdentityClaim.NEW_SAILOR.equals(pending.id())) {
            centered(g, "A new sailor?", mid, y + PAGE_Y + 4, HEADING, 1.4f);
            line(g, "You start with a blank journal, ready for your own story.", textX, y + PAGE_Y + 30, w, INK);
            line(g, "This choice is permanent. Only an admin can change it.", textX, y + PAGE_Y + 80, w, FADED);
        } else {
            centered(g, "Are you", mid, y + PAGE_Y + 4, HEADING, 1.4f);
            line(g, pending.name() + "?", textX, y + PAGE_Y + 24, w, HEADING);
            line(g, "Your journal opens on your Walk of Shame, with pages for every Concept and canon event.", textX, y + PAGE_Y + 44, w, INK);
            line(g, "This choice is permanent. Only an admin can change it.", textX, y + PAGE_Y + 106, w, FADED);
        }
        String error = LogClient.get().lastIdentityError();
        if (error != null) {
            line(g, error, textX, y + PAGE_Y + PAGE_H - 36, w, 0xFF8C1E14);
        } else if (waiting) {
            line(g, "Writing your name in the book...", textX, y + PAGE_Y + PAGE_H - 24, w, FADED);
        }
        if (state == null) {
            line(g, "Waiting for the server...", x + RIGHT_X, y + PAGE_Y + 4, PAGE_W, FADED);
        }
        super.render(g, mouseX, mouseY, delta);
    }

    private void centered(GuiGraphics g, String s, int cx, int y, int color, float scale) {
        Component c = Component.literal(s).withStyle(hand());
        g.pose().pushMatrix();
        g.pose().translate(cx, y);
        g.pose().scale(scale, scale);
        g.drawString(font, c, -font.width(c) / 2, 0, color, false);
        g.pose().popMatrix();
    }

    private void line(GuiGraphics g, String s, int x, int y, int w, int color) {
        for (FormattedCharSequence l : font.split(Component.literal(s).withStyle(hand()), w)) {
            g.drawString(font, l, x, y, color, false);
            y += 11;
        }
    }
}
