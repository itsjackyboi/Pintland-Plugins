package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.ImageCache;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.BookArt;
import com.pintland.log.client.custom.JournalStyle;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Palettes;
import com.pintland.log.common.Protocol;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

/**
 * Arrange mode: the open spread, with every block on it (each entry, its date, and any margin
 * notes) as a box you can drag anywhere, widen or narrow (the words rewrap), turn (the corner
 * handle; 15 degree steps, hold Shift for any angle), scale (scroll wheel), and bring forward or
 * send back ([ and ]). Add your own margin notes in any hand and ink. Saving keeps the page exactly
 * as you left it; entries written later flow around it. "Back to the template" puts the page in
 * the Trash as an arrangement, so the old layout can still be restored.
 */
public final class ArrangeScreen extends Screen {

    private static final int PW = 138, PH = 172;

    /** A block on a page. kind: entry, date or note. */
    private static final class Block {
        String kind;
        Messages.Entry entry;
        String text;
        String font;
        int color;
        int x, y, w, rot, scale = 100, z;
        int side; // 0 left page, 1 right page
    }

    private final String tab;
    private final List<Block> blocks = new ArrayList<>();
    private final JsonObject[] existing = new JsonObject[2];
    private final List<Messages.Entry>[] entries;
    private Block selected;
    private int dragMode; // 1 move, 2 width, 3 rotate
    private double dragDX, dragDY;
    private boolean snap = true, dirty;
    private EditBox noteText;
    private String noteValue = "";
    private int noteFont, noteInk;

    @SuppressWarnings("unchecked")
    public ArrangeScreen(String tab, LogBookScreen.SpreadContents spread) {
        super(Component.literal("Arrange"));
        this.tab = tab;
        this.entries = new List[] {spread.left(), spread.right()};
        existing[0] = spread.leftArrangement();
        existing[1] = spread.rightArrangement();
        for (int side = 0; side < 2; side++) {
            if (existing[side] != null) {
                load(existing[side], entries[side], side);
            } else {
                autoPlace(entries[side], side);
            }
        }
    }

