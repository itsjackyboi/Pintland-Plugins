package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Ship's logs: found a crew, invite hands, accept invitations, pick which crew's log to read. */
public final class CrewScreen extends Screen {

    private final String tab;
    private EditBox name, invitee;

    public CrewScreen(String tab) {
        super(Component.literal("Ship's log"));
        this.tab = tab;
    }

    @Override
    protected void init() {
        LogClient lc = LogClient.get();
        int x = width / 2 - 150, y = height / 2 - 90;
        int row = 0;
        for (Messages.CrewInfo c : lc.crews()) {
            if (row >= 5) {
                break;
            }
            if (c.invited()) {
                addRenderableWidget(Button.builder(Component.literal("Join " + c.name()), b -> lc.crewAction("join", c.id(), null, null))
                        .bounds(x, y + row * 22, 300, 20).build());
            } else {
                boolean sel = c.id().equals(lc.selectedCrew());
                addRenderableWidget(Button.builder(Component.literal((sel ? "> " : "") + c.name() + " (" + c.members().size() + " aboard)"), b -> {
                    lc.selectCrew(c.id());
                    minecraft.setScreen(new LogBookScreen("crew"));
                }).bounds(x, y + row * 22, 230, 20).build());
                addRenderableWidget(Button.builder(Component.literal("Leave"), b -> lc.crewAction("leave", c.id(), null, null))
                        .bounds(x + 235, y + row * 22, 65, 20).build());
            }
            row++;
        }
        int fy = y + 5 * 22 + 6;
        name = new EditBox(font, x, fy, 150, 18, Component.literal("Crew name"));
        name.setHint(Component.literal("new crew's name"));
        name.setMaxLength(32);
        addRenderableWidget(name);
        addRenderableWidget(Button.builder(Component.literal("Found a crew"), b -> {
            lc.crewAction("create", null, name.getValue(), null);
            name.setValue("");
        }).bounds(x + 155, fy - 1, 145, 20).build());
        invitee = new EditBox(font, x, fy + 24, 150, 18, Component.literal("Player"));
        invitee.setHint(Component.literal("player to invite"));
        addRenderableWidget(invitee);
        addRenderableWidget(Button.builder(Component.literal("Invite to selected crew"), b -> {
            if (lc.selectedCrew() != null && !invitee.getValue().isBlank()) {
                lc.crewAction("invite", lc.selectedCrew(), null, invitee.getValue().strip());
                invitee.setValue("");
            }
        }).bounds(x + 155, fy + 23, 145, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(x, fy + 50, 300, 20).build());
    }

    /** Called when the server sends a new crew list. */
    public void crewsChanged() {
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new LogBookScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = width / 2 - 160, y = height / 2 - 112;
        g.fill(x, y, x + 320, y + 260, 0xF0402818);
        g.drawCenteredString(font, "Ship's logs: one book a whole crew can write in", width / 2, y + 8, 0xFFE6D6B4);
        if (LogClient.get().crews().isEmpty()) {
            g.drawCenteredString(font, "No crews yet. Found one below.", width / 2, y + 40, 0xFFB0A080);
        }
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawCenteredString(font, n, width / 2, y + 246, 0xFFE0C890);
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
