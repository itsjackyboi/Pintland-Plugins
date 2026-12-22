package com.pintland.regiontool.client.screen;

import com.pintland.regiontool.client.SelectionTool;
import com.pintland.regiontool.client.ToolClient;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Messages;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The small prompt for a region id and priority, then Define or Redefine. The plugin runs
 * {@code /rg define} or {@code /rg redefine} as you, so WorldGuard's own permissions apply.
 *
 * <p>Changing the priority here re-checks overlaps straight away: neighbours are the regions with the
 * same priority, so picking a different one is how a region is nested inside another.
 */
public final class DefineScreen extends Screen {

    private final SelectionTool tool;
    private final int startPriority;
    private EditBox idBox, priorityBox;
    private Button defineButton, redefineButton;

    public DefineScreen(SelectionTool tool) {
        super(Component.literal("Define a region"));
        this.tool = tool;
        this.startPriority = tool.myPriority();
    }

    @Override
    protected void init() {
        int cx = width / 2, y = height / 2 - 70;
        idBox = new EditBox(font, cx - 100, y + 14, 200, 20, Component.literal("Region id"));
        idBox.setMaxLength(64);
        idBox.setFilter(s -> s.matches("[A-Za-z0-9_,'\\-+/]*"));
        idBox.setHint(Component.literal("for example example_town"));
        if (tool.editingId() != null) idBox.setValue(tool.editingId());
        idBox.setResponder(s -> updateButtons());
        addRenderableWidget(idBox);

        priorityBox = new EditBox(font, cx - 100, y + 52, 60, 20, Component.literal("Priority"));
        priorityBox.setMaxLength(6);
        priorityBox.setFilter(s -> s.matches("-?[0-9]*"));
        priorityBox.setValue(Integer.toString(tool.myPriority()));
        priorityBox.setResponder(s -> {
            Integer p = parsePriority();
            if (p != null) tool.previewPriority(p);
        });
        addRenderableWidget(priorityBox);

        defineButton = addRenderableWidget(Button.builder(Component.literal("Define"), b -> submit(false))
                .bounds(cx - 100, y + 130, 64, 20).build());
        redefineButton = addRenderableWidget(Button.builder(Component.literal("Redefine"), b -> submit(true))
                .bounds(cx - 32, y + 130, 64, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(cx + 36, y + 130, 64, 20).build());
        setInitialFocus(idBox);
        updateButtons();
    }

    private Integer parsePriority() {
        String v = priorityBox.getValue();
        if (v.isEmpty() || v.equals("-")) return null;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean exists(String id) {
        for (Messages.Region r : ToolClient.get().regions()) {
            if (r.id().equalsIgnoreCase(id)) return true;
        }
        return false;
    }

    private void updateButtons() {
        String id = idBox.getValue().trim();
        boolean ok = !id.isEmpty();
        defineButton.active = ok && !exists(id);
        redefineButton.active = ok; // it may be further away than the overlay knows about
    }

    private void submit(boolean redefine) {
        String id = idBox.getValue().trim();
        if (id.isEmpty()) return;
        Integer p = parsePriority();
        // a new region with priority 0 needs no priority step; anything else is set after the define
        tool.define(id, redefine, p);
        onClose();
    }

    @Override
    public void onClose() {
        Integer p = parsePriority();
        if (p == null) tool.previewPriority(startPriority);
        super.onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        int cx = width / 2, y = height / 2 - 70;
        g.drawCenteredString(font, title, cx, y - 14, 0xFFFFFFFF);
        g.drawString(font, "Region id", cx - 100, y + 3, 0xFFB8C4D0, false);
        g.drawString(font, "Priority", cx - 100, y + 41, 0xFFB8C4D0, false);
        Shape s = tool.shape();
        if (s != null) {
            g.drawString(font, (s.isPolygon() ? "Polygon, " + s.points().size() + " corners" : "Box") + ", "
                    + s.width() + " x " + s.height() + " x " + s.depth() + ", " + String.format("%,d", PolygonMath.columns(s)) + " blocks per layer",
                    cx - 32, y + 58, 0xFFB8C4D0, false);
        }
        List<Messages.Clash> clashes = tool.clashes();
        String status;
        int colour;
        if (!clashes.isEmpty()) {
            StringBuilder sb = new StringBuilder("At this priority it would share blocks with ");
            for (int i = 0; i < clashes.size(); i++) {
                if (i > 0) sb.append(i == clashes.size() - 1 ? " and " : ", ");
                sb.append(clashes.get(i).regionId());
            }
            sb.append(", so the server will refuse it. Open the editor to choose who keeps them, move the red parts, or pick a different priority.");
            status = sb.toString();
            colour = 0xFFFF6B6B;
        } else {
            status = "No overlap with neighbours at this priority. Regions with the same priority are neighbours and may not share blocks; "
                    + "a different priority nests one inside the other, and the higher number wins where they overlap.";
            colour = 0xFF7CFF8A;
        }
        int ly = y + 80;
        for (FormattedCharSequence line : font.split(Component.literal(status), 260)) {
            g.drawString(font, line, cx - 130, ly, colour, false);
            ly += font.lineHeight + 1;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
