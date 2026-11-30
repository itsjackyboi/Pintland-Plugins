package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.BookArt;
import com.pintland.log.client.custom.BookTabs;
import com.pintland.log.client.custom.JournalStyle;
import com.pintland.log.common.Palettes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/**
 * Journal Style: everything about how the book looks, with a live preview. Categories down the
 * left, choices in the middle, the book on the right. Every change is saved as a new revision of
 * the player's style document (the server keeps them all), Undo steps back through this visit, and
 * looks can be saved under a name to come back to.
 */
public final class StyleScreen extends Screen {

    private static final String[] CATS = {"Presets", "Cover", "Paper", "Writing", "Pages", "Pictures", "Dates", "Effects"};
    private static final String[] ELEMENTS = {"page-title", "chapter", "title", "subtitle", "date", "entry-text", "quote", "gm", "caption", "margin-note", "label"};
    private static final String[] ELEMENT_NAMES = {"Page titles", "Chapter heads", "Titles", "Subtitles", "Dates", "Entries", "Quotes", "GM notes", "Captions", "Margin notes", "Small labels"};
    private static final String[][] EFFECTS = {{"nausea-smudge", "Ink smudges when drunk"}, {"water-stain", "Water stains after swimming"},
            {"blood-spots", "Blood after heavy hits"}, {"ale-rings", "Ale rings"}, {"aging", "Pages yellow with age"}, {"stamps", "Passport stamps"}};

    private final String tab;
    private int cat;
    private int element = 2;
    private String pageTab;
    private JsonObject doc;
    private final Deque<JsonObject> history = new ArrayDeque<>();
    private EditBox nameBox, titleBox;
    private String nameText = "";

    public StyleScreen(String tab) {
        super(Component.literal("Journal Style"));
        this.tab = tab;
        this.pageTab = tab == null || "search".equals(tab) ? "journal" : tab;
        this.doc = JournalStyle.current().editable();
    }

    private void change(Runnable r) {
        history.push(doc.deepCopy());
        if (history.size() > 50) {
            history.removeLast();
        }
        r.run();
        JournalStyle.save(doc);
        LogClient.get().scrapEvent("style-changed", "style");
        rebuildWidgets();
    }