    private void load(JsonObject am, List<Messages.Entry> list, int side) {
        for (JsonElement el : Cfg.arr(am, "blocks")) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject o = el.getAsJsonObject();
            Block b = new Block();
            b.kind = Cfg.s(o, "kind", "entry");
            b.side = side;
            b.x = Cfg.i(o, "x", 0);
            b.y = Cfg.i(o, "y", 0);
            b.w = Cfg.i(o, "w", PW);
            b.rot = Cfg.i(o, "rot", 0);
            b.scale = Cfg.i(o, "scale", 100);
            b.z = Cfg.i(o, "z", 0);
            if ("note".equals(b.kind)) {
                b.text = Cfg.s(o, "text", "");
                b.font = Cfg.s(o, "font", "caveat");
                b.color = Cfg.color(o, "color", 0xFF3A2414);
            } else {
                String id = Cfg.s(o, "entry", "");
                b.entry = list.stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
                if (b.entry == null) {
                    continue;
                }
                if ("date".equals(Cfg.s(o, "part", ""))) {
                    b.kind = "date";
                }
            }
            blocks.add(b);
        }
        // entries that arrived after the page was arranged join at the bottom
        for (Messages.Entry e : list) {
            if (blocks.stream().noneMatch(b -> b.entry != null && b.entry.id().equals(e.id()) && "entry".equals(b.kind))) {
                Block b = entryBlock(e, side, 0);
                b.y = PH - 30;
                blocks.add(b);
            }
        }
    }

    private void autoPlace(List<Messages.Entry> list, int side) {
        int y = 0;
        for (Messages.Entry e : list) {
            if (blocks.stream().anyMatch(b -> b.entry == e)) {
                continue; // an entry running over both pages starts on the first
            }
            Block b = entryBlock(e, side, y);
            blocks.add(b);
            y += estimateHeight(b) + 6;
        }
    }

    private Block entryBlock(Messages.Entry e, int side, int y) {
        Block b = new Block();
        b.kind = "entry";
        b.entry = e;
        b.side = side;
        b.x = 0;
        b.y = Math.min(y, PH - 20);
        b.w = PW;
        return b;
    }

    private int estimateHeight(Block b) {
        if ("note".equals(b.kind) || "date".equals(b.kind)) {
            return Math.max(12, font.split(Component.literal(label(b)), Math.max(20, b.w)).size() * 12);
        }
        JsonObject m = b.entry.meta() == null ? new JsonObject() : b.entry.meta();
        if (Cfg.b(m, "image", false)) {
            int iw = Cfg.i(m, "w", 256), ih = Cfg.i(m, "h", 192);
            return 14 + (int) (ih * Math.min(1f, b.w / (float) iw));
        }
        int lines = font.split(Component.literal(label(b)), Math.max(20, b.w - 24)).size();
        return 14 + lines * 12;
    }

    private String label(Block b) {
        return switch (b.kind) {
            case "note" -> b.text;
            case "date" -> Objects.requireNonNullElse(b.entry.pintlandDate(), "");
            default -> {
                JsonObject m = b.entry.meta() == null ? new JsonObject() : b.entry.meta();
                String t = Cfg.s(m, "title", "");
                String body = Objects.requireNonNullElse(b.entry.text(), "");
                yield t.isEmpty() ? body : t + (body.isEmpty() ? "" : ": " + body);
            }
        };
    }

    // ---- geometry: two pages side by side, scaled to fit -----------------------------------------

    private float s() {
        return Math.min(2f, Math.min((width - 40) / (PW * 2f + 30), (height - 70) / (float) PH));
    }

    private int pageX(int side) {
        float s = s();
        int total = (int) ((PW * 2 + 30) * s);
        return (width - total) / 2 + (side == 1 ? (int) ((PW + 30) * s) : 0);
    }

    private int pageY() {
        return 34;
    }

    @Override
    protected void init() {
        int by = height - 30;
        addRenderableWidget(Button.builder(Component.literal("Save the page"), b -> save()).bounds(4, by, 90, 18).build());
        addRenderableWidget(Button.builder(Component.literal(snap ? "Snap to lines: on" : "Snap to lines: off"), b -> { snap = !snap; rebuildWidgets(); })
                .bounds(98, by, 110, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Back to the template"), b -> reset()).bounds(212, by, 120, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(width - 64, by, 60, 18).build());
        noteText = new EditBox(font, 4, 6, 150, 16, Component.literal("Note"));
        noteText.setHint(Component.literal("a margin note..."));
        noteText.setMaxLength(120);
        noteText.setValue(noteValue);
        noteText.setResponder(v -> noteValue = v);
        addRenderableWidget(noteText);
        List<JsonObject> hands = hands();
        addRenderableWidget(Button.builder(Component.literal(hands.isEmpty() ? "Hand" : Cfg.s(hands.get(noteFont % hands.size()), "name", "Hand")), b -> {
            noteFont++;
            rebuildWidgets();
        }).bounds(158, 6, 90, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Ink"), b -> noteInk = (noteInk + 1) % (Palettes.INKS.length + Palettes.DYES.length)).bounds(252, 6, 30, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Add note"), b -> addNote()).bounds(286, 6, 60, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Date block"), b -> addDate()).bounds(350, 6, 66, 16).build());
    }

    private List<JsonObject> hands() {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : Cfg.arr(LogClient.get().config(), "fonts.hands")) {
            if (e.isJsonObject()) {
                out.add(e.getAsJsonObject());
            }
        }
        return out;
    }

    private int inkColor() {
        return noteInk < Palettes.INKS.length ? Palettes.INKS[noteInk] : Palettes.DYES[noteInk - Palettes.INKS.length];
    }

    private void addNote() {
        if (noteValue.isBlank()) {
            return;
        }
        List<JsonObject> hands = hands();
        Block b = new Block();
        b.kind = "note";
        b.text = noteValue.strip();
        b.font = hands.isEmpty() ? "caveat" : Cfg.s(hands.get(noteFont % hands.size()), "id", "caveat");
        b.color = inkColor();
        b.side = selected != null ? selected.side : 0;
        b.x = 10;
        b.y = 10;
        b.w = 90;
        b.rot = -5;
        b.z = 10;
        blocks.add(b);
        selected = b;
        noteValue = "";
        noteText.setValue("");
        dirty = true;
    }

    private void addDate() {
        if (selected == null || selected.entry == null) {
            LogClient.get().showNotice("Click an entry first, then add its date.");
            return;
        }
        Block b = new Block();
        b.kind = "date";
        b.entry = selected.entry;
        b.side = selected.side;
        b.x = selected.x;
        b.y = Math.max(0, selected.y - 12);
        b.w = PW;
        blocks.add(b);
        selected = b;
        dirty = true;
    }

    // ---- input ---------------------------------------------------------------------------------

    /** Block-local hit test, honouring rotation and scale. Returns 0 none, 1 body, 2 width handle, 3 rotate handle. */
    private int hit(Block b, double mx, double my) {
        float s = s();
        double px = (mx - pageX(b.side)) / s, py = (my - pageY()) / s;
        double dx = px - b.x, dy = py - b.y;
        double a = -Math.toRadians(b.rot);
        double lx = (dx * Math.cos(a) - dy * Math.sin(a)) / (b.scale / 100.0), ly = (dx * Math.sin(a) + dy * Math.cos(a)) / (b.scale / 100.0);
        int h = estimateHeight(b);
        if (Math.abs(lx - b.w) < 4 && Math.abs(ly) < 4) {
            return 3;
        }
        if (Math.abs(lx - b.w) < 3 && ly > 4 && ly < h) {
            return 2;
        }
        return lx >= 0 && lx < b.w && ly >= 0 && ly < h ? 1 : 0;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (super.mouseClicked(e, dbl)) {
            return true;
        }
        List<Block> order = new ArrayList<>(blocks);
        order.sort((a, b) -> Integer.compare(b.z, a.z)); // top first
        for (Block b : order) {
            int h = hit(b, e.x(), e.y());
            if (h > 0) {
                selected = b;
                dragMode = h;
                float s = s();
                dragDX = (e.x() - pageX(b.side)) / s - b.x;
                dragDY = (e.y() - pageY()) / s - b.y;
                return true;
            }
        }
        selected = null;
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (selected == null || dragMode == 0) {
            return super.mouseDragged(e, dx, dy);
        }
        float s = s();
        // dragging across the gutter moves the block to the other page
        int side = e.x() > (pageX(0) + PW * s + pageX(1)) / 2 ? 1 : 0;
        double px = (e.x() - pageX(side)) / s, py = (e.y() - pageY()) / s;
        boolean shift = (e.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
        switch (dragMode) {
            case 1 -> {
                selected.side = side;
                selected.x = (int) Math.round(px - dragDX);
                int ny = (int) Math.round(py - dragDY);
                selected.y = snap ? Math.round(ny / 12f) * 12 : ny;
            }
            case 2 -> selected.w = Math.max(24, Math.min(PW * 2, (int) Math.round(px - selected.x)));
            case 3 -> {
                double ang = Math.toDegrees(Math.atan2(py - selected.y, px - selected.x));
                int r = (int) Math.round(ang);
                selected.rot = shift ? r : Math.round(r / 15f) * 15;
            }
            default -> { }
        }
        dirty = true;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        dragMode = 0;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (selected != null) {
            selected.scale = Math.max(40, Math.min(250, selected.scale + (sy > 0 ? 10 : -10)));
            dirty = true;
            return true;
        }
        return super.mouseScrolled(x, y, sx, sy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (noteText.isFocused()) {
            return super.keyPressed(event);
        }
        if (selected != null) {
            switch (event.key()) {
                case GLFW.GLFW_KEY_RIGHT_BRACKET -> {
                    selected.z++;
                    dirty = true;
                    return true;
                }
                case GLFW.GLFW_KEY_LEFT_BRACKET -> {
                    selected.z--;
                    dirty = true;
                    return true;
                }
                case GLFW.GLFW_KEY_DELETE, GLFW.GLFW_KEY_BACKSPACE -> {
                    if (!"entry".equals(selected.kind)) { // entries stay; notes and date blocks can go
                        blocks.remove(selected);
                        selected = null;
                        dirty = true;
                    }
                    return true;
                }
                default -> { }
            }
        }
        return super.keyPressed(event);
    }

    /** Development autopilot: move, turn, widen and shrink a block, then add a margin note. */
    public void autopilotDemo() {
        if (!blocks.isEmpty()) {
            Block b = blocks.get(0);
            b.x = 14;
            b.y = 30;
            b.rot = -8;
            b.w = 110;
            b.scale = 90;
            if (blocks.size() > 1) {
                Block c = blocks.get(1);
                c.side = 1;
                c.x = 4;
                c.y = 10;
                c.rot = 6;
            }
        }
        noteValue = "Where it all began!";
        addNote();
        selected.y = 140;
        selected.x = 60;
    }

    // ---- saving --------------------------------------------------------------------------------

    private void save() {
        LogClient lc = LogClient.get();
        try {
            for (int side = 0; side < 2; side++) {
                int sd = side;
                List<Block> mine = blocks.stream().filter(b -> b.side == sd).toList();
                List<Messages.Entry> pageEntries = new ArrayList<>();
                for (Messages.Entry e : entries[0]) {
                    if (mine.stream().anyMatch(b -> b.entry == e)) {
                        pageEntries.add(e);
                    }
                }
                for (Messages.Entry e : entries[1]) {
                    if (mine.stream().anyMatch(b -> b.entry == e) && !pageEntries.contains(e)) {
                        pageEntries.add(e);
                    }
                }
                if (pageEntries.isEmpty()) {
                    if (existing[side] != null) {
                        lc.hide(Cfg.s(existing[side], "_id", ""));
                    }
                    continue;
                }
                JsonObject doc = new JsonObject();
                doc.addProperty("tab", tab);
                doc.addProperty("anchor", pageEntries.get(0).id());
                JsonArray ids = new JsonArray();
                pageEntries.forEach(e -> ids.add(e.id()));
                doc.add("entries", ids);
                JsonArray arr = new JsonArray();
                for (Block b : mine) {
                    JsonObject o = new JsonObject();
                    o.addProperty("kind", "date".equals(b.kind) ? "entry" : b.kind);
                    if (b.entry != null) {
                        o.addProperty("entry", b.entry.id());
                    }
                    if ("date".equals(b.kind)) {
                        o.addProperty("part", "date");
                    }
                    if ("note".equals(b.kind)) {
                        o.addProperty("text", b.text);
                        o.addProperty("font", b.font);
                        o.addProperty("color", JournalStyle.hex(b.color));
                    }
                    o.addProperty("x", b.x);
                    o.addProperty("y", b.y);
                    o.addProperty("w", b.w);
                    o.addProperty("rot", b.rot);
                    o.addProperty("scale", b.scale);
                    o.addProperty("z", b.z);
                    arr.add(o);
                }
                doc.add("blocks", arr);
                if (existing[side] != null && existing[side].has("_id")) {
                    lc.editItem(existing[side].get("_id").getAsString(), Cfg.i(existing[side], "_rev", 1), Protocol.TAB_LAYOUT,
                            Protocol.TYPE_ARRANGEMENT, doc.toString());
                } else {
                    String id = java.util.UUID.randomUUID().toString();
                    lc.submit(new Messages.Op(java.util.UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(), id, Protocol.TAB_LAYOUT,
                            Protocol.TYPE_ARRANGEMENT, null, doc.toString(), System.currentTimeMillis()));
                }
            }
            lc.showNotice("Page arranged. New entries will flow around it.");
        } catch (IOException e) {
            lc.showNotice("Could not save locally: " + e.getMessage());
        }
        dirty = false;
        minecraft.setScreen(new LogBookScreen(tab));
    }

    private void reset() {
        try {
            for (JsonObject am : existing) {
                if (am != null && am.has("_id")) {
                    LogClient.get().hide(am.get("_id").getAsString());
                }
            }
            LogClient.get().showNotice("Back to the template. The arrangement is in the Trash if you want it again.");
        } catch (IOException e) {
            LogClient.get().showNotice("Could not save locally: " + e.getMessage());
        }
        minecraft.setScreen(new LogBookScreen(tab));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new LogBookScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- drawing -------------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0201410);
        JournalStyle st = JournalStyle.current();
        float s = s();
        for (int side = 0; side < 2; side++) {
            int px = pageX(side), py = pageY();
            g.pose().pushMatrix();
            g.pose().translate(px, py);
            g.pose().scale(s, s);
            BookArt.drawPaper(g, st, tab, -6, -6, PW + 6, PH + 6, 0, 0, 12, LogClient.get().bundle().isActive());
            g.pose().popMatrix();
        }
        List<Block> order = new ArrayList<>(blocks);
        order.sort(java.util.Comparator.comparingInt(b -> b.z));
        for (Block b : order) {
            drawBlock(g, st, b, b == selected);
        }
        super.render(g, mouseX, mouseY, delta);
        g.drawString(font, "Drag to move. Right edge: width. Top-right dot: turn (Shift: any angle). Scroll: size. [ ]: order. Delete: remove a note.",
                4, height - 44, 0xFFB8A888, false);
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawString(font, n, 4, 24, 0xFFE0C890, false);
        }
    }

    private void drawBlock(GuiGraphics g, JournalStyle st, Block b, boolean sel) {
        float s = s();
        g.pose().pushMatrix();
        g.pose().translate(pageX(b.side), pageY());
        g.pose().scale(s, s);
        g.pose().translate(b.x, b.y);
        g.pose().rotate((float) Math.toRadians(b.rot));
        g.pose().scale(b.scale / 100f, b.scale / 100f);
        int h = estimateHeight(b);
        JsonObject m = b.entry == null || b.entry.meta() == null ? new JsonObject() : b.entry.meta();
        if ("entry".equals(b.kind) && Cfg.b(m, "image", false)) {
            String ref = m.has("ref") ? m.get("ref").getAsString() : b.entry.id();
            int rev = m.has("ref") ? Cfg.i(m, "refRev", 0) : b.entry.rev();
            Identifier tex = ImageCache.get().texture(ref, rev);
            int iw = Cfg.i(m, "w", 256), ih = Cfg.i(m, "h", 192);
            int dw = Math.min(b.w, iw), dh = (int) (ih * (dw / (float) iw));
            g.drawString(font, Component.literal(Cfg.s(m, "title", "")).withStyle(hand(st, st.hand())), 0, 0, 0xFF5E1E14, false);
            if (tex != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 12, 0, 0, dw, dh, dw, dh);
            }
        } else {
            JournalStyle.Element el = "note".equals(b.kind) ? new JournalStyle.Element(b.font, b.color, 1f, false, "left")
                    : "date".equals(b.kind) ? st.element("date", 0xFF5E1E14) : st.element("entry-text", 0xFF3A2414);
            int ly = 0;
            for (FormattedCharSequence l : font.split(Component.literal(label(b)).withStyle(hand(st, el.font())), Math.max(20, b.w))) {
                g.drawString(font, l, 0, ly, el.color(), false);
                ly += 12;
            }
        }
        int outline = sel ? 0xFFB02E26 : 0x40402010;
        g.fill(-1, -1, b.w + 1, 0, outline);
        g.fill(-1, h, b.w + 1, h + 1, outline);
        g.fill(-1, -1, 0, h + 1, outline);
        g.fill(b.w, -1, b.w + 1, h + 1, outline);
        if (sel) {
            g.fill(b.w - 2, h / 2 - 4, b.w + 2, h / 2 + 4, 0xFFB02E26);
            g.fill(b.w - 2, -2, b.w + 3, 3, 0xFF1F3F6B);
        }
        g.pose().popMatrix();
    }

    private Style hand(JournalStyle st, String handId) {
        return LogClient.get().bundle().isActive()
                ? Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(st.fontFor(handId)))) : Style.EMPTY;
    }
}
