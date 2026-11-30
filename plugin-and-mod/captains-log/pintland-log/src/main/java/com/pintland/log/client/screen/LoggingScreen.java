package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.BookTabs;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.Wording;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * What the book records, for this player: each automatic event on or off, a threshold where it
 * makes sense, which tab it goes in, whether a note pops up, and "in my own words": up to twelve
 * lines with {placeholders}, picked at random like the server's. The server makes the final call
 * (and admins can lock rows); this screen just says what you'd like.
 */
public final class LoggingScreen extends Screen {

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("first-visit", "First visit to a place"), Map.entry("death", "Deaths"), Map.entry("notable-item", "Notable items"),
            Map.entry("duckets-in", "Duckets earned"), Map.entry("duckets-out", "Duckets spent"), Map.entry("npc-met", "Meeting NPCs"),
            Map.entry("gm", "GM notes"), Map.entry("received-note", "Notes from players"), Map.entry("specimen", "Field guide plates"),
            Map.entry("quote", "Saved quotes"), Map.entry("photo-note", "Field notes on photos"), Map.entry("npc-portrait-box", "Description box for NPC photos"),
            Map.entry("pressed", "Pressed flowers"), Map.entry("letter", "Letters"));
    private static final Set<String> HIDDEN = Set.of("journal-page", "sketch", "route-map", "relic", "photo", "image", "npc-box", "npc-photo");
    private static final Map<String, String> SAMPLE = Map.ofEntries(Map.entry("player", "you"), Map.entry("location", "Aleforge"),
            Map.entry("date", "Mooringday in the 12th Keg of Goldsun"), Map.entry("cause", "fell from a great height"), Map.entry("killer", "a Drowned"),
            Map.entry("item", "a Nether Star"), Map.entry("amount", "1,250"), Map.entry("npc", "Gideon Drake"), Map.entry("text", "Meet at dusk."),
            Map.entry("from", "Morrow"), Map.entry("name", "Fox"), Map.entry("latin", "Vulpes larcenus"), Map.entry("animal", "fox"),
            Map.entry("tree", "birch"), Map.entry("plant", "a poppy"), Map.entry("biome", "Cherry Grove"), Map.entry("time", "dusk"),
            Map.entry("weather", "in the rain"), Map.entry("mob", "Warden"), Map.entry("advancement", "Diamonds!"));

    private final String back;
    private final List<String[]> types = new ArrayList<>(); // key, name, customTrigger
    private int scroll;
    private String editing; // event key whose wording is open
    private final List<EditBox> lineBoxes = new ArrayList<>();
    private JsonObject events, wording;

    public LoggingScreen(String back) {
        super(Component.literal("What my book records"));
        this.back = back;
        events = LogClient.get().profileDoc(Protocol.DOC_EVENTS).deepCopy();
        wording = LogClient.get().profileDoc(Protocol.DOC_WORDING).deepCopy();
        JsonObject cfg = LogClient.get().config();
        if (cfg.has("entry-types") && cfg.get("entry-types").isJsonObject()) {
            for (String k : cfg.getAsJsonObject("entry-types").keySet()) {
                if (!HIDDEN.contains(k)) {
                    types.add(new String[] {k, NAMES.getOrDefault(k, k), null});
                }
            }
        }
        types.add(new String[] {"photo-note", NAMES.get("photo-note"), null});
        types.add(new String[] {"npc-portrait-box", NAMES.get("npc-portrait-box"), null});
        for (JsonElement e : Cfg.arr(cfg, "customization.custom-events")) {
            JsonObject o = e.getAsJsonObject();
            types.add(new String[] {Cfg.s(o, "key", ""), Cfg.s(o, "title", "") + " (server event)", Cfg.s(o, "trigger", "command")});
        }
    }

    private JsonObject typeDoc(String key) {
        JsonObject t = events.has("types") && events.get("types").isJsonObject() ? events.getAsJsonObject("types") : new JsonObject();
        events.add("types", t);
        JsonObject o = t.has(key) && t.get(key).isJsonObject() ? t.getAsJsonObject(key) : new JsonObject();
        t.add(key, o);
        return o;
    }

    private boolean locked(String key) {
        String locks = Cfg.arr(LogClient.get().config(), "customization.locks").toString();
        return locks.contains("\"events." + key + "\"") || locks.contains("\"events\"");
    }

    private void saveEvents() {
        LogClient.get().saveProfileDoc(Protocol.DOC_EVENTS, events);
        rebuildWidgets();
    }

    @Override
    protected void init() {
        lineBoxes.clear();
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(8, height - 26, 80, 18).build());
        if (editing != null) {
            initWording();
            return;
        }
        int x = 8, y = 28, rows = Math.max(1, (height - 64) / 20);
        addRenderableWidget(Button.builder(Component.literal("^"), b -> { scroll = Math.max(0, scroll - rows); rebuildWidgets(); }).bounds(width - 24, 28, 16, 16).build());
        addRenderableWidget(Button.builder(Component.literal("v"), b -> { scroll = Math.min(Math.max(0, types.size() - rows), scroll + rows); rebuildWidgets(); })
                .bounds(width - 24, height - 48, 16, 16).build());
        List<BookTabs.Tab> dests = BookTabs.destinations();
        for (int i = scroll; i < Math.min(types.size(), scroll + rows); i++) {
            String[] t = types.get(i);
            String key = t[0];
            int ry = y + (i - scroll) * 20;
            JsonObject d = typeDoc(key);
            boolean lock = locked(key);
            String mode = modeOf(key, d);
            String modeLabel = lock ? "locked" : "review".equals(mode) ? "Review" : "auto".equals(mode) ? "Auto" : "Off";
            Button onBtn = addRenderableWidget(Button.builder(Component.literal(modeLabel), b -> {
                String next = "review".equals(mode) ? "auto" : "auto".equals(mode) ? "off" : "review";
                typeDoc(key).addProperty("mode", next);
                typeDoc(key).addProperty("on", !"off".equals(next));
                saveEvents();
            }).bounds(colOn(), ry, 44, 18).build());
            onBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                    "Review: waits in your inbox for you to keep or toss. Auto: files itself. Off: never written.")));
            onBtn.active = !lock;
            boolean routable = !key.equals("photo-note") && !key.equals("npc-portrait-box");
            if (routable) {
                String cur = d.has("tab") ? d.get("tab").getAsString() : null;
                BookTabs.Tab curTab = cur == null ? null : BookTabs.get(cur);
                Button tabBtn = addRenderableWidget(Button.builder(Component.literal("Goes in: " + (curTab == null ? "usual tab" : curTab.title())), b -> {
                    int idx = -1;
                    for (int k = 0; k < dests.size(); k++) {
                        if (dests.get(k).id().equals(cur)) {
                            idx = k;
                        }
                    }
                    if (idx + 1 >= dests.size()) {
                        typeDoc(key).remove("tab");
                    } else {
                        typeDoc(key).addProperty("tab", dests.get(idx + 1).id());
                    }
                    saveEvents();
                }).bounds(colOn() + 46, ry, 104, 18).build());
                tabBtn.active = !lock;
            }
            if (key.startsWith("duckets")) {
                int min = d.has("min") ? d.get("min").getAsInt() : 0;
                addRenderableWidget(Button.builder(Component.literal("Over " + min), b -> {
                    int next = min == 0 ? 10 : min < 100 ? min * 5 : min < 1000 ? min * 2 : 0;
                    typeDoc(key).addProperty("min", Math.min(next, 5000));
                    saveEvents();
                }).bounds(colOn() + 152, ry, 44, 18).build()).active = !lock;
            }
            boolean toast = d.has("toast") && d.get("toast").getAsBoolean();
            addRenderableWidget(Button.builder(Component.literal(toast ? "note on" : "note off"), b -> {
                typeDoc(key).addProperty("toast", !toast);
                saveEvents();
            }).bounds(colOn() + 198, ry, 46, 18).build());
            boolean ownAllowed = Cfg.b(LogClient.get().config(), "customization.allow-own-wording", true)
                    && !Cfg.arr(LogClient.get().config(), "customization.locks").toString().contains("\"wording\"");
            if (ownAllowed && !"npc-portrait-box".equals(key)) {
                addRenderableWidget(Button.builder(Component.literal(hasOwn(key) ? "Words*" : "Words..."), b -> {
                    editing = key;
                    rebuildWidgets();
                }).bounds(colOn() + 246, ry, 54, 18).build()).active = !lock;
            }
        }
    }

    /** Where the buttons start: whatever the screen leaves after 300 pixels of buttons. */
    private int colOn() {
        return Math.max(110, width - 24 - 300);
    }

    /** Events that file themselves unless the player says otherwise (the same list as the server's). */
    private static final java.util.Set<String> AUTO_BY_DEFAULT = java.util.Set.of("gm", "received-note", "letter");

    /** review, auto or off: what the player chose, else the default (old "on: false" means off). */
    private static String modeOf(String key, JsonObject d) {
        if (d.has("mode")) {
            return d.get("mode").getAsString();
        }
        if (d.has("on") && !d.get("on").getAsBoolean()) {
            return "off";
        }
        return AUTO_BY_DEFAULT.contains(key) ? "auto" : "review";
    }

    private boolean hasOwn(String key) {
        JsonObject t = wording.has("types") && wording.get("types").isJsonObject() ? wording.getAsJsonObject("types") : new JsonObject();
        return t.has(key) && t.get(key).isJsonArray() && t.getAsJsonArray(key).size() > 0;
    }

    private String[] typeInfo(String key) {
        return types.stream().filter(t -> t[0].equals(key)).findFirst().orElse(new String[] {key, key, null});
    }

    private void initWording() {
        String[] info = typeInfo(editing);
        Set<String> allowed = Wording.allowed(editing, info[2]);
        JsonObject t = wording.has("types") && wording.get("types").isJsonObject() ? wording.getAsJsonObject("types") : new JsonObject();
        JsonArray lines = t.has(editing) && t.get(editing).isJsonArray() ? t.getAsJsonArray(editing) : new JsonArray();
        int x = 8, y = 44;
        int max = Cfg.i(LogClient.get().config(), "customization.max-wording-length", 300);
        int count = Math.min(Wording.MAX_LINES, Math.max(lines.size() + 1, 3));
        for (int i = 0; i < count; i++) {
            EditBox box = new EditBox(font, x, y + i * 20, width - 120, 16, Component.literal("Line " + (i + 1)));
            box.setMaxLength(max);
            box.setHint(Component.literal(i == 0 ? "e.g. Washed up at {location}. Again." : "another way to say it (optional)"));
            if (i < lines.size()) {
                box.setValue(lines.get(i).getAsString());
            }
            addRenderableWidget(box);
            lineBoxes.add(box);
        }
        int cx = x;
        for (String p : allowed) {
            String chip = "{" + p + "}";
            int w = font.width(chip) + 8;
            addRenderableWidget(Button.builder(Component.literal(chip), b -> {
                EditBox target = lineBoxes.stream().filter(EditBox::isFocused).findFirst().orElse(lineBoxes.get(0));
                target.insertText(chip);
                setFocused(target);
            }).bounds(cx, 26, w, 14).build());
            cx += w + 2;
        }
        addRenderableWidget(Button.builder(Component.literal("Save my words"), b -> {
            JsonArray arr = new JsonArray();
            for (String l : Wording.cleanAll(lineBoxes.stream().map(EditBox::getValue).toList(), allowed, max)) {
                arr.add(l);
            }
            JsonObject types2 = wording.has("types") && wording.get("types").isJsonObject() ? wording.getAsJsonObject("types") : new JsonObject();
            types2.add(editing, arr);
            wording.add("types", types2);
            LogClient.get().saveProfileDoc(Protocol.DOC_WORDING, wording);
            LogClient.get().showNotice(arr.isEmpty() ? "Back to the Captain's voice." : "Saved. Your next entry will use your words.");
            editing = null;
            rebuildWidgets();
        }).bounds(width - 108, 44, 100, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Use the usual words"), b -> {
            JsonObject types2 = wording.has("types") && wording.get("types").isJsonObject() ? wording.getAsJsonObject("types") : new JsonObject();
            types2.remove(editing);
            wording.add("types", types2);
            LogClient.get().saveProfileDoc(Protocol.DOC_WORDING, wording);
            editing = null;
            rebuildWidgets();
        }).bounds(width - 108, 66, 100, 18).build());
    }

    @Override
    public void onClose() {
        if (editing != null) {
            editing = null;
            rebuildWidgets();
            return;
        }
        minecraft.setScreen(new SettingsScreen(back));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0201410);
        if (editing != null) {
            g.drawString(font, "In my own words: " + typeInfo(editing)[1], 8, 10, 0xFFE6D6B4, false);
            super.render(g, mouseX, mouseY, delta);
            int y = 44 + lineBoxes.size() * 20 + 6;
            g.drawString(font, "How it will read:", 8, y, 0xFFB8A888, false);
            Set<String> allowed = Wording.allowed(editing, typeInfo(editing)[2]);
            for (EditBox b : lineBoxes) {
                if (b.getValue().isBlank()) {
                    continue;
                }
                String filled = Wording.fill(Wording.clean(b.getValue(), allowed, 300), SAMPLE);
                y += 12;
                for (FormattedCharSequence l : font.split(Component.literal(filled), width - 24)) {
                    g.drawString(font, l, 16, y, 0xFFE0C890, false);
                    y += 10;
                }
            }
            return;
        }
        g.drawString(font, "What my book records", 8, 10, 0xFFE6D6B4, false);
        int rows = Math.max(1, (height - 64) / 20);
        for (int i = scroll; i < Math.min(types.size(), scroll + rows); i++) {
            g.drawString(font, font.plainSubstrByWidth(types.get(i)[1], colOn() - 12), 8, 33 + (i - scroll) * 20, 0xFFE6D6B4, false);
        }
        super.render(g, mouseX, mouseY, delta);
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawString(font, n, 96, height - 20, 0xFFE0C890, false);
        }
    }
}