    private List<JsonObject> catalog(String list) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : JournalStyle.arr(LogClient.get().config(), "styles", list)) {
            if (e.isJsonObject()) {
                out.add(e.getAsJsonObject());
            }
        }
        return out;
    }

    private List<JsonObject> list(String path) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : Cfg.arr(LogClient.get().config(), path)) {
            if (e.isJsonObject()) {
                out.add(e.getAsJsonObject());
            }
        }
        return out;
    }

    private String get(String key, String def) {
        return doc.has(key) && doc.get(key).isJsonPrimitive() ? doc.get(key).getAsString() : def;
    }

    /** Cycle a key through catalog ids, returning a button. */
    private void cycle(int x, int y, int w, String label, String key, List<JsonObject> options, String def) {
        String cur = get(key, def);
        String name = cur;
        int idx = 0;
        for (int i = 0; i < options.size(); i++) {
            if (cur.equals(Cfg.s(options.get(i), "id", ""))) {
                idx = i;
                name = Cfg.s(options.get(i), "name", cur);
            }
        }
        int next = options.isEmpty() ? 0 : (idx + 1) % options.size(), prev = options.isEmpty() ? 0 : (idx + options.size() - 1) % options.size();
        addRenderableWidget(Button.builder(Component.literal("<"), b -> change(() -> set(key, Cfg.s(options.get(prev), "id", def))))
                .bounds(x, y, 14, 18).build());
        addRenderableWidget(Button.builder(Component.literal(label.isEmpty() ? name : label + ": " + name), b -> change(() -> set(key, Cfg.s(options.get(next), "id", def))))
                .bounds(x + 16, y, w - 32, 18).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> change(() -> set(key, Cfg.s(options.get(next), "id", def))))
                .bounds(x + w - 14, y, 14, 18).build());
    }

    private void set(String key, String value) {
        doc.addProperty(key, value);
        if ("corner".equals(key)) { // new metal: copper starts bright, and needs waxing again
            doc.addProperty("corner-since", System.currentTimeMillis());
            doc.remove("waxed");
        }
    }

    /** A per-tab key such as paper or ruling, for {@link #pageTab}. */
    private void cyclePerTab(int x, int y, int w, String label, String key, List<JsonObject> options, String def) {
        JsonObject per = doc.has(key) && doc.get(key).isJsonObject() ? doc.getAsJsonObject(key) : new JsonObject();
        String cur = per.has(pageTab) ? per.get(pageTab).getAsString() : per.has("default") ? per.get("default").getAsString() : def;
        int idx = 0;
        String name = cur;
        for (int i = 0; i < options.size(); i++) {
            if (cur.equals(Cfg.s(options.get(i), "id", ""))) {
                idx = i;
                name = Cfg.s(options.get(i), "name", cur);
            }
        }
        int next = options.isEmpty() ? 0 : (idx + 1) % options.size();
        addRenderableWidget(Button.builder(Component.literal(label + " (" + tabName(pageTab) + "): " + name), b -> change(() -> {
            JsonObject p = doc.has(key) && doc.get(key).isJsonObject() ? doc.getAsJsonObject(key) : new JsonObject();
            p.addProperty(pageTab, Cfg.s(options.get(next), "id", def));
            doc.add(key, p);
        })).bounds(x, y, w - 52, 18).build());
        addRenderableWidget(Button.builder(Component.literal("All tabs"), b -> change(() -> {
            JsonObject p = new JsonObject();
            p.addProperty("default", cur);
            doc.add(key, p);
        })).bounds(x + w - 50, y, 50, 18).build());
    }

    private String tabName(String id) {
        BookTabs.Tab t = BookTabs.get(id);
        return t == null ? id : t.title();
    }

    private void tabPicker(int x, int y, int w) {
        List<BookTabs.Tab> tabs = BookTabs.destinations();
        addRenderableWidget(Button.builder(Component.literal("For tab: " + tabName(pageTab)), b -> {
            int i = 0;
            for (int k = 0; k < tabs.size(); k++) {
                if (tabs.get(k).id().equals(pageTab)) {
                    i = k;
                }
            }
            pageTab = tabs.isEmpty() ? pageTab : tabs.get((i + 1) % tabs.size()).id();
            rebuildWidgets();
        }).bounds(x, y, w, 18).build());
    }

    private void toggle(int x, int y, int w, String label, String key, boolean def) {
        boolean on = doc.has(key) ? doc.get(key).getAsBoolean() : def;
        addRenderableWidget(Button.builder(Component.literal(label + ": " + (on ? "on" : "off")), b -> change(() -> doc.addProperty(key, !on)))
                .bounds(x, y, w, 18).build());
    }

    @Override
    protected void init() {
        for (int i = 0; i < CATS.length; i++) {
            int k = i;
            addRenderableWidget(Button.builder(Component.literal((cat == i ? "> " : "") + CATS[i]), b -> { cat = k; rebuildWidgets(); })
                    .bounds(8, 30 + i * 20, 70, 18).build());
        }
        addRenderableWidget(Button.builder(Component.literal("Undo"), b -> {
            if (!history.isEmpty()) {
                doc = history.pop();
                JournalStyle.save(doc);
                rebuildWidgets();
            }
        }).bounds(8, 30 + CATS.length * 20 + 6, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(8, height - 26, 70, 18).build());

        int x = 86, y = 30, w = Math.min(190, width / 2 - 90);
        switch (CATS[cat]) {
            case "Presets" -> {
                int row = 0;
                for (JsonObject p : list("presets")) {
                    JsonObject style = Cfg.obj(p, "style");
                    addRenderableWidget(Button.builder(Component.literal(Cfg.s(p, "name", "Preset")), b -> change(() -> applyPreset(style)))
                            .bounds(x, y + row++ * 20, w, 18).build());
                }
                JsonArray mine = doc.has("my-presets") && doc.get("my-presets").isJsonArray() ? doc.getAsJsonArray("my-presets") : new JsonArray();
                for (JsonElement e : mine) {
                    JsonObject p = e.getAsJsonObject();
                    JsonObject style = Cfg.obj(p, "style");
                    addRenderableWidget(Button.builder(Component.literal("Mine: " + Cfg.s(p, "name", "Look")), b -> change(() -> applyPreset(style)))
                            .bounds(x, y + row++ * 20, w, 18).build());
                }
                nameBox = new EditBox(font, x, y + row * 20 + 6, w - 64, 18, Component.literal("Name"));
                nameBox.setHint(Component.literal("name this look..."));
                nameBox.setMaxLength(24);
                nameBox.setValue(nameText);
                nameBox.setResponder(v -> nameText = v);
                addRenderableWidget(nameBox);
                addRenderableWidget(Button.builder(Component.literal("Save look"), b -> {
                    if (nameText.isBlank()) {
                        return;
                    }
                    change(() -> {
                        JsonArray arr = doc.has("my-presets") && doc.get("my-presets").isJsonArray() ? doc.getAsJsonArray("my-presets") : new JsonArray();
                        JsonObject p = new JsonObject();
                        p.addProperty("name", nameText.strip());
                        JsonObject style = doc.deepCopy();
                        style.remove("my-presets");
                        style.remove("pigments");
                        p.add("style", style);
                        arr.add(p);
                        doc.add("my-presets", arr);
                        nameText = "";
                    });
                }).bounds(x + w - 60, y + row * 20 + 6, 60, 18).build());
            }
            case "Cover" -> {
                cycle(x, y, w, "Cover", "cover", catalog("covers"), "leather");
                addRenderableWidget(Button.builder(Component.literal("Dye (for leather and sailcloth)"), b -> { }).bounds(x, y + 22, w, 14).build()).active = false;
                swatchRow(x, y + 38, "cover-tint");
                cycle(x, y + 76, w, "Corners", "corner", catalog("corners"), "gold");
                toggle(x, y + 98, w / 2 - 1, "Clasp", "clasp", true);
                toggle(x + w / 2 + 1, y + 98, w - w / 2 - 1, "Glint", "glint", false);
                cycle(x, y + 120, w / 2 - 1, "", "cover-frame", catalog("cover-frames"), "frame");
                cycle(x + w / 2 + 1, y + 120, w - w / 2 - 1, "", "tab-marker", catalog("tab-markers"), "ribbon");
                JsonObject cornerEntry = JournalStyle.current().styleEntry("corners", get("corner", "gold"));
                boolean copper = "copper".equals(get("corner", "gold"))
                        || cornerEntry != null && cornerEntry.has("metal") && "copper".equals(cornerEntry.get("metal").getAsString());
                if (copper) {
                    boolean waxed = doc.has("waxed") && doc.get("waxed").getAsBoolean();
                    addRenderableWidget(Button.builder(Component.literal(waxed ? "Copper is waxed" : "Wax the copper (uses a honeycomb)"), b -> {
                        if (!waxed && hasHoneycomb()) {
                            change(() -> doc.addProperty("waxed", true));
                        } else if (!waxed) {
                            LogClient.get().showNotice("Carry a honeycomb to wax the copper.");
                        }
                    }).bounds(x, y + 142, w, 18).build());
                }
                titleBox = new EditBox(font, x, y + 166, w, 16, Component.literal("Cover title"));
                titleBox.setHint(Component.literal("title on the cover..."));
                titleBox.setMaxLength(28);
                titleBox.setValue(get("title", "Captain's Log"));
                titleBox.setResponder(v -> doc.addProperty("title", v));
                addRenderableWidget(titleBox);
                addRenderableWidget(Button.builder(Component.literal("Keep title"), b -> change(() -> { })).bounds(x, y + 184, w, 16).build());
                swatchRow(x, y + 204, "bookmark");
            }
            case "Paper" -> {
                tabPicker(x, y, w);
                cyclePerTab(x, y + 22, w, "Paper", "paper", catalog("papers"), "parchment");
                cyclePerTab(x, y + 44, w, "Ruling", "ruling", catalog("rulings"), "none");
                addRenderableWidget(Button.builder(Component.literal("Ruling colour"), b -> { }).bounds(x, y + 68, w, 14).build()).active = false;
                swatchRow(x, y + 84, "ruling-color");
            }
            case "Writing" -> {
                addRenderableWidget(Button.builder(Component.literal("Part: " + ELEMENT_NAMES[element]), b -> {
                    element = (element + 1) % ELEMENTS.length;
                    rebuildWidgets();
                }).bounds(x, y, w, 18).build());
                JsonObject el = elementDoc();
                List<JsonObject> hands = list("fonts.hands");
                JsonObject labelHand = new JsonObject();
                labelHand.addProperty("id", "label");
                labelHand.addProperty("name", "Block letters");
                hands.add(labelHand);
                String curFont = el.has("font") ? el.get("font").getAsString() : "";
                int fi = -1;
                for (int i = 0; i < hands.size(); i++) {
                    if (curFont.equals(Cfg.s(hands.get(i), "id", ""))) {
                        fi = i;
                    }
                }
                String fname = fi < 0 ? "book's hand" : Cfg.s(hands.get(fi), "name", curFont);
                int nextF = (fi + 1) % hands.size();
                addRenderableWidget(Button.builder(Component.literal("Hand: " + fname), b -> change(() -> elementDoc().addProperty("font", Cfg.s(hands.get(nextF), "id", "caveat"))))
                        .bounds(x, y + 22, w, 18).build());
                swatchRowElement(x, y + 44);
                float scale = el.has("scale") ? el.get("scale").getAsFloat() : 1f;
                addRenderableWidget(Button.builder(Component.literal("Smaller"), b -> change(() -> elementDoc().addProperty("scale", Math.max(0.5f, scale - 0.125f))))
                        .bounds(x, y + 82, w / 2 - 2, 18).build());
                addRenderableWidget(Button.builder(Component.literal("Bigger"), b -> change(() -> elementDoc().addProperty("scale", Math.min(2f, scale + 0.125f))))
                        .bounds(x + w / 2 + 2, y + 82, w / 2 - 2, 18).build());
                boolean italic = el.has("italic") && el.get("italic").getAsBoolean();
                addRenderableWidget(Button.builder(Component.literal("Slanted: " + (italic ? "yes" : "no")), b -> change(() -> elementDoc().addProperty("italic", !italic)))
                        .bounds(x, y + 104, w / 2 - 2, 18).build());
                String align = el.has("align") ? el.get("align").getAsString() : "left";
                String nextA = "left".equals(align) ? "center" : "center".equals(align) ? "right" : "left";
                addRenderableWidget(Button.builder(Component.literal("Align: " + align), b -> change(() -> elementDoc().addProperty("align", nextA)))
                        .bounds(x + w / 2 + 2, y + 104, w / 2 - 2, 18).build());
                int spacing = doc.has("line-spacing") ? doc.get("line-spacing").getAsInt() : 12;
                addRenderableWidget(Button.builder(Component.literal("Lines closer"), b -> change(() -> doc.addProperty("line-spacing", Math.max(9, spacing - 1))))
                        .bounds(x, y + 130, w / 2 - 2, 18).build());
                addRenderableWidget(Button.builder(Component.literal("Lines apart"), b -> change(() -> doc.addProperty("line-spacing", Math.min(18, spacing + 1))))
                        .bounds(x + w / 2 + 2, y + 130, w / 2 - 2, 18).build());
                addRenderableWidget(Button.builder(Component.literal("Reset this part"), b -> change(() -> {
                    if (doc.has("el") && doc.get("el").isJsonObject()) {
                        doc.getAsJsonObject("el").remove(ELEMENTS[element]);
                    }
                })).bounds(x, y + 152, w, 18).build());
                int vol = doc.has("sound-volume") ? doc.get("sound-volume").getAsInt() : 70;
                addRenderableWidget(new net.minecraft.client.gui.components.AbstractSliderButton(x, y + 176, w, 18,
                        Component.literal("Writing sounds: " + vol + "%"), vol / 100.0) {
                    @Override
                    protected void updateMessage() {
                        setMessage(Component.literal("Writing sounds: " + Math.round(value * 100) + "%"));
                    }

                    @Override
                    protected void applyValue() {
                        doc.addProperty("sound-volume", (int) Math.round(value * 100));
                    }

                    @Override
                    public void onRelease(net.minecraft.client.input.MouseButtonEvent event) {
                        super.onRelease(event);
                        change(() -> { });
                        com.pintland.log.client.custom.Sounds.scratch();
                    }
                });
            }
            case "Pages" -> {
                tabPicker(x, y, w);
                List<JsonObject> templates = list("page-templates");
                JsonObject per = doc.has("templates") && doc.get("templates").isJsonObject() ? doc.getAsJsonObject("templates") : new JsonObject();
                String cur = per.has(pageTab) ? per.get(pageTab).getAsString() : JournalStyle.current().template(pageTab);
                int row = 0;
                for (JsonObject t : templates) {
                    String id = Cfg.s(t, "id", "flow");
                    addRenderableWidget(Button.builder(Component.literal((id.equals(cur) ? "> " : "") + Cfg.s(t, "name", id)), b -> change(() -> {
                        JsonObject p = doc.has("templates") && doc.get("templates").isJsonObject() ? doc.getAsJsonObject("templates") : new JsonObject();
                        p.addProperty(pageTab, id);
                        doc.add("templates", p);
                    })).bounds(x, y + 22 + row++ * 19, w, 18).build());
                }
                cycle(x, y + 30 + row * 19, w, "Dividers", "divider", catalog("dividers"), "dotted");
            }
            case "Pictures" -> {
                cycle(x, y, w, "Held by", "frame", catalog("frames"), "tape");
                addRenderableWidget(Button.builder(Component.literal("Add a picture from your computer..."), b -> PhotoScreen.choose("photos"))
                        .bounds(x, y + 24, w, 18).build());
                addRenderableWidget(Button.builder(Component.literal("Take a photo (camera)"), b -> {
                    minecraft.setScreen(null);
                    ViewfinderScreen.open("photos");
                }).bounds(x, y + 44, w, 18).build());
                boolean pixel = "pixel".equals(get("art-style", "realistic"));
                addRenderableWidget(Button.builder(Component.literal("Scrapbook art: " + (pixel ? "Pixel art" : "Realistic")),
                        b -> change(() -> doc.addProperty("art-style", pixel ? "realistic" : "pixel")))
                        .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                                "Realistic: stickers, stamps and papers as the original pictures. Pixel art: the same pieces drawn on a coarse pixel grid to match Minecraft. Only you see your choice.")))
                        .bounds(x, y + 70, w, 18).build());
            }
            case "Dates" -> {
                String fmt = get("date-format", "pintland");
                String[] fmts = {"pintland", "both", "real", "none"};
                String[] names = {"Pintland date", "Pintland and real", "Real date", "No dates"};
                int i = java.util.Arrays.asList(fmts).indexOf(fmt);
                int ni = (Math.max(0, i) + 1) % fmts.length;
                addRenderableWidget(Button.builder(Component.literal("Dates: " + names[Math.max(0, i)]), b -> change(() -> doc.addProperty("date-format", fmts[ni])))
                        .bounds(x, y, w, 18).build());
                toggle(x, y + 22, w, "Entry icons", "icons", true);
                toggle(x, y + 44, w, "Times beside entries", "times", true);
            }
            case "Effects" -> {
                JsonObject fx = doc.has("fx") && doc.get("fx").isJsonObject() ? doc.getAsJsonObject("fx") : new JsonObject();
                for (int i = 0; i < EFFECTS.length; i++) {
                    String key = EFFECTS[i][0];
                    boolean on = fx.has(key) ? fx.get(key).getAsBoolean() : LogClient.get().settingBool("fx." + key, true);
                    addRenderableWidget(Button.builder(Component.literal(EFFECTS[i][1] + ": " + (on ? "on" : "off")), b -> change(() -> {
                        JsonObject f = doc.has("fx") && doc.get("fx").isJsonObject() ? doc.getAsJsonObject("fx") : new JsonObject();
                        f.addProperty(key, !on);
                        doc.add("fx", f);
                    })).bounds(x, y + i * 20, w, 18).build());
                }
            }
            default -> { }
        }
    }

    private boolean hasHoneycomb() {
        var p = minecraft.player;
        return p != null && p.getInventory().getNonEquipmentItems().stream().anyMatch(s -> s.getItem() == net.minecraft.world.item.Items.HONEYCOMB);
    }

    private JsonObject elementDoc() {
        JsonObject el = doc.has("el") && doc.get("el").isJsonObject() ? doc.getAsJsonObject("el") : new JsonObject();
        doc.add("el", el);
        String id = ELEMENTS[element];
        JsonObject o = el.has(id) && el.get(id).isJsonObject() ? el.getAsJsonObject(id) : new JsonObject();
        el.add(id, o);
        return o;
    }

    private void applyPreset(JsonObject style) {
        JsonArray mine = doc.has("my-presets") ? doc.getAsJsonArray("my-presets") : null;
        JsonArray pig = doc.has("pigments") ? doc.getAsJsonArray("pigments") : null;
        long since = doc.has("corner-since") ? doc.get("corner-since").getAsLong() : System.currentTimeMillis();
        doc = style.deepCopy();
        if (mine != null) {
            doc.add("my-presets", mine);
        }
        if (pig != null) {
            doc.add("pigments", pig);
        }
        doc.addProperty("corner-since", since);
    }

    /** Ink and dye swatches: clicking one sets {@code key} on the document. */
    private void swatchRow(int x, int y, String key) {
        int[] colors = allColors();
        for (int i = 0; i < colors.length; i++) {
            int c = colors[i];
            addRenderableWidget(Button.builder(Component.literal(""), b -> change(() -> {
                doc.addProperty(key, JournalStyle.hex(c));
                if ("corner".equals(key)) {
                    doc.addProperty("corner-since", System.currentTimeMillis());
                }
            })).bounds(x + (i % 11) * 17, y + (i / 11) * 17, 15, 15).build());
        }
    }

    private void swatchRowElement(int x, int y) {
        int[] colors = allColors();
        for (int i = 0; i < colors.length; i++) {
            int c = colors[i];
            addRenderableWidget(Button.builder(Component.literal(""), b -> change(() -> elementDoc().addProperty("color", JournalStyle.hex(c))))
                    .bounds(x + (i % 11) * 17, y + (i / 11) * 17, 15, 15).build());
        }
    }

    private static int[] allColors() {
        int[] out = new int[Palettes.INKS.length + Palettes.DYES.length + 1];
        System.arraycopy(Palettes.INKS, 0, out, 0, Palettes.INKS.length);
        System.arraycopy(Palettes.DYES, 0, out, Palettes.INKS.length, Palettes.DYES.length);
        out[out.length - 1] = 0xFF6B3A1E;
        return out;
    }

    @Override
    public void onClose() {
        if (titleBox != null) {
            JournalStyle.save(doc);
        }
        minecraft.setScreen(new LogBookScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0201410);
        g.drawString(font, "Journal Style", 8, 10, 0xFFE6D6B4, false);
        super.render(g, mouseX, mouseY, delta);
        // swatch colours drawn over their buttons
        int x = 86, y = 30;
        int[] colors = allColors();
        int[] rows = switch (CATS[cat]) {
            case "Cover" -> new int[] {y + 38, y + 204};
            case "Paper" -> new int[] {y + 84};
            case "Writing" -> new int[] {y + 44};
            default -> new int[0];
        };
        for (int ry : rows) {
            for (int i = 0; i < colors.length; i++) {
                int sx = x + (i % 11) * 17 + 2, sy = ry + (i / 11) * 17 + 2;
                g.fill(sx, sy, sx + 11, sy + 11, colors[i]);
            }
        }
        preview(g);
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawString(font, n, 86, height - 14, 0xFFE0C890, false);
        }
    }

    /** A small open book in the current style. */
    private void preview(GuiGraphics g) {
        JournalStyle st = JournalStyle.current();
        int bw = 340, bh = 210;
        float s = Math.min(1f, Math.min((width / 2f - 20) / bw, (height - 40f) / bh));
        int px = width - (int) (bw * s) - 12, py = 24;
        g.pose().pushMatrix();
        g.pose().translate(px, py);
        g.pose().scale(s, s);
        boolean art = LogClient.get().bundle().isActive();
        BookArt.drawBook(g, st, 0, 0, bw, bh, art);
        BookArt.drawPaper(g, st, pageTab, 8, 6, bw / 2 - 1, bh - 6, 20, 18, st.i("line-spacing", 12), art);
        BookArt.drawPaper(g, st, pageTab, bw / 2 + 1, 6, bw - 8, bh - 6, 182, 18, st.i("line-spacing", 12), art);
        int y = 18;
        y = sample(g, st, "page-title", tabName(pageTab), 20, y, 0xFF5E1E14);
        y = sample(g, st, "date", "Mooringday in the 12th Keg of Goldsun", 20, y + 2, 0xFF5E1E14);
        BookArt.drawDivider(g, st.divider(), 20, y, 138, 0xFF9C7A52);
        y = sample(g, st, "entry-text", "Made landfall at Aleforge. The locals stared.", 44, y + 6, 0xFF3A2414);
        y = sample(g, st, "quote", "\"Another round for the Kings!\"", 44, y + 4, 0xFF3A2414);
        sample(g, st, "gm", "The tide turns at dusk. Be ready.", 44, y + 4, 0xFF1F3F6B);
        int ry = 18;
        ry = sample(g, st, "caption", "A sketch of the harbour", 182, ry, 0xFF7A5B3E);
        g.fill(186, ry + 4, 300, ry + 70, 0xFFB8C8D0);
        g.pose().pushMatrix();
        g.pose().translate(186, ry + 4);
        BookArt.drawFrame(g, st.frame(), 114, 66, art);
        g.pose().popMatrix();
        sample(g, st, "margin-note", "remember the dock!", 190, ry + 80, 0xFF7A5B3E);
        String title = get("title", "");
        if (!title.isBlank()) {
            g.drawCenteredString(font, title, bw / 2, bh + 4, 0xFFE6D6B4);
        }
        g.pose().popMatrix();
    }

    private int sample(GuiGraphics g, JournalStyle st, String elId, String text, int x, int y, int def) {
        JournalStyle.Element el = st.element(elId, def);
        Style style = LogClient.get().bundle().isActive()
                ? Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(st.fontFor(el.font())))) : Style.EMPTY;
        if (el.italic()) {
            style = style.withItalic(true);
        }
        int lh = Math.round(st.i("line-spacing", 12) * el.scale());
        for (var l : font.split(Component.literal(text).withStyle(style), (int) (130 / el.scale()))) {
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(el.scale(), el.scale());
            g.drawString(font, l, 0, 0, el.color(), false);
            g.pose().popMatrix();
            y += lh;
        }
        return y;
    }
}
