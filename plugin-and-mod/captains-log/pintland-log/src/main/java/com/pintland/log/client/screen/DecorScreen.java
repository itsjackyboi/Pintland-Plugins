package com.pintland.log.client.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.ImageCache;
import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Decorate a page: pick a sticker (bundle art or one of your own designs), a stamp with words,
 * a strip of tape, or the item in your hand; set the angle and size; click where it goes. Each
 * placement is its own item in the log ("decor"), so it can be moved to the Trash and back like
 * anything else.
 */
public final class DecorScreen extends Screen {

    private record Choice(String kind, String ref, String label) {}

    private static final int PW = 138, PH = 172;
    private final Messages.Entry entry;
    private final String tab;
    private final List<Choice> choices = new ArrayList<>();
    private Choice selected;
    private int rot, size = 16;
    private EditBox stampText;

    public DecorScreen(Messages.Entry entry, String tab) {
        super(Component.literal("Decorate"));
        this.entry = entry;
        this.tab = tab;
    }

    private int px() {
        return width / 2 - 150;
    }

    private int py() {
        return (height - PH) / 2;
    }

    @Override
    protected void init() {
        choices.clear();
        for (JsonElement e : Cfg.arr(LogClient.get().config(), "stickers")) {
            choices.add(new Choice("sticker", e.getAsString(), null));
        }
        List<Messages.StickerOwned> owned = LogClient.get().stickers();
        if (owned != null) { // stickers collected from chests and fishing: placing one doesn't use it up
            for (Messages.StickerOwned st : owned) {
                if (st.count() > 0) {
                    choices.add(new Choice("sticker", st.texture(), null));
                }
            }
        }
        for (Messages.Cosmetic c : LogClient.get().cosmetics()) {
            if (c.owned() || "public".equals(c.status())) {
                choices.add(new Choice("cosmetic", c.id(), c.name()));
            }
        }
        choices.add(new Choice("tape", "tape", "Tape"));
        choices.add(new Choice("stamp", "stamp", "Stamp"));
        ItemStack held = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
        if (!held.isEmpty()) {
            choices.add(new Choice("item", BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), "Held item"));
        }
        if (selected == null && !choices.isEmpty()) {
            selected = choices.get(0);
        }
        int x = px() + PW + 20, y = py();
        for (int i = 0; i < choices.size(); i++) {
            Choice c = choices.get(i);
            String label = c.label() != null ? c.label() : "";
            addRenderableWidget(Button.builder(Component.literal((c == selected ? ">" : "") + label), b -> { selected = c; rebuildWidgets(); })
                    .bounds(x + (i % 6) * 24, y + (i / 6) * 24, c.label() == null ? 22 : 22, 22).build());
        }
        int by = y + ((choices.size() + 5) / 6) * 24 + 6;
        addRenderableWidget(Button.builder(Component.literal("Turn left"), b -> rot -= 15).bounds(x, by, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Turn right"), b -> rot += 15).bounds(x + 74, by, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Smaller"), b -> size = Math.max(8, size - 4)).bounds(x, by + 20, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Bigger"), b -> size = Math.min(48, size + 4)).bounds(x + 74, by + 20, 70, 18).build());
        stampText = new EditBox(font, x, by + 42, 144, 16, Component.literal("Stamp words"));
        stampText.setHint(Component.literal("words for a stamp"));
        stampText.setMaxLength(12);
        addRenderableWidget(stampText);
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(x, by + 64, 144, 18).build());
        Messages.StickerOwned peel = collected(selected);
        if (peel != null) {
            addRenderableWidget(Button.builder(Component.literal("Peel off " + peel.name() + " (" + peel.count() + ")"), b -> {
                LogClient.get().peelSticker(peel.id());
                LogClient.get().showNotice("Peeled off. It's an item in your inventory again, ready to trade.");
                selected = null;
                rebuildWidgets();
            }).bounds(x, by + 84, 144, 18).build());
        }
    }

    /** The collected sticker behind a choice, if it is one. */
    private static Messages.StickerOwned collected(Choice c) {
        List<Messages.StickerOwned> owned = LogClient.get().stickers();
        if (c == null || owned == null || !"sticker".equals(c.kind())) {
            return null;
        }
        return owned.stream().filter(st -> st.texture().equals(c.ref())).findFirst().orElse(null);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (super.mouseClicked(e, dbl)) {
            return true;
        }
        int x = (int) e.x() - px(), y = (int) e.y() - py();
        if (selected != null && x >= 0 && y >= 0 && x < PW && y < PH) {
            JsonObject meta = new JsonObject();
            meta.addProperty("page", entry.id());
            meta.addProperty("kind", selected.kind());
            meta.addProperty("ref", selected.ref());
            meta.addProperty("x", x);
            meta.addProperty("y", y);
            meta.addProperty("rot", rot);
            meta.addProperty("size", size);
            if ("stamp".equals(selected.kind())) {
                meta.addProperty("label", stampText.getValue().isBlank() ? "Pintland" : stampText.getValue());
            }
            try {
                LogClient.get().placeDecor(meta);
                if ("stamp".equals(selected.kind()) || "cosmetic".equals(selected.kind()) || "sticker".equals(selected.kind())) {
                    com.pintland.log.client.custom.Sounds.thunk(); // the thunk of a stamp, the pat of a sticker
                }
                LogClient.get().showNotice("Placed. Move it to the Trash from its page if you change your mind.");
            } catch (IOException ex) {
                LogClient.get().showNotice("Could not save locally: " + ex.getMessage());
            }
            onClose();
            return true;
        }
        return false;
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
        int x = px(), y = py();
        g.fill(x - 10, y - 10, x + PW + 190, y + PH + 10, 0xF0402818);
        g.fill(x, y, x + PW, y + PH, 0xFFE8D6AC);
        int ly = y + 4;
        String head = entry.meta() != null && entry.meta().has("title") ? entry.meta().get("title").getAsString() : entry.pintlandDate();
        g.drawString(font, head == null ? "" : head, x + 4, ly, 0xFF5E1E14, false);
        ly += 12;
        for (FormattedCharSequence l : font.split(Component.literal(entry.text() == null ? "[sketch]" : entry.text()), PW - 8)) {
            if (ly > y + PH - 10) {
                break;
            }
            g.drawString(font, l, x + 4, ly, 0x903A2414, false);
            ly += 10;
        }
        super.render(g, mouseX, mouseY, delta);
        // icons on the palette buttons
        int bx = x + PW + 20;
        for (int i = 0; i < choices.size(); i++) {
            drawChoice(g, choices.get(i), bx + (i % 6) * 24 + 11, y + (i / 6) * 24 + 11, 14, 0);
        }
        // preview under the mouse on the page
        if (selected != null && mouseX >= x && mouseY >= y && mouseX < x + PW && mouseY < y + PH) {
            drawChoice(g, selected, mouseX, mouseY, size, rot);
        }
        g.drawString(font, "Click on the page to place it", x, y + PH + 2, 0xFFE6D6B4, false);
    }

    private void drawChoice(GuiGraphics g, Choice c, int cx, int cy, int s, int degrees) {
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().rotate((float) Math.toRadians(degrees));
        switch (c.kind()) {
            case "tape" -> g.fill(-s, -3, s, 3, 0xB0E8E0C8);
            case "stamp" -> {
                g.fill(-s / 2, -s / 2, s / 2, -s / 2 + 1, 0xC08C1E14);
                g.fill(-s / 2, s / 2 - 1, s / 2, s / 2, 0xC08C1E14);
                g.fill(-s / 2, -s / 2, -s / 2 + 1, s / 2, 0xC08C1E14);
                g.fill(s / 2 - 1, -s / 2, s / 2, s / 2, 0xC08C1E14);
            }
            case "item" -> {
                g.pose().scale(s / 16f, s / 16f);
                g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(c.ref()))), -8, -8);
            }
            case "cosmetic" -> {
                Identifier tex = ImageCache.get().cosmetic(c.ref());
                if (tex != null) {
                    g.blit(RenderPipelines.GUI_TEXTURED, tex, -s / 2, -s / 2, 0, 0, s, s, s, s);
                }
            }
            default -> {
                if (LogClient.get().bundle().isActive()) {
                    g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture(c.ref()), -s / 2, -s / 2, 0, 0, s, s, s, s, 0xFF3A2414);
                }
            }
        }
        g.pose().popMatrix();
    }
}
