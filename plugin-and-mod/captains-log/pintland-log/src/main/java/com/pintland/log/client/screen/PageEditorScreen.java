package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.client.ImageCache;
import com.pintland.log.client.Keys;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.BookArt;
import com.pintland.log.client.custom.JournalStyle;
import com.pintland.log.client.custom.RichRender;
import com.pintland.log.client.custom.Scrap;
import com.pintland.log.client.custom.Sounds;
import com.pintland.log.common.BoxLayout;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Palettes;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.RichText;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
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
 * The desk: one page of the book, zoomed in, with every tool around it.
 *
 * <p>Left: the asset tray (stickers, stamps, postmarks, wax seals, labels, tape, notes, frames,
 * prints, papers...), searchable by tag, with favourites and recently used. Locked pieces show
 * which achievement unlocks them. Click or drag a piece onto the page.
 *
 * <p>Right: the selected box's settings in three tabs. <b>Style</b>: hand (any font, mixed within
 * one box), size, ink, bold/italic/underline/strike, highlighter, underline colour, letter
 * spacing, line height, outline, shadow, wobble, text on a curve, drop cap, lists and a paper
 * backing; or for pictures and stickers: opacity, tint, flip, shadow, frame, mask and crop.
 * <b>Arrange</b>: tilt, layer, lock, group, duplicate, copy and paste style, lift-up flaps.
 * <b>Page</b>: the page's own paper, aging, the doodle pen, theme kits, saved templates, sending
 * a layout to a friend, and the layers list.
 *
 * <p>Writing boxes flow and push each other aside (spilling onto the facing page); scrapbook
 * pieces float freely and may overlap anything. Every change can be undone (Ctrl+Z).
 */
public final class PageEditorScreen extends Screen {

    private static final int PW = 138, PH = 172, GAP = 3;
    private static final Set<String> RICH_TYPES = Set.of("journal-page", "chapter", "title-text", "subtitle-text", "note");
    private static final Set<String> PLAIN_TYPES = Set.of("photo-note", "npc-box", "treasure-map");
    private static final int TEXT = 0xFFE8D6AC, DIM = 0xFF9C8A6A, PANEL = 0xF0281C14, CHIP = 0xFF3E2C1E, CHIP_ON = 0xFF7A5230,
            CHIP_HOVER = 0xFF5A4028, ACCENT = 0xFFB02E26;

    /** A box on a page. kind: entry, date (an entry's date line), note, sticker (collectible) or asset (catalog piece). */
    private static final class Box {
        String kind;
        Messages.Entry entry;
        boolean fresh; // made in this editor, created on save
        String text, font, align, frame, ref;
        Integer color;
        int x, y, w, h, rot, scale = 100, z, side;
        RichText rich;
        boolean textDirty;
        // look
        int opacity = 100;
        Integer tint;
        boolean flipX, flipY, shadow, locked, hidden, flap;
        String group, mask, backing;
        int cropZoom = 100, cropX, cropY;
        // text effects
        float spacing;
        int lineH, arc;
        Integer outline;
        boolean tshadow, jitter, dropcap;
        String list;
        Set<Integer> checked = new HashSet<>();

        boolean floating() {
            return "note".equals(kind) || "sticker".equals(kind) || "asset".equals(kind);
        }
    }

    private record Snap(String json, int caret, int anchor) {}

    /** A doodle-pen line: colour, width and points (page units). */
    private record Stroke(int color, int width, List<int[]> pts) {}

    /** Something clickable drawn this frame (the tool panels are drawn immediate-mode). */
    private record Hot(int x0, int y0, int x1, int y1, Runnable click, Runnable right, String tip) {}

    private final String tab;
    private final int spread;
    private final int lh = Math.max(9, JournalStyle.current().i("line-spacing", 12));
    private final boolean leftLocked;
    private final List<Box> boxes = new ArrayList<>();
    private final JsonObject[] existing = new JsonObject[2];
    private final String[] paper = new String[2];
    private final int[] aging = new int[2];
    @SuppressWarnings("unchecked")
    private final List<Stroke>[] doodles = new List[] {new ArrayList<>(), new ArrayList<>()};
    private final Map<String, Messages.Entry> entries = new HashMap<>();
    private Box selected, editing;
    private final Set<Box> multi = new LinkedHashSet<>();
    private int view; // which page of the spread is on the desk
    private int dragMode; // 1 move, 2 width, 3 turn, 4 height (stretch)
    private double dragDX, dragDY;
    private boolean layoutDirty, snap = true, trashArmed, mouseSelecting, doodling, backingPick;
    private int caret, anchor;
    private RichText.Style typing = RichText.Style.PLAIN;
    private final Deque<Snap> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final Deque<String> pageUndo = new ArrayDeque<>(), pageRedo = new ArrayDeque<>();
    private long lastTypeAt, lastScratch;
    private int propTab;
    private String trayCat = "stamp";
    private int trayScroll, catScroll, propScroll;
    private String dragAsset;
    /** A Gallery picture being dragged from the tray. */
    private Messages.Entry dragPicture;
    private double dragAssetX, dragAssetY;
    private boolean dragAssetMoved;
    private int doodleColor = 0xFF3A2414, doodleWidth = 1;
    private Stroke liveStroke;
    private int[] guideX, guideY; // snapping guides being shown (page units), or null
    private JsonObject copiedStyle;
    private boolean fontPicker;
    private int fontScroll;
    private EditBox search, sendTo, templateName;
    private final List<Hot> hots = new ArrayList<>();
    private final List<String> recent = new ArrayList<>();
    private final List<String> favs = new ArrayList<>();

    public PageEditorScreen(String tab, int spread, LogBookScreen.SpreadContents contents, String focusId) {
        super(Component.literal("Edit page"));
        this.tab = tab;
        this.spread = spread;
        this.leftLocked = contents.leftIsOpener();
        this.view = leftLocked ? 1 : 0;
        existing[0] = contents.leftArrangement();
        existing[1] = contents.rightArrangement();
        List<List<Messages.Entry>> sides = List.of(contents.left(), contents.right());
        for (List<Messages.Entry> l : sides) {
            l.forEach(e -> entries.put(e.id(), e));
        }
        for (int side = 0; side < 2; side++) {
            if (existing[side] != null) {
                load(existing[side], sides.get(side), side);
            } else {
                autoPlace(sides.get(side), side);
            }
        }
        for (Box b : boxes) {
            if (focusId != null && b.entry != null && focusId.equals(b.entry.id()) && "entry".equals(b.kind)) {
                selected = b;
                view = b.side;
            }
        }
        JsonObject st = JournalStyle.current().doc();
        for (JsonElement e : Cfg.arr(st, "scrap-fav")) {
            favs.add(e.getAsString());
        }
        for (JsonElement e : Cfg.arr(st, "scrap-recent")) {
            recent.add(e.getAsString());
        }
    }

    // ---- loading -------------------------------------------------------------------------------

    private void load(JsonObject am, List<Messages.Entry> list, int side) {
        paper[side] = Cfg.s(am, "paper", null);
        aging[side] = Cfg.i(am, "aging", 0);
        doodles[side] = readDoodles(am);
        for (JsonElement el : Cfg.arr(am, "blocks")) {
            if (!el.isJsonObject()) {
                continue;
            }
            Box b = fromBlock(el.getAsJsonObject(), side);
            if (b != null) {
                boxes.add(b);
            }
        }
        // entries that arrived after the page was arranged find the first free spot
        for (Messages.Entry e : list) {
            if (boxes.stream().noneMatch(b -> b.entry != null && b.entry.id().equals(e.id()) && "entry".equals(b.kind))) {
                place(entryBox(e, side));
            }
        }
    }

    private Box fromBlock(JsonObject o, int side) {
        Box b = new Box();
        b.kind = Cfg.s(o, "kind", "entry");
        b.side = side;
        b.x = Cfg.i(o, "x", 0);
        b.y = Cfg.i(o, "y", 0);
        b.w = Cfg.i(o, "w", PW);
        b.h = Cfg.i(o, "h", 0);
        b.rot = Cfg.i(o, "rot", 0);
        b.scale = Cfg.i(o, "scale", 100);
        b.z = Cfg.i(o, "z", 0);
        b.font = Cfg.s(o, "font", null);
        b.align = Cfg.s(o, "align", null);
        b.frame = Cfg.s(o, "frame", null);
        b.color = o.has("color") ? Cfg.color(o, "color", 0xFF3A2414) : null;
        b.opacity = Cfg.i(o, "opacity", 100);
        b.tint = o.has("tint") ? Cfg.color(o, "tint", 0xFFFFFFFF) : null;
        b.flipX = Cfg.b(o, "flipX", false);
        b.flipY = Cfg.b(o, "flipY", false);
        b.shadow = Cfg.b(o, "shadow", false);
        b.locked = Cfg.b(o, "locked", false);
        b.hidden = Cfg.b(o, "hidden", false);
        b.flap = Cfg.b(o, "flap", false);
        b.group = Cfg.s(o, "group", null);
        b.mask = Cfg.s(o, "mask", null);
        b.backing = Cfg.s(o, "backing", null);
        b.cropZoom = Cfg.i(o, "cropZoom", 100);
        b.cropX = Cfg.i(o, "cropX", 0);
        b.cropY = Cfg.i(o, "cropY", 0);
        b.spacing = o.has("ls") ? o.get("ls").getAsFloat() : 0;
        b.lineH = Cfg.i(o, "lh", 0);
        b.arc = Cfg.i(o, "arc", 0);
        b.outline = o.has("outline") ? Cfg.color(o, "outline", 0xFF000000) : null;
        b.tshadow = Cfg.b(o, "tshadow", false);
        b.jitter = Cfg.b(o, "jitter", false);
        b.dropcap = Cfg.b(o, "dropcap", false);
        b.list = Cfg.s(o, "list", null);
        for (JsonElement c : Cfg.arr(o, "checked")) {
            b.checked.add(c.getAsInt());
        }
        switch (b.kind) {
            case "note" -> {
                b.text = Cfg.s(o, "text", "");
                if (o.has("rich")) {
                    b.rich = RichText.parse(Cfg.s(o, "rich", ""));
                }
            }
            case "sticker" -> b.ref = Cfg.s(o, "ref", "pintland_log:gui/stickers/anchor");
            case "asset" -> b.ref = Cfg.s(o, "ref", "");
            default -> {
                String id = Cfg.s(o, "entry", "");
                b.entry = entries.get(id);
                if (b.entry == null) {
                    return null;
                }
                if (o.has("fresh")) { // an undo snapshot of a box not saved yet
                    b.fresh = true;
                    b.rich = RichText.parse(Cfg.s(o, "freshText", ""));
                }
                if ("date".equals(Cfg.s(o, "part", ""))) {
                    b.kind = "date";
                }
            }
        }
        return b;
    }

    private static List<Stroke> readDoodles(JsonObject am) {
        List<Stroke> out = new ArrayList<>();
        for (JsonElement e : Cfg.arr(am, "doodles")) {
            if (!e.isJsonObject()) {
                continue;
            }
            JsonObject o = e.getAsJsonObject();
            List<int[]> pts = new ArrayList<>();
            for (String p : Cfg.s(o, "p", "").split(";")) {
                String[] xy = p.split(",");
                if (xy.length == 2) {
                    try {
                        pts.add(new int[] {Integer.parseInt(xy[0]), Integer.parseInt(xy[1])});
                    } catch (NumberFormatException ignored) {
                        // a damaged point
                    }
                }
            }
            out.add(new Stroke(Cfg.color(o, "c", 0xFF3A2414), Cfg.i(o, "w", 1), pts));
        }
        return out;
    }

    private void autoPlace(List<Messages.Entry> list, int side) {
        int y = 0;
        for (Messages.Entry e : list) {
            if (boxes.stream().anyMatch(b -> b.entry == e)) {
                continue; // an entry running over both pages starts on the first
            }
            Box b = entryBox(e, side);
            b.y = y;
            boxes.add(b);
            y += boxH(b) + GAP;
        }
        settle(side, -1);
    }

    private Box entryBox(Messages.Entry e, int side) {
        Box b = new Box();
        b.kind = "entry";
        b.entry = e;
        b.side = side;
        b.w = PW;
        return b;
    }

    // ---- what a box is ---------------------------------------------------------------------------

    private static JsonObject meta(Box b) {
        return b.entry == null || b.entry.meta() == null ? new JsonObject() : b.entry.meta();
    }

    private boolean isImage(Box b) {
        return "entry".equals(b.kind) && Cfg.b(meta(b), "image", false);
    }

    private boolean isText(Box b) {
        return "entry".equals(b.kind) && !isImage(b) && (RICH_TYPES.contains(b.entry.type()) || PLAIN_TYPES.contains(b.entry.type()));
    }

    private boolean isRich(Box b) {
        return "note".equals(b.kind) || isText(b) && RICH_TYPES.contains(b.entry.type());
    }

    private boolean writable(Box b) {
        return isText(b) || "note".equals(b.kind);
    }

    private String headingKind(Box b) {
        if (b.entry == null) {
            return null;
        }
        return switch (b.entry.type()) {
            case "chapter" -> "chapter";
            case "title-text" -> "title";
            case "subtitle-text" -> "subtitle";
            default -> null;
        };
    }

    private RichText rich(Box b) {
        if (b.rich == null) {
            b.rich = RichText.parse(Objects.requireNonNullElse("note".equals(b.kind) ? b.text : b.entry == null ? "" : b.entry.text(), ""));
        }
        return b.rich;
    }

    private JournalStyle.Element element(Box b) {
        JournalStyle st = JournalStyle.current();
        String hk = headingKind(b);
        JournalStyle.Element el = "note".equals(b.kind) ? st.element("margin-note", 0xFF3A2414)
                : "date".equals(b.kind) ? st.element("date", 0xFF5E1E14)
                : hk != null ? st.element(hk, 0xFF5E1E14) : st.element("entry-text", 0xFF3A2414);
        float scale = hk == null ? 1f : el.scale() != 1f ? el.scale() : "chapter".equals(hk) ? 1.6f : "title".equals(hk) ? 1.3f : 1.1f;
        return new JournalStyle.Element(b.font != null ? b.font : el.font(), b.color != null ? b.color : el.color(), scale, el.italic(),
                b.align != null ? b.align : hk != null ? "center" : "left");
    }

    private boolean art() {
        return LogClient.get().bundle().isActive();
    }

    private Style baseStyle(JournalStyle.Element el) {
        Style s = Style.EMPTY;
        if (el.font() != null) {
            String f = JournalStyle.current().fontFor(el.font());
            if (art() || f.startsWith("minecraft:")) {
                s = s.withFont(new FontDescription.Resource(Identifier.parse(f)));
            }
        }
        return el.italic() ? s.withItalic(true) : s;
    }

    private RichRender.Fx fx(Box b) {
        return new RichRender.Fx(b.spacing, b.outline, b.tshadow, b.jitter, b.arc, b.dropcap, b.list, b.checked);
    }

    private int pad(Box b) {
        return b.backing != null ? 5 : 0;
    }

    private List<RichRender.Line> lines(Box b) {
        JournalStyle.Element el = element(b);
        RichText rt = "date".equals(b.kind) ? RichText.of(Objects.requireNonNullElse(b.entry.pintlandDate(), "")) : rich(b);
        int p = pad(b);
        return RichRender.layout(font, rt, Math.max(20, b.w - 2 * p), baseStyle(el), el.color(), el.scale(), b.lineH > 0 ? b.lineH : lh,
                art(), fx(b));
    }

    /** Height at scale 100. */
    private int boxH(Box b) {
        if ("sticker".equals(b.kind)) {
            return b.w;
        }
        if ("asset".equals(b.kind)) {
            return b.h > 0 ? b.h : Scrap.get().heightFor(b.ref, b.w);
        }
        if (isImage(b)) {
            JsonObject m = meta(b);
            int iw = Cfg.i(m, "w", 256), ih = Cfg.i(m, "h", 192);
            return 12 + (int) (ih * Math.min(1f, b.w / (float) iw));
        }
        if ("entry".equals(b.kind) && !isText(b)) {
            return 12 + font.split(Component.literal(label(b)), Math.max(20, b.w)).size() * lh;
        }
        int p = pad(b);
        return Math.max(b.h, Math.max(lh, RichRender.height(lines(b))) + (headingKind(b) != null ? 4 : 0) + 2 * p
                + (b.arc != 0 ? Math.abs(b.arc) / 6 : 0));
    }

    private String label(Box b) {
        JsonObject m = meta(b);
        String t = Cfg.s(m, "title", "");
        String body = RichText.plain(Objects.requireNonNullElse(b.entry.text(), ""));
        return t.isEmpty() ? body : t + (body.isEmpty() ? "" : ": " + body);
    }

    private String boxName(Box b) {
        return switch (b.kind) {
            case "asset" -> {
                Scrap.Asset a = Scrap.get().asset(b.ref);
                yield a == null ? b.ref : a.name();
            }
            case "sticker" -> "Sticker";
            case "note" -> "Note: " + font.plainSubstrByWidth(rich(b).text().replace('\n', ' '), 60);
            case "date" -> "Date line";
            default -> isImage(b) ? "Picture" : headingKind(b) != null ? font.plainSubstrByWidth(rich(b).text(), 70)
                    : font.plainSubstrByWidth(RichText.plain(Objects.requireNonNullElse(b.entry.text(), "")).replace('\n', ' '), 70);
        };
    }

    private BoxLayout.Box geom(Box b) {
        return new BoxLayout.Box(b.x, b.y, Math.round(b.w * b.scale / 100f), Math.round(boxH(b) * b.scale / 100f));
    }

    // ---- push-aside layout (writing boxes only; scrapbook pieces float) -------------------------------

    private void settle(int side, int movedIdx) {
        List<Box> mine = new ArrayList<>();
        for (Box b : boxes) {
            if (b.side == side && !b.floating()) {
                mine.add(b);
            }
        }
        List<BoxLayout.Box> g = new ArrayList<>();
        mine.forEach(b -> g.add(geom(b)));
        int moved = movedIdx < 0 || movedIdx >= boxes.size() ? -1 : mine.indexOf(boxes.get(movedIdx));
        List<Integer> over = BoxLayout.resolve(g, moved, PW, PH, GAP);
        for (int i = 0; i < mine.size(); i++) {
            mine.get(i).x = g.get(i).x;
            mine.get(i).y = g.get(i).y;
        }
        if (side == 0 && !over.isEmpty()) {
            for (int i : over) {
                Box b = mine.get(i);
                b.side = 1;
                b.y = 0;
                place(b);
            }
            LogClient.get().showNotice("No room left on this page: it went onto the facing page.");
        } else if (side == 1 && !over.isEmpty()) {
            boolean moved2 = false;
            if (!leftLocked) {
                for (int i : over) {
                    Box b = mine.get(i);
                    List<BoxLayout.Box> left = new ArrayList<>();
                    boxes.stream().filter(o -> o.side == 0 && !o.floating()).forEach(o -> left.add(geom(o)));
                    BoxLayout.Box me = geom(b);
                    int fy = BoxLayout.freeY(left, b.x, me.w, me.h, PH, GAP);
                    if (fy >= 0) {
                        b.side = 0;
                        b.y = fy;
                        moved2 = true;
                    }
                }
            }
            LogClient.get().showNotice(moved2 ? "No room left on this page: it went onto the facing page."
                    : "This spread is full. Make a box smaller or move something to another page.");
        }
    }

    /** Put a writing box in the first free spot on its page. */
    private void place(Box b) {
        if (b.floating()) {
            if (!boxes.contains(b)) {
                boxes.add(b);
            }
            return;
        }
        List<BoxLayout.Box> others = new ArrayList<>();
        for (Box o : boxes) {
            if (o != b && o.side == b.side && !o.floating()) {
                others.add(geom(o));
            }
        }
        BoxLayout.Box me = geom(b);
        int fy = BoxLayout.freeY(others, b.x, me.w, me.h, PH, GAP);
        b.y = fy >= 0 ? fy : Math.max(0, PH - me.h);
        if (!boxes.contains(b)) {
            boxes.add(b);
        }
    }

    // ---- desk geometry ------------------------------------------------------------------------------

    private int trayW() {
        return Math.max(118, Math.min(180, (int) (width * 0.27f)));
    }

    private int propW() {
        return Math.max(132, Math.min(160, (int) (width * 0.24f)));
    }

    private int topH = 20;

    /** Height of the top tool row(s): they wrap on narrow windows, and the page sits below them. */
    private int top() {
        return topH;
    }

    private int bottom() {
        return height - 24;
    }

    private float s() {
        int rw = width - trayW() - propW() - 24, rh = bottom() - top() - 8;
        return Math.max(0.8f, Math.min(5f, Math.min(rw / (float) PW, rh / (float) PH)));
    }

    private int pageX(int side) {
        int rx = trayW() + 12, rw = width - trayW() - propW() - 24;
        return rx + (rw - Math.round(PW * s())) / 2;
    }

    private int pageY() {
        int rh = bottom() - top() - 8;
        return top() + 4 + Math.max(0, (rh - Math.round(PH * s())) / 2);
    }

    private boolean onPage(double mx, double my) {
        float s = s();
        return mx >= pageX(view) && mx < pageX(view) + PW * s && my >= pageY() && my < pageY() + PH * s;
    }

    // ---- widgets -----------------------------------------------------------------------------------

    @Override
    protected void init() {
        String q = search == null ? "" : search.getValue();
        search = new EditBox(font, 4, 20, trayW() - 8, 14, Component.literal("Search"));
        search.setHint(Component.literal("Search tags..."));
        search.setValue(q);
        search.setResponder(v -> trayScroll = 0);
        addRenderableWidget(search);
        LogClient.get().requestTab("photos", 0); // the tray's Gallery section
        String to = sendTo == null ? "" : sendTo.getValue();
        sendTo = new EditBox(font, 0, 0, 70, 12, Component.literal("Player"));
        sendTo.setHint(Component.literal("player name"));
        sendTo.setValue(to);
        sendTo.visible = false;
        addRenderableWidget(sendTo);
        String tn = templateName == null ? "" : templateName.getValue();
        templateName = new EditBox(font, 0, 0, 70, 12, Component.literal("Template name"));
        templateName.setHint(Component.literal("template name"));
        templateName.setValue(tn);
        templateName.visible = false;
        addRenderableWidget(templateName);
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

    // ---- undo for the whole page ----------------------------------------------------------------------

    private JsonObject snapshot() {
        JsonObject o = new JsonObject();
        JsonArray arr = new JsonArray();
        for (Box b : boxes) {
            JsonObject j = toBlock(b);
            j.addProperty("side", b.side);
            if (b.fresh) {
                j.addProperty("fresh", true);
                j.addProperty("freshText", rich(b).toJson());
            }
            arr.add(j);
        }
        o.add("boxes", arr);
        for (int s = 0; s < 2; s++) {
            if (paper[s] != null) {
                o.addProperty("paper" + s, paper[s]);
            }
            o.addProperty("aging" + s, aging[s]);
            o.add("doodles" + s, writeDoodles(doodles[s]));
        }
        return o;
    }

    private void restoreSnapshot(String json) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        boxes.clear();
        for (JsonElement e : Cfg.arr(o, "boxes")) {
            JsonObject j = e.getAsJsonObject();
            Box b = fromBlock(j, Cfg.i(j, "side", 0));
            if (b != null) {
                boxes.add(b);
            }
        }
        for (int s = 0; s < 2; s++) {
            paper[s] = Cfg.s(o, "paper" + s, null);
            aging[s] = Cfg.i(o, "aging" + s, 0);
            JsonObject d = new JsonObject();
            d.add("doodles", o.has("doodles" + s) ? o.get("doodles" + s) : new JsonArray());
            doodles[s] = readDoodles(d);
        }
        selected = null;
        multi.clear();
        editing = null;
        layoutDirty = true;
    }

    /** Call before any change to the page, so it can be undone. */
    private void mark() {
        pageUndo.push(snapshot().toString());
        if (pageUndo.size() > 80) {
            pageUndo.removeLast();
        }
        pageRedo.clear();
        layoutDirty = true;
    }

    private void pageUndo(boolean redoIt) {
        Deque<String> from = redoIt ? pageRedo : pageUndo, to = redoIt ? pageUndo : pageRedo;
        if (from.isEmpty()) {
            LogClient.get().showNotice(redoIt ? "Nothing to redo." : "Nothing to undo.");
            return;
        }
        to.push(snapshot().toString());
        restoreSnapshot(from.pop());
    }

    // ---- adding things ---------------------------------------------------------------------------

    private int topZ() {
        return boxes.stream().mapToInt(b -> b.z).max().orElse(0) + 1;
    }

    private void addText(String type, String text) {
        mark();
        Box b = new Box();
        b.kind = "entry";
        b.fresh = true;
        b.entry = new Messages.Entry("new:" + UUID.randomUUID(), tab, type, System.currentTimeMillis(), null, null, null, null, null,
                null, null, text, 0, false, false, null, new JsonObject());
        entries.put(b.entry.id(), b.entry);
        b.side = view;
        b.w = PW;
        b.z = 5;
        place(b);
        select(b);
        startEditing(b);
        caret = 0;
        anchor = rich(b).length(); // the placeholder is selected, so typing replaces it
    }

    private void addNote() {
        mark();
        List<JsonObject> hands = hands();
        Box b = new Box();
        b.kind = "note";
        b.text = "a note";
        b.font = hands.isEmpty() ? "caveat" : Cfg.s(hands.get(hands.size() > 1 ? 1 : 0), "id", "caveat");
        b.color = Palettes.INKS[0];
        b.side = view;
        b.x = 8;
        b.y = 8;
        b.w = 80;
        b.rot = -4;
        b.z = topZ();
        place(b);
        select(b);
        startEditing(b);
        caret = 0;
        anchor = rich(b).length();
    }

    private static int defaultWidth(String type) {
        return switch (type) {
            case "tape" -> 56;
            case "stamp", "postmark", "seal", "label" -> 38;
            case "note", "frame", "envelope" -> 72;
            case "ornament" -> 90;
            case "stain" -> 54;
            case "silhouette" -> 26;
            default -> 44;
        };
    }

    /** Put a catalog piece on the page at (px, py) in page units (its middle), or somewhere sensible. */
    private Box addAsset(String id, Double px, Double py) {
        return addAsset(id, px, py, false);
    }

    /** {@code insert}: a paper dragged onto the page becomes a loose sheet on it (vellum, ledger, graph) instead of the page's paper. */
    private Box addAsset(String id, Double px, Double py, boolean insert) {
        Scrap.Asset a = Scrap.get().asset(id);
        if (a == null) {
            return null;
        }
        if (!LogClient.get().unlocked(a)) {
            Messages.AchievementInfo u = LogClient.get().unlockerOf(a.group());
            LogClient.get().showNotice(u == null ? "That piece isn't unlocked yet." : "Locked: unlock it with \"" + u.name() + "\" (" + u.how() + ")");
            return null;
        }
        if ("paper".equals(a.type()) && !insert) {
            mark();
            paper[view] = a.id();
            remember(a.id());
            Sounds.rustle();
            LogClient.get().showNotice("This page is now on " + a.name() + ".");
            return null;
        }
        if ("cover".equals(a.type())) {
            JsonObject doc = JournalStyle.current().editable();
            doc.addProperty("cover-material", a.id());
            JournalStyle.save(doc);
            remember(a.id());
            LogClient.get().showNotice("Your book's cover is now " + a.name() + ". See it when you close the desk.");
            return null;
        }
        if (backingPick && selected != null && writable(selected)) {
            mark();
            selected.backing = a.id();
            backingPick = false;
            remember(a.id());
            LogClient.get().showNotice("The words now sit on " + a.name() + ".");
            return null;
        }
        mark();
        Box b = new Box();
        b.kind = "asset";
        b.ref = a.id();
        b.side = view;
        b.w = "paper".equals(a.type()) ? 74 : defaultWidth(a.type());
        b.h = 0;
        if ("paper".equals(a.type())) {
            b.opacity = 90;
            b.shadow = true;
        }
        int h = Scrap.get().heightFor(a.id(), b.w);
        if (h > PH * 0.7f) { // tall pieces are made to fit
            b.w = Math.max(16, Math.round(b.w * PH * 0.7f / h));
        }
        h = Scrap.get().heightFor(a.id(), b.w);
        double cx = px != null ? px : PW / 2.0 + (Math.random() * 40 - 20), cy = py != null ? py : PH / 2.0 + (Math.random() * 40 - 20);
        b.x = (int) Math.round(cx - b.w / 2.0);
        b.y = (int) Math.round(cy - h / 2.0);
        if (Set.of("sticker", "tape", "stamp", "postmark", "seal", "label", "flower", "pirate", "sailing", "tavern", "medieval").contains(a.type())) {
            b.rot = (int) (Math.random() * 14) - 7;
        }
        if ("silhouette".equals(a.type())) { // the stamp maker: shapes come out as inked rubber stamps
            b.tint = 0xFF8C2F1F;
            b.opacity = 80;
        }
        b.z = topZ();
        boxes.add(b);
        select(b);
        remember(a.id());
        Sounds.thunk();
        LogClient.get().scrapEvent("stickers-placed", a.id() + ":" + UUID.randomUUID());
        return b;
    }

    private void remember(String id) {
        recent.remove(id);
        recent.add(0, id);
        while (recent.size() > 24) {
            recent.remove(recent.size() - 1);
        }
    }

    private void toggleFav(String id) {
        if (!favs.remove(id)) {
            favs.add(0, id);
        }
    }

    private void select(Box b) {
        selected = b;
        multi.clear();
        if (b != null) {
            multi.add(b);
        }
        trashArmed = false;
        fontPicker = false;
    }

    /** The boxes an arrange action applies to: the whole group, or the multi-selection. */
    private List<Box> targets() {
        if (selected == null) {
            return List.of();
        }
        Set<Box> out = new LinkedHashSet<>(multi);
        out.add(selected);
        if (selected.group != null) {
            boxes.stream().filter(b -> selected.group.equals(b.group)).forEach(out::add);
        }
        return new ArrayList<>(out);
    }

    // ---- style actions ------------------------------------------------------------------------------

    private void setFont(String id) {
        if (selected == null) {
            return;
        }
        if (editing != null && isRich(editing) && hasSel()) {
            styleSelection(s -> s.withFont(id)); // a different hand inside the same box
        } else {
            mark();
            selected.font = id;
        }
        fontPicker = false;
    }

    private void size(int dir) {
        if (selected == null) {
            return;
        }
        if (editing != null && isRich(editing) && hasSel()) {
            styleSelection(s -> s.withSize(Math.max(0.6f, Math.min(2.5f, Math.round((s.size() + dir * 0.1f) * 10) / 10f))));
        } else {
            mark();
            for (Box b : targets()) {
                b.scale = Math.max(30, Math.min(300, b.scale + dir * 10));
            }
            settle(selected.side, boxes.indexOf(selected));
        }
    }

    private void ink(int c) {
        if (selected == null) {
            return;
        }
        if (editing != null && isRich(editing) && hasSel()) {
            styleSelection(s -> s.withColor(c));
        } else {
            mark();
            selected.color = c;
        }
    }

    private interface Setter {
        RichText.Style set(RichText.Style s, boolean v);
    }

    /** Bold, italic and so on: the selection while writing, the typing style at the caret, or the whole box. */
    private void toggle(java.util.function.Predicate<RichText.Style> has, Setter set) {
        Box b = editing != null ? editing : selected;
        if (b == null || !isRich(b)) {
            return;
        }
        if (editing != null && !hasSel()) {
            typing = set.set(typing, !has.test(typing));
            return;
        }
        RichText rt = rich(b);
        int a = editing != null ? Math.min(caret, anchor) : 0, z = editing != null ? Math.max(caret, anchor) : rt.length();
        boolean on = !rt.all(a, z, has);
        if (editing != null) {
            pushUndo(b);
        } else {
            mark();
        }
        rt.apply(a, z, s -> set.set(s, on));
        b.textDirty = true;
    }

    /** Apply a style change to the selection while writing, or to every letter of the box. */
    private void styleText(UnaryOperator<RichText.Style> f) {
        Box b = editing != null ? editing : selected;
        if (b == null || !isRich(b)) {
            return;
        }
        if (editing != null && hasSel()) {
            styleSelection(f);
            return;
        }
        if (editing != null) {
            typing = f.apply(typing);
            return;
        }
        mark();
        rich(b).apply(0, rich(b).length(), f);
        b.textDirty = true;
    }

    private void styleSelection(UnaryOperator<RichText.Style> f) {
        pushUndo(editing);
        rich(editing).apply(Math.min(caret, anchor), Math.max(caret, anchor), f);
        editing.textDirty = true;
    }

    private void turn(int d) {
        if (selected != null) {
            mark();
            for (Box b : targets()) {
                b.rot = Math.max(-180, Math.min(180, b.rot + d));
            }
        }
    }

    private void order(int d) {
        if (selected != null) {
            mark();
            for (Box b : targets()) {
                b.z += d;
            }
        }
    }

    private void moveToTab() {
        Box b = selected;
        minecraft.setScreen(new TabPickerScreen(this, tab, chosen -> {
            if (chosen != null && !chosen.equals(tab)) {
                try {
                    LogClient.get().moveEntry(b.entry.id(), chosen);
                    boxes.remove(b);
                    select(null);
                    layoutDirty = true;
                    LogClient.get().showNotice("Moved to " + chosen + ".");
                } catch (IOException e) {
                    LogClient.get().showNotice("Could not save locally: " + e.getMessage());
                }
            }
            minecraft.setScreen(this);
        }));
    }

    private void bin() {
        if (selected == null) {
            return;
        }
        if (!trashArmed) {
            trashArmed = true;
            return;
        }
        trashArmed = false;
        mark();
        for (Box b : targets()) {
            if ("entry".equals(b.kind) && !b.fresh) {
                try {
                    LogClient.get().hide(b.entry.id());
                    LogClient.get().showNotice("In the Trash. Restore it from there any time.");
                } catch (IOException e) {
                    LogClient.get().showNotice("Could not save locally: " + e.getMessage());
                    return;
                }
            }
            boxes.remove(b);
            if (editing == b) {
                editing = null;
            }
        }
        select(null);
    }

    private void duplicate() {
        if (selected == null) {
            return;
        }
        mark();
        String g = selected.group != null ? UUID.randomUUID().toString().substring(0, 8) : null;
        Box first = null;
        for (Box b : targets()) {
            if (!b.floating()) {
                continue; // pages are not copied (each is one entry in the book)
            }
            Box c = fromBlock(toBlock(b), b.side);
            if (c == null) {
                continue;
            }
            c.x += 8;
            c.y += 8;
            c.z = topZ();
            c.locked = false;
            c.group = g;
            boxes.add(c);
            if (first == null) {
                first = c;
            }
        }
        if (first == null) {
            LogClient.get().showNotice("Only scrapbook pieces and notes can be duplicated.");
        } else {
            select(first);
        }
    }

    private static final String[] STYLE_KEYS = {"font", "color", "align", "opacity", "tint", "flipX", "flipY", "shadow", "mask", "frame",
        "backing", "ls", "lh", "arc", "outline", "tshadow", "jitter", "dropcap", "list", "scale", "rot"};

    private void copyStyle() {
        if (selected == null) {
            return;
        }
        JsonObject all = toBlock(selected), out = new JsonObject();
        for (String k : STYLE_KEYS) {
            if (all.has(k)) {
                out.add(k, all.get(k));
            }
        }
        copiedStyle = out;
        LogClient.get().showNotice("Style copied. Pick another box and press Paste style.");
    }

    private void pasteStyle() {
        if (selected == null || copiedStyle == null) {
            return;
        }
        mark();
        for (Box b : targets()) {
            JsonObject j = toBlock(b);
            for (String k : STYLE_KEYS) {
                j.remove(k);
            }
            copiedStyle.entrySet().forEach(e -> j.add(e.getKey(), e.getValue()));
            Box c = fromBlock(j, b.side);
            if (c != null) {
                c.fresh = b.fresh;
                c.rich = b.rich;
                c.textDirty = b.textDirty;
                c.entry = b.entry;
                boxes.set(boxes.indexOf(b), c);
                if (b == selected) {
                    selected = c;
                }
            }
        }
        multi.clear();
        multi.add(selected);
    }

    private void groupSelection() {
        if (multi.size() < 2) {
            LogClient.get().showNotice("Shift-click two or more boxes first, then Group.");
            return;
        }
        mark();
        String g = UUID.randomUUID().toString().substring(0, 8);
        multi.forEach(b -> b.group = g);
        LogClient.get().showNotice("Grouped " + multi.size() + " boxes: they move together.");
    }

    private void ungroup() {
        if (selected == null || selected.group == null) {
            return;
        }
        mark();
        String g = selected.group;
        boxes.stream().filter(b -> g.equals(b.group)).forEach(b -> b.group = null);
    }

    // ---- kits and templates ------------------------------------------------------------------------

    /** A theme kit: a paper, a hand and a few pieces that go together. layout.yml "kits" can replace these. */
    private record Kit(String id, String name, String paper, String hand, List<String> pieces) {}

    private List<Kit> kits() {
        List<Kit> out = new ArrayList<>();
        for (JsonElement e : Cfg.arr(LogClient.get().config(), "kits")) {
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                List<String> pcs = new ArrayList<>();
                Cfg.arr(o, "pieces").forEach(p -> pcs.add(p.getAsString().toLowerCase(Locale.ROOT)));
                out.add(new Kit(Cfg.s(o, "id", "kit"), Cfg.s(o, "name", "Kit"), Cfg.s(o, "paper", null), Cfg.s(o, "hand", null), pcs));
            }
        }
        if (out.isEmpty()) {
            out.add(new Kit("pirate", "Pirate", "pa-21", "pirata", List.of("xp-01", "xp-05", "cu-24", "na-35")));
            out.add(new Kit("naturalist", "Naturalist", "pa-25", "imfell", List.of("eg-38", "eg-50", "fl-11", "eg-62")));
            out.add(new Kit("merchant", "Merchant", "pa-18", "specialelite", List.of("tk-20", "ps-03", "wx-04", "tk-17")));
            out.add(new Kit("explorer", "Explorer", "pa-01", "courier", List.of("na-21", "na-31", "na-43", "tk-26")));
            out.add(new Kit("tavern", "Tavern", "pa-24", "unifraktur", List.of("xt-18", "xt-02", "xt-12", "xt-06")));
            out.add(new Kit("medieval", "Medieval", "pa-08", "unifraktur", List.of("xm-05", "xm-18", "xm-14", "wx-12")));
        }
        return out;
    }

    private void applyKit(Kit k) {
        mark();
        Scrap.Asset p = Scrap.get().asset(k.paper());
        int skipped = 0;
        if (p != null && LogClient.get().unlocked(p)) {
            paper[view] = p.id();
        }
        for (Box b : boxes) {
            if (b.side == view && writable(b) && k.hand() != null) {
                b.font = k.hand();
            }
        }
        int[][] corners = {{4, 4}, {PW - 40, 6}, {6, PH - 40}, {PW - 42, PH - 42}};
        int i = 0;
        for (String id : k.pieces()) {
            Scrap.Asset a = Scrap.get().asset(id);
            if (a == null || !LogClient.get().unlocked(a)) {
                skipped++;
                continue;
            }
            Box b = new Box();
            b.kind = "asset";
            b.ref = a.id();
            b.side = view;
            b.w = 34;
            b.x = corners[i % 4][0];
            b.y = corners[i % 4][1];
            b.rot = (int) (Math.random() * 16) - 8;
            b.z = topZ();
            boxes.add(b);
            i++;
        }
        LogClient.get().showNotice(k.name() + " kit applied" + (skipped > 0 ? " (" + skipped + " locked piece(s) left out)." : "."));
    }

    private List<JsonObject> templates() {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : Cfg.arr(JournalStyle.current().doc(), "page-templates")) {
            if (e.isJsonObject()) {
                out.add(e.getAsJsonObject());
            }
        }
        return out;
    }

    /** This page as a reusable layout: pieces as they are, writing boxes as empty notes to fill. */
    private JsonObject layoutOf(int side) {
        JsonObject t = new JsonObject();
        if (paper[side] != null) {
            t.addProperty("paper", paper[side]);
        }
        t.addProperty("aging", aging[side]);
        JsonArray arr = new JsonArray();
        for (Box b : boxes) {
            if (b.side != side) {
                continue;
            }
            JsonObject j = toBlock(b);
            if (!b.floating()) {
                j.addProperty("kind", "note");
                j.remove("entry");
                j.remove("part");
                j.addProperty("text", headingKind(b) != null ? "A heading" : isImage(b) ? "[a picture here]" : "Your words here");
            }
            arr.add(j);
        }
        t.add("blocks", arr);
        t.add("doodles", writeDoodles(doodles[side]));
        return t;
    }

    private void saveTemplate() {
        String name = templateName.getValue().isBlank() ? "Page " + (templates().size() + 1) : templateName.getValue().trim();
        JsonObject t = layoutOf(view);
        t.addProperty("name", name);
        JsonObject doc = JournalStyle.current().editable();
        JsonArray arr = doc.has("page-templates") && doc.get("page-templates").isJsonArray() ? doc.getAsJsonArray("page-templates") : new JsonArray();
        arr.add(t);
        while (arr.size() > 20) {
            arr.remove(0);
        }
        doc.add("page-templates", arr);
        JournalStyle.save(doc);
        templateName.setValue("");
        LogClient.get().scrapEvent("templates-saved", name);
        LogClient.get().showNotice("Saved \"" + name + "\" to your templates.");
    }

    private void applyTemplate(JsonObject t) {
        mark();
        if (t.has("paper")) {
            paper[view] = Cfg.s(t, "paper", null);
        }
        aging[view] = Cfg.i(t, "aging", aging[view]);
        int z = topZ();
        for (JsonElement e : Cfg.arr(t, "blocks")) {
            Box b = fromBlock(e.getAsJsonObject(), view);
            if (b != null && b.floating()) {
                b.z += z;
                boxes.add(b);
            }
        }
        doodles[view].addAll(readDoodles(t));
        LogClient.get().showNotice("Template laid out. Fill in the notes, or replace them with your own pages.");
    }

    private void deleteTemplate(int idx) {
        JsonObject doc = JournalStyle.current().editable();
        if (doc.has("page-templates") && doc.get("page-templates").isJsonArray() && idx < doc.getAsJsonArray("page-templates").size()) {
            doc.getAsJsonArray("page-templates").remove(idx);
            JournalStyle.save(doc);
        }
    }

    private void sendLayout() {
        String who = sendTo.getValue().trim();
        if (who.isEmpty()) {
            LogClient.get().showNotice("Type a player's name first.");
            return;
        }
        JsonObject am = existing[view];
        if (am == null || !am.has("_id") || layoutDirty) {
            LogClient.get().showNotice("Press Done once to save this page, then open it again and send it.");
            return;
        }
        LogClient.get().entryAction("send-layout", am.get("_id").getAsString(), who);
        sendTo.setValue("");
    }

    // ---- writing in a box ---------------------------------------------------------------------------

    private boolean hasSel() {
        return caret != anchor;
    }

    private void startEditing(Box b) {
        editing = b;
        caret = anchor = rich(b).length();
        typing = caret > 0 ? rich(b).styleAt(caret - 1) : RichText.Style.PLAIN;
        undo.clear();
        redo.clear();
    }

    private void stopEditing() {
        if (editing != null && "note".equals(editing.kind)) {
            editing.text = rich(editing).text();
            if (editing.text.isBlank()) {
                boxes.remove(editing);
                select(null);
            }
            layoutDirty = true;
        }
        if (editing != null && !editing.floating()) {
            settle(editing.side, boxes.indexOf(editing));
        }
        editing = null;
    }

    private void pushUndo(Box b) {
        undo.push(new Snap(rich(b).toJson(), caret, anchor));
        if (undo.size() > 100) {
            undo.removeLast();
        }
        redo.clear();
    }

    private void restore(Deque<Snap> from, Deque<Snap> to) {
        if (editing == null || from.isEmpty()) {
            return;
        }
        to.push(new Snap(rich(editing).toJson(), caret, anchor));
        Snap s = from.pop();
        editing.rich = RichText.parse(s.json());
        caret = Math.min(s.caret(), editing.rich.length());
        anchor = Math.min(s.anchor(), editing.rich.length());
        editing.textDirty = true;
    }

    private void typeText(String s) {
        RichText rt = rich(editing);
        long now = System.currentTimeMillis();
        if (now - lastTypeAt > 800 || hasSel() || s.length() > 1) {
            pushUndo(editing); // a burst of typing is one undo step
        }
        lastTypeAt = now;
        if (hasSel()) {
            int a = Math.min(caret, anchor);
            if (a == 0 && Math.max(caret, anchor) == rt.length() && rt.length() > 0) {
                typing = rt.styleAt(0);
            }
            rt.delete(a, Math.max(caret, anchor));
            caret = a;
        }
        if (!isRich(editing) && editing.entry != null) {
            s = s.replace("\n", " ");
        }
        rt.insert(caret, s, isRich(editing) ? typing : RichText.Style.PLAIN);
        caret += s.length();
        anchor = caret;
        editing.textDirty = true;
        if (now - lastScratch > 110) {
            Sounds.scratch();
            lastScratch = now;
        }
    }

    private void deleteRange(int a, int z) {
        if (a >= z) {
            return;
        }
        pushUndo(editing);
        rich(editing).delete(a, z);
        caret = anchor = a;
        editing.textDirty = true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (editing != null && event.isAllowedChatCharacter() && !anyFieldFocused()) {
            typeText(event.codepointAsString());
            return true;
        }
        return super.charTyped(event);
    }

    private boolean anyFieldFocused() {
        return search.isFocused() || sendTo.isFocused() && sendTo.visible || templateName.isFocused() && templateName.visible;
    }

    private boolean editKey(KeyEvent event) {
        RichText rt = rich(editing);
        boolean ctrl = event.hasControlDown(), shift = event.hasShiftDown();
        if (ctrl && Keys.matches(Keys.bold, event)) {
            toggle(RichText.Style::bold, (st, v) -> st.withBold(v));
            return true;
        }
        if (ctrl && Keys.matches(Keys.italic, event)) {
            toggle(RichText.Style::italic, (st, v) -> st.withItalic(v));
            return true;
        }
        if (ctrl && Keys.matches(Keys.underline, event)) {
            toggle(RichText.Style::underline, (st, v) -> st.withUnderline(v));
            return true;
        }
        if (ctrl && Keys.matches(Keys.strike, event)) {
            toggle(RichText.Style::strike, (st, v) -> st.withStrike(v));
            return true;
        }
        if (ctrl && Keys.matches(Keys.bigger, event)) {
            size(1);
            return true;
        }
        if (ctrl && Keys.matches(Keys.smaller, event)) {
            size(-1);
            return true;
        }
        if (event.isSelectAll()) {
            anchor = 0;
            caret = rt.length();
            return true;
        }
        if (event.isCopy() || event.isCut()) {
            if (hasSel()) {
                minecraft.keyboardHandler.setClipboard(rt.text().substring(Math.min(caret, anchor), Math.max(caret, anchor)));
                if (event.isCut()) {
                    deleteRange(Math.min(caret, anchor), Math.max(caret, anchor));
                }
            }
            return true;
        }
        if (event.isPaste()) {
            String clip = minecraft.keyboardHandler.getClipboard().replace("\r", "");
            if (!clip.isEmpty()) {
                typeText(clip.length() > 4000 ? clip.substring(0, 4000) : clip);
            }
            return true;
        }
        if (ctrl && event.key() == GLFW.GLFW_KEY_Z) {
            restore(undo, redo);
            return true;
        }
        if (ctrl && event.key() == GLFW.GLFW_KEY_Y) {
            restore(redo, undo);
            return true;
        }
        switch (event.key()) {
            case GLFW.GLFW_KEY_ESCAPE -> stopEditing();
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (headingKind(editing) != null) {
                    stopEditing(); // a heading is one line: Enter finishes it
                } else {
                    typeText("\n");
                }
            }
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (hasSel()) {
                    deleteRange(Math.min(caret, anchor), Math.max(caret, anchor));
                } else if (caret > 0) {
                    int from = ctrl ? wordStart(rt.text(), caret) : caret - 1;
                    deleteRange(from, caret);
                }
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (hasSel()) {
                    deleteRange(Math.min(caret, anchor), Math.max(caret, anchor));
                } else if (caret < rt.length()) {
                    deleteRange(caret, caret + 1);
                }
            }
            case GLFW.GLFW_KEY_LEFT -> moveCaret(ctrl ? wordStart(rt.text(), caret) : Math.max(0, caret - 1), shift);
            case GLFW.GLFW_KEY_RIGHT -> moveCaret(ctrl ? wordEnd(rt.text(), caret) : Math.min(rt.length(), caret + 1), shift);
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> {
                List<RichRender.Line> ls = lines(editing);
                int[] xy = caretXY(editing, ls, caret);
                int ny = xy[1] + (event.key() == GLFW.GLFW_KEY_UP ? -2 : xy[2] + 2);
                moveCaret(ny < 0 ? 0 : indexAt(editing, ls, xy[0], ny), shift);
            }
            case GLFW.GLFW_KEY_HOME -> moveCaret(ctrl ? 0 : lineOf(lines(editing), caret).start(), shift);
            case GLFW.GLFW_KEY_END -> moveCaret(ctrl ? rt.length() : lineOf(lines(editing), caret).end(), shift);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void moveCaret(int to, boolean shift) {
        caret = Math.max(0, Math.min(rich(editing).length(), to));
        if (!shift) {
            anchor = caret;
        }
        if (caret > 0 && !hasSel()) {
            typing = rich(editing).styleAt(caret - 1);
        }
    }

    private static int wordStart(String t, int i) {
        int k = i;
        while (k > 0 && t.charAt(k - 1) == ' ') {
            k--;
        }
        while (k > 0 && t.charAt(k - 1) != ' ' && t.charAt(k - 1) != '\n') {
            k--;
        }
        return k;
    }

    private static int wordEnd(String t, int i) {
        int k = i;
        while (k < t.length() && t.charAt(k) == ' ') {
            k++;
        }
        while (k < t.length() && t.charAt(k) != ' ' && t.charAt(k) != '\n') {
            k++;
        }
        return k;
    }

    // ---- caret geometry (box-local, at scale 100) ---------------------------------------------------------

    private RichRender.Line lineOf(List<RichRender.Line> ls, int idx) {
        RichRender.Line best = ls.isEmpty() ? new RichRender.Line(List.of(), 0, lh, 0, 0) : ls.get(0);
        for (RichRender.Line l : ls) {
            if (l.start() <= idx) {
                best = l;
            }
        }
        return best;
    }

    private int lineOffset(Box b, RichRender.Line l) {
        int lw = 0;
        for (RichRender.Piece p : l.pieces()) {
            if (!p.drop()) {
                lw = Math.max(lw, p.x() + p.width() - l.indent());
            }
        }
        int inner = b.w - 2 * pad(b);
        String al = element(b).align();
        return pad(b) + ("center".equals(al) ? (inner - lw - l.indent()) / 2 : "right".equals(al) ? inner - lw - l.indent() : 0);
    }

    /** x, y and line height of the caret before character {@code idx}. */
    private int[] caretXY(Box b, List<RichRender.Line> ls, int idx) {
        RichRender.Line l = lineOf(ls, idx);
        int off = lineOffset(b, l);
        int x = off + l.indent();
        for (RichRender.Piece p : l.pieces()) {
            if (p.drop()) {
                if (idx == 0) {
                    return new int[] {pad(b), pad(b) + l.y(), l.height()};
                }
                continue;
            }
            if (idx >= p.end()) {
                x = off + p.x() + p.width();
            } else if (idx > p.start()) {
                x = off + p.x() + prefixWidth(b, p, idx - p.start());
                break;
            } else {
                x = off + p.x();
                break;
            }
        }
        return new int[] {x, pad(b) + l.y(), l.height()};
    }

    private int prefixWidth(Box b, RichRender.Piece p, int chars) {
        String sub = p.text().substring(0, Math.min(chars, p.text().length()));
        FormattedCharSequence seq = Component.literal(sub).withStyle(p.mc()).getVisualOrderText();
        return Math.round((font.width(seq) + b.spacing * sub.length()) * p.scale());
    }

    private int indexAt(Box b, List<RichRender.Line> ls, double lx, double ly) {
        if (ls.isEmpty()) {
            return 0;
        }
        ly -= pad(b);
        RichRender.Line line = ls.get(ls.size() - 1);
        for (RichRender.Line l : ls) {
            if (ly < l.y() + l.height()) {
                line = l;
                break;
            }
        }
        int off = lineOffset(b, line);
        int best = line.start();
        double bestD = Double.MAX_VALUE;
        for (RichRender.Piece p : line.pieces()) {
            if (p.drop()) {
                continue;
            }
            for (int k = 0; k <= p.text().length(); k++) {
                double cx = off + p.x() + prefixWidth(b, p, k);
                double d = Math.abs(cx - lx);
                if (d < bestD) {
                    bestD = d;
                    best = p.start() + k;
                }
            }
        }
        return Math.min(best, line.end() < rich(b).length() && line.end() > line.start() && best == line.end() ? line.end() : best);
    }

    // ---- input: the page ------------------------------------------------------------------------------

    /** Box-local point (at scale 100) under the mouse, honouring turn and size. */
    private double[] local(Box b, double mx, double my) {
        float s = s();
        double px = (mx - pageX(b.side)) / s, py = (my - pageY()) / s;
        double dx = px - b.x, dy = py - b.y;
        double a = -Math.toRadians(b.rot);
        return new double[] {(dx * Math.cos(a) - dy * Math.sin(a)) / (b.scale / 100.0), (dx * Math.sin(a) + dy * Math.cos(a)) / (b.scale / 100.0)};
    }

    /** 0 none, 1 body, 2 width handle, 3 turn handle, 4 height handle (stretch). */
    private int hit(Box b, double mx, double my) {
        if (b.side != view || b.hidden) {
            return 0;
        }
        double[] l = local(b, mx, my);
        int h = boxH(b);
        if (b == selected && !b.locked) {
            if (Math.abs(l[0] - b.w) < 4 && Math.abs(l[1]) < 4) {
                return 3;
            }
            if (Math.abs(l[0] - b.w) < 3 && l[1] > 4 && l[1] < h) {
                return 2;
            }
            if (("asset".equals(b.kind) || writable(b)) && Math.abs(l[1] - h) < 3 && l[0] > 4 && l[0] < b.w - 4) {
                return 4;
            }
        }
        return l[0] >= 0 && l[0] < b.w && l[1] >= 0 && l[1] < h ? 1 : 0;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        // panels first (drawn immediate-mode last frame)
        for (int i = hots.size() - 1; i >= 0; i--) {
            Hot h = hots.get(i);
            if (e.x() >= h.x0() && e.x() < h.x1() && e.y() >= h.y0() && e.y() < h.y1()) {
                Runnable r = e.button() == 1 ? h.right() : h.click();
                if (r != null) {
                    if (editing != null && !onPage(e.x(), e.y()) && h.click() != null && !isStyleHot()) {
                        stopEditing();
                    }
                    r.run();
                    Sounds.click();
                }
                return true;
            }
        }
        if (super.mouseClicked(e, dbl)) {
            return true;
        }
        if (!onPage(e.x(), e.y())) {
            return false;
        }
        double px = (e.x() - pageX(view)) / s(), py = (e.y() - pageY()) / s();
        if (doodling) {
            mark();
            liveStroke = new Stroke(doodleColor, doodleWidth, new ArrayList<>());
            liveStroke.pts().add(new int[] {(int) Math.round(px), (int) Math.round(py)});
            doodles[view].add(liveStroke);
            return true;
        }
        if (editing != null && hit(editing, e.x(), e.y()) == 1) {
            double[] l = local(editing, e.x(), e.y());
            int idx = indexAt(editing, lines(editing), l[0], l[1]);
            if (dbl) { // double-click selects a word
                anchor = wordStart(rich(editing).text(), idx);
                caret = wordEnd(rich(editing).text(), idx);
            } else {
                caret = idx;
                if (!e.hasShiftDown()) {
                    anchor = idx;
                }
            }
            mouseSelecting = true;
            return true;
        }
        if (editing != null) {
            stopEditing();
        }
        List<Box> order = new ArrayList<>(boxes);
        order.sort((a, b) -> Integer.compare(b.z, a.z)); // top first
        for (Box b : order) {
            int h = hit(b, e.x(), e.y());
            if (h <= 0) {
                continue;
            }
            if (e.hasShiftDown()) { // build a multi-selection for grouping
                if (!multi.remove(b)) {
                    multi.add(b);
                }
                selected = b;
                return true;
            }
            // a checklist mark ticks on and off
            if (b.list != null && "check".equals(b.list) && writable(b)) {
                double[] l = local(b, e.x(), e.y());
                for (RichRender.Line ln : lines(b)) {
                    if (ln.marker() != null && l[0] < ln.indent() + pad(b) && l[1] >= ln.y() + pad(b) && l[1] < ln.y() + ln.height() + pad(b)) {
                        mark();
                        int para = RichRender.paragraphOf(rich(b).text(), ln.start());
                        if (!b.checked.remove(para)) {
                            b.checked.add(para);
                        }
                        return true;
                    }
                }
            }
            boolean again = b == selected;
            if (!targets().contains(b) || multi.size() <= 1) {
                select(b);
            }
            if ((dbl || again && h == 1) && writable(b) && !b.locked) {
                startEditing(b);
                double[] l = local(b, e.x(), e.y());
                caret = anchor = indexAt(b, lines(b), l[0], l[1]);
                return true;
            }
            if (b.locked && h == 1) {
                LogClient.get().showNotice("Locked in place. Unlock it in Arrange to move it.");
                return true;
            }
            mark();
            dragMode = h;
            dragDX = px - b.x;
            dragDY = py - b.y;
            return true;
        }
        select(null);
        return false;
    }

    private boolean isStyleHot() {
        return propTab == 0;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (dragAsset != null) {
            dragAssetMoved |= Math.hypot(e.x() - dragAssetX, e.y() - dragAssetY) > 4;
            return true;
        }
        if (liveStroke != null) {
            double px = (e.x() - pageX(view)) / s(), py = (e.y() - pageY()) / s();
            int[] last = liveStroke.pts().get(liveStroke.pts().size() - 1);
            int nx = (int) Math.round(Math.max(0, Math.min(PW, px))), ny = (int) Math.round(Math.max(0, Math.min(PH, py)));
            if (Math.abs(nx - last[0]) + Math.abs(ny - last[1]) >= 2 && totalDoodlePoints() < 700) {
                liveStroke.pts().add(new int[] {nx, ny});
            }
            return true;
        }
        if (editing != null && mouseSelecting) {
            double[] l = local(editing, e.x(), e.y());
            caret = indexAt(editing, lines(editing), l[0], Math.max(0, l[1]));
            return true;
        }
        if (selected == null || dragMode == 0) {
            return super.mouseDragged(e, dx, dy);
        }
        float s = s();
        double px = (e.x() - pageX(view)) / s, py = (e.y() - pageY()) / s;
        switch (dragMode) {
            case 1 -> {
                int nx = (int) Math.round(px - dragDX), ny = (int) Math.round(py - dragDY);
                if (!selected.floating() && snap) {
                    ny = Math.round(ny / (float) lh) * lh;
                }
                int[] sn = snapTo(selected, nx, ny);
                int ddx = sn[0] - selected.x, ddy = sn[1] - selected.y;
                for (Box b : targets()) {
                    if (!b.locked) {
                        b.x += ddx;
                        b.y += ddy;
                    }
                }
            }
            case 2 -> selected.w = Math.max(12, Math.min(PW * 2, (int) Math.round(px - selected.x)));
            case 3 -> {
                int r = (int) Math.round(Math.toDegrees(Math.atan2(py - selected.y, px - selected.x)));
                selected.rot = e.hasShiftDown() ? r : Math.round(r / 5f) * 5;
            }
            case 4 -> {
                double[] l = local(selected, e.x(), e.y());
                selected.h = Math.max(8, (int) Math.round(l[1]));
            }
            default -> { }
        }
        layoutDirty = true;
        return true;
    }

    private int totalDoodlePoints() {
        int n = 0;
        for (List<Stroke> l : doodles) {
            for (Stroke s : l) {
                n += s.pts().size();
            }
        }
        return n;
    }

    /** Edges and middles snap to the page and to other boxes; the matching guide lines are shown. */
    private int[] snapTo(Box b, int nx, int ny) {
        guideX = null;
        guideY = null;
        if (!snap) {
            return new int[] {nx, ny};
        }
        BoxLayout.Box me = geom(b);
        int w = me.w, h = me.h;
        List<Integer> xs = new ArrayList<>(List.of(0, PW / 2, PW)), ys = new ArrayList<>(List.of(0, PH / 2, PH));
        for (Box o : boxes) {
            if (o == b || o.side != view || o.hidden || targets().contains(o)) {
                continue;
            }
            BoxLayout.Box g = geom(o);
            xs.add(g.x);
            xs.add(g.x + g.w / 2);
            xs.add(g.x + g.w);
            ys.add(g.y);
            ys.add(g.y + g.h / 2);
            ys.add(g.y + g.h);
        }
        int bestX = nx, bestY = ny, dX = 4, dY = 4;
        for (int c : xs) {
            for (int edge : new int[] {0, w / 2, w}) {
                int d = Math.abs(nx + edge - c);
                if (d < dX) {
                    dX = d;
                    bestX = c - edge;
                    guideX = new int[] {c};
                }
            }
        }
        for (int c : ys) {
            for (int edge : new int[] {0, h / 2, h}) {
                int d = Math.abs(ny + edge - c);
                if (d < dY) {
                    dY = d;
                    bestY = c - edge;
                    guideY = new int[] {c};
                }
            }
        }
        return new int[] {bestX, bestY};
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        mouseSelecting = false;
        if (dragPicture != null) {
            Messages.Entry pic = dragPicture;
            dragPicture = null;
            if (!dragAssetMoved) {
                addPicture(pic, null, null);
            } else if (onPage(e.x(), e.y())) {
                addPicture(pic, (e.x() - pageX(view)) / s(), (e.y() - pageY()) / s());
            }
            return true;
        }
        if (dragAsset != null) {
            String id = dragAsset;
            dragAsset = null;
            if (!dragAssetMoved) {
                addAsset(id, null, null);
            } else if (onPage(e.x(), e.y())) {
                addAsset(id, (e.x() - pageX(view)) / s(), (e.y() - pageY()) / s(), true);
            }
            return true;
        }
        if (liveStroke != null) {
            if (liveStroke.pts().size() < 2) {
                doodles[view].remove(liveStroke);
            }
            liveStroke = null;
            return true;
        }
        if (dragMode != 0 && selected != null) {
            if (dragMode != 3 && !selected.floating()) { // dropping a writing box: the others make room
                settle(selected.side, boxes.indexOf(selected));
                settle(1 - selected.side, -1);
            }
            Sounds.rustle();
        }
        guideX = null;
        guideY = null;
        dragMode = 0;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        int step = sy > 0 ? -1 : 1;
        if (x < trayW()) {
            if (x < 58) {
                catScroll = Math.max(0, catScroll + step);
            } else {
                trayScroll = Math.max(0, trayScroll + step);
            }
            return true;
        }
        if (x > width - propW()) {
            if (fontPicker) {
                fontScroll = Math.max(0, fontScroll + step);
            } else {
                propScroll = Math.max(0, propScroll + step * 12);
            }
            return true;
        }
        if (selected != null && editing == null) {
            size(sy > 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, sx, sy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (anyFieldFocused()) {
            if (event.isEscape()) {
                search.setFocused(false);
                sendTo.setFocused(false);
                templateName.setFocused(false);
                return true;
            }
            return super.keyPressed(event);
        }
        if (editing != null && editKey(event)) {
            return true;
        }
        if (editing != null) {
            return true; // keys while writing are for the words, not the game
        }
        boolean ctrl = event.hasControlDown();
        if (ctrl && event.key() == GLFW.GLFW_KEY_Z) {
            pageUndo(event.hasShiftDown());
            return true;
        }
        if (ctrl && event.key() == GLFW.GLFW_KEY_Y) {
            pageUndo(true);
            return true;
        }
        if (ctrl && event.key() == GLFW.GLFW_KEY_D) {
            duplicate();
            return true;
        }
        if (selected != null) {
            if (Keys.matches(Keys.forward, event)) {
                order(1);
                return true;
            }
            if (Keys.matches(Keys.backward, event)) {
                order(-1);
                return true;
            }
            if (Keys.matches(Keys.binBox, event)) {
                trashArmed = true;
                bin();
                return true;
            }
            int step = event.hasShiftDown() ? 6 : 1;
            int ddx = 0, ddy = 0;
            switch (event.key()) {
                case GLFW.GLFW_KEY_LEFT -> ddx = -step;
                case GLFW.GLFW_KEY_RIGHT -> ddx = step;
                case GLFW.GLFW_KEY_UP -> ddy = -step;
                case GLFW.GLFW_KEY_DOWN -> ddy = step;
                case GLFW.GLFW_KEY_ENTER -> {
                    if (writable(selected)) {
                        startEditing(selected);
                    }
                    return true;
                }
                default -> {
                    return checkNewText(event);
                }
            }
            mark();
            for (Box b : targets()) {
                if (!b.locked) {
                    b.x += ddx;
                    b.y = Math.max(-20, b.y + ddy);
                }
            }
            if (!selected.floating()) {
                settle(selected.side, boxes.indexOf(selected));
            }
            return true;
        }
        return checkNewText(event);
    }

    private boolean checkNewText(KeyEvent event) {
        if (Keys.matches(Keys.newText, event)) {
            addText("journal-page", "New page");
            return true;
        }
        if (event.isEscape()) {
            if (fontPicker || doodling || backingPick) {
                fontPicker = doodling = backingPick = false;
                return true;
            }
            save(); // Esc keeps what you did; Cancel throws it away
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    /** Development autopilot: drag a box onto another (it moves aside), bold part of a text, add a chapter, place a sticker. */
    public void autopilotDemo() {
        Box first = boxes.stream().filter(b -> b.side == 0 && !b.floating()).findFirst().orElse(null);
        Box second = boxes.stream().filter(b -> b.side == 0 && b != first && !b.floating()).findFirst().orElse(null);
        if (first != null && second != null) {
            second.y = first.y + 2; // dropped on top of the first
            select(second);
            settle(0, boxes.indexOf(second));
        }
        Box txt = boxes.stream().filter(b -> isRich(b) && !"note".equals(b.kind)).findFirst().orElse(null);
        if (txt != null) {
            select(txt);
            startEditing(txt);
            anchor = 0;
            caret = Math.min(5, rich(txt).length());
            toggle(RichText.Style::bold, (st, v) -> st.withBold(v));
            styleSelection(s -> s.withColor(0xFFB02E26).withHighlight(0x70FFE066));
            stopEditing();
        }
        addText("chapter", "New chapter");
        typeText("Chapter One: The Voyage");
        stopEditing();
        for (Scrap.Asset a : Scrap.get().assets().values()) {
            if (LogClient.get().unlocked(a) && !"paper".equals(a.type()) && !"cover".equals(a.type())) {
                addAsset(a.id(), 30.0, 30.0);
                break;
            }
        }
        layoutDirty = true;
    }

    /** Autopilot: Done. */
    public void autopilotSave() {
        save();
    }

    /** Autopilot: a scrapbook page on the facing page: paper, aging, a kit, tape, a curved outlined note, a doodle. */
    public void autopilotScrapbook() {
        view = leftLocked ? 1 : view;
        Scrap.Asset pa = Scrap.get().asset("pa-02");
        if (pa != null) {
            addAsset(pa.id(), null, null);
        }
        aging[view] = 40;
        kits().stream().filter(k -> "pirate".equals(k.id())).findFirst().ifPresent(this::applyKit);
        Box tape = addAsset("tp-03", 70.0, 20.0);
        if (tape != null) {
            tape.h = Scrap.get().heightFor("tp-03", tape.w);
            tape.w = 90;
            tape.rot = -8;
        }
        Box stamp = addAsset("ps-01", 110.0, 120.0);
        Box tag = addAsset("tk-17", 40.0, 120.0);
        if (tag != null) {
            tag.flap = true;
        }
        addNote();
        typeText("Voyage to the Isles");
        Box note = editing;
        stopEditing();
        if (note != null) {
            note.x = 14;
            note.y = 60;
            note.w = 110;
            note.rot = 0;
            note.arc = 60;
            note.outline = 0xFFF4ECD8;
            note.font = "pirata";
            note.color = 0xFF8C2F1F;
            note.scale = 140;
        }
        Stroke s = new Stroke(0xFF8C2F1F, 1, new ArrayList<>());
        for (int i = 0; i <= 20; i++) {
            double t = i / 20.0 * Math.PI * 2;
            s.pts().add(new int[] {(int) (110 + 18 * Math.cos(t)), (int) (120 + 14 * Math.sin(t))});
        }
        doodles[view].add(s);
        select(stamp);
        propTab = 0;
        layoutDirty = true;
    }

    /** Autopilot: switch tray tab (e.g. "stamp") and search text. */
    /** Autopilot: open the tray's Gallery and pin the newest picture onto the page. */
    public void autopilotGallery() {
        trayCat = "gallery";
        trayScroll = 0;
        search.setValue("");
        List<Messages.Entry> pics = galleryPictures();
        LogClient.LOG.warn("autopilot: the tray's Gallery holds {} pictures", pics.size());
        if (!pics.isEmpty()) {
            addPicture(pics.get(0), 70.0, 70.0);
        }
    }

    public void autopilotTray(String cat, String query) {
        trayCat = cat;
        search.setValue(query == null ? "" : query);
    }

    /** Autopilot: place a sticker from the collection or the first unlocked piece. */
    public void autopilotPlaceSticker() {
        for (Messages.StickerOwned st : LogClient.get().stickers()) {
            String id = st.texture() == null ? null : st.texture().substring(st.texture().lastIndexOf('/') + 1);
            if (id != null && Scrap.get().asset(id) != null) {
                addAsset(id, 100.0, 40.0);
                return;
            }
        }
        autopilotDemo();
    }

    // ---- saving --------------------------------------------------------------------------------

    private static boolean styled(RichText rt) {
        return rt.runs().stream().anyMatch(r -> !r.style().equals(RichText.Style.PLAIN));
    }

    private static JsonArray writeDoodles(List<Stroke> list) {
        JsonArray arr = new JsonArray();
        for (Stroke s : list) {
            JsonObject o = new JsonObject();
            o.addProperty("c", JournalStyle.hex(s.color()));
            o.addProperty("w", s.width());
            StringBuilder sb = new StringBuilder();
            for (int[] p : s.pts()) {
                if (!sb.isEmpty()) {
                    sb.append(';');
                }
                sb.append(p[0]).append(',').append(p[1]);
            }
            o.addProperty("p", sb.toString());
            arr.add(o);
        }
        return arr;
    }

    /** One box as an arrangement block. Defaults are left out to keep pages small. */
    private JsonObject toBlock(Box b) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", "date".equals(b.kind) ? "entry" : b.kind);
        if (b.entry != null) {
            o.addProperty("entry", b.entry.id());
        }
        if ("date".equals(b.kind)) {
            o.addProperty("part", "date");
        }
        if ("note".equals(b.kind)) {
            RichText rt = rich(b);
            o.addProperty("text", rt.text());
            if (styled(rt)) {
                o.addProperty("rich", rt.toJson());
            }
        }
        if (b.ref != null) {
            o.addProperty("ref", b.ref);
        }
        put(o, "font", b.font);
        if (b.color != null) {
            o.addProperty("color", JournalStyle.hex(b.color));
        }
        put(o, "align", b.align);
        put(o, "frame", b.frame);
        o.addProperty("x", b.x);
        o.addProperty("y", b.y);
        o.addProperty("w", b.w);
        if (b.h > 0) {
            o.addProperty("h", b.h);
        }
        if (b.rot != 0) {
            o.addProperty("rot", b.rot);
        }
        if (b.scale != 100) {
            o.addProperty("scale", b.scale);
        }
        o.addProperty("z", b.z);
        if (b.opacity != 100) {
            o.addProperty("opacity", b.opacity);
        }
        if (b.tint != null) {
            o.addProperty("tint", JournalStyle.hex(b.tint));
        }
        flag(o, "flipX", b.flipX);
        flag(o, "flipY", b.flipY);
        flag(o, "shadow", b.shadow);
        flag(o, "locked", b.locked);
        flag(o, "hidden", b.hidden);
        flag(o, "flap", b.flap);
        put(o, "group", b.group);
        put(o, "mask", b.mask);
        put(o, "backing", b.backing);
        if (b.cropZoom != 100 || b.cropX != 0 || b.cropY != 0) {
            o.addProperty("cropZoom", b.cropZoom);
            o.addProperty("cropX", b.cropX);
            o.addProperty("cropY", b.cropY);
        }
        if (b.spacing != 0) {
            o.addProperty("ls", b.spacing);
        }
        if (b.lineH > 0) {
            o.addProperty("lh", b.lineH);
        }
        if (b.arc != 0) {
            o.addProperty("arc", b.arc);
        }
        if (b.outline != null) {
            o.addProperty("outline", JournalStyle.hex(b.outline));
        }
        flag(o, "tshadow", b.tshadow);
        flag(o, "jitter", b.jitter);
        flag(o, "dropcap", b.dropcap);
        put(o, "list", b.list);
        if (!b.checked.isEmpty()) {
            JsonArray c = new JsonArray();
            b.checked.forEach(c::add);
            o.add("checked", c);
        }
        return o;
    }

    private static void put(JsonObject o, String k, String v) {
        if (v != null) {
            o.addProperty(k, v);
        }
    }

    private static void flag(JsonObject o, String k, boolean v) {
        if (v) {
            o.addProperty(k, true);
        }
    }

    private void save() {
        if (editing != null) {
            stopEditing();
        }
        LogClient lc = LogClient.get();
        try {
            // 1. new text boxes become real pages
            for (Box b : boxes) {
                if (b.fresh) {
                    RichText rt = rich(b);
                    String body = styled(rt) ? rt.toJson() : rt.text();
                    String id = lc.createItem(tab, b.entry.type(), body, new JsonObject());
                    Messages.Entry e = b.entry;
                    b.entry = new Messages.Entry(id, tab, e.type(), e.createdAt(), null, null, null, null, null, null, null, body, 1, false,
                            false, null, new JsonObject());
                    b.fresh = false;
                    b.textDirty = false;
                    layoutDirty = true;
                }
            }
            // 2. words changed in place (a new revision; the old one is kept)
            for (Box b : boxes) {
                if (b.textDirty && b.entry != null) {
                    RichText rt = rich(b);
                    String body = isRich(b) && styled(rt) ? rt.toJson() : rt.text();
                    if (!body.equals(b.entry.text())) {
                        lc.editItem(b.entry.id(), b.entry.rev(), b.entry.tab(), b.entry.type(), body);
                    }
                    b.textDirty = false;
                }
            }
            // 3. where everything sits
            if (layoutDirty) {
                saveArrangement(lc);
                lc.scrapEvent("pages-arranged", tab + ":" + spread);
            }
            saveTrayPrefs();
            lc.showNotice(layoutDirty ? "Page saved." : "Saved.");
        } catch (IOException e) {
            lc.showNotice("Could not save locally: " + e.getMessage());
        }
        minecraft.setScreen(new LogBookScreen(tab, spread));
    }

    private void saveTrayPrefs() {
        JsonObject st = JournalStyle.current().doc();
        JsonArray f = new JsonArray(), r = new JsonArray();
        favs.forEach(f::add);
        recent.forEach(r::add);
        if (!f.equals(st.get("scrap-fav")) || !r.equals(st.get("scrap-recent"))) {
            JsonObject doc = JournalStyle.current().editable();
            doc.add("scrap-fav", f);
            doc.add("scrap-recent", r);
            JournalStyle.save(doc);
        }
    }

    private void saveArrangement(LogClient lc) throws IOException {
        // crew pages: the arrangement belongs to the crew, so every crewmate sees (and can add to) the page
        boolean crew = "crew".equals(tab) && lc.selectedCrew() != null;
        for (int side = 0; side < 2; side++) {
            int sd = side;
            List<Box> mine = boxes.stream().filter(b -> b.side == sd).toList();
            List<Messages.Entry> pageEntries = new ArrayList<>();
            for (Box b : mine) {
                if (b.entry != null && !pageEntries.contains(b.entry)) {
                    pageEntries.add(b.entry);
                }
            }
            pageEntries.sort(Comparator.comparingLong(Messages.Entry::createdAt));
            boolean decorated = mine.stream().anyMatch(Box::floating) || paper[side] != null || aging[side] > 0 || !doodles[side].isEmpty();
            String anchorId;
            if (!pageEntries.isEmpty()) {
                anchorId = pageEntries.get(0).id();
            } else if (decorated) {
                // a page of pure scrapbook (no writing): a blank page entry holds its place in the book
                String reuse = existing[side] == null ? null : Cfg.s(existing[side], "scrapAnchor", null);
                anchorId = reuse != null ? reuse : lc.createItem(tab, "scrap-page", "", new JsonObject());
            } else {
                if (existing[side] != null && existing[side].has("_id")) {
                    lc.hide(Cfg.s(existing[side], "_id", ""));
                }
                continue;
            }
            JsonObject doc = new JsonObject();
            doc.addProperty("tab", tab);
            doc.addProperty("anchor", anchorId);
            if (pageEntries.isEmpty()) {
                doc.addProperty("scrapAnchor", anchorId);
            }
            JsonArray ids = new JsonArray();
            if (pageEntries.isEmpty()) {
                ids.add(anchorId);
            }
            pageEntries.forEach(e -> ids.add(e.id()));
            doc.add("entries", ids);
            if (paper[side] != null) {
                doc.addProperty("paper", paper[side]);
            }
            if (aging[side] > 0) {
                doc.addProperty("aging", aging[side]);
            }
            if (!doodles[side].isEmpty()) {
                doc.add("doodles", writeDoodles(doodles[side]));
            }
            JsonArray arr = new JsonArray();
            for (Box b : mine) {
                arr.add(toBlock(b));
            }
            doc.add("blocks", arr);
            String body = doc.toString();
            if (body.length() > Protocol.MAX_PROFILE_CHARS - 200) {
                lc.showNotice("This page is too busy to save in one go (" + body.length() + " characters). Remove a few pieces or doodles.");
                continue;
            }
            String layoutTab = crew ? lc.writableTab(tab) : Protocol.TAB_LAYOUT;
            if (existing[side] != null && existing[side].has("_id")) {
                lc.editItem(existing[side].get("_id").getAsString(), Cfg.i(existing[side], "_rev", 1), layoutTab, Protocol.TYPE_ARRANGEMENT, body);
            } else {
                lc.submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(), UUID.randomUUID().toString(),
                        layoutTab, Protocol.TYPE_ARRANGEMENT, null, body, System.currentTimeMillis()));
            }
        }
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
        minecraft.setScreen(new LogBookScreen(tab, spread));
    }

    private void cancel() {
        minecraft.setScreen(new LogBookScreen(tab, spread));
    }

    @Override
    public void onClose() {
        save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- immediate-mode panel helpers -------------------------------------------------------------------

    private int mx, my; // mouse this frame
    private int fx, fy, fx0, fx1; // flow cursor inside a panel

    private void flowStart(int x0, int x1, int y) {
        fx0 = x0;
        fx1 = x1;
        fx = x0;
        fy = y;
    }

    private void newRow() {
        if (fx != fx0) {
            fx = fx0;
            fy += 14;
        }
    }

    private void header(GuiGraphics g, String t) {
        newRow();
        fy += 3;
        g.drawString(font, t, fx0, fy, DIM, false);
        fy += 11;
    }

    private void chip(GuiGraphics g, String label, boolean on, Runnable click, String tip) {
        chip(g, label, on, click, null, tip);
    }

    private void chip(GuiGraphics g, String label, boolean on, Runnable click, Runnable right, String tip) {
        int w = font.width(label) + 8;
        if (fx + w > fx1 && fx != fx0) {
            fx = fx0;
            fy += 14;
        }
        boolean hover = mx >= fx && mx < fx + w && my >= fy && my < fy + 12;
        g.fill(fx, fy, fx + w, fy + 12, on ? CHIP_ON : hover ? CHIP_HOVER : CHIP);
        g.drawString(font, label, fx + 4, fy + 2, click == null ? DIM : TEXT, false);
        hots.add(new Hot(fx, fy, fx + w, fy + 12, click, right, tip));
        if (hover && tip != null) {
            g.setTooltipForNextFrame(font, Component.literal(tip), mx, my);
        }
        fx += w + 2;
    }

    private void swatches(GuiGraphics g, int[] colors, Integer current, java.util.function.IntConsumer pick, boolean withNone, Runnable none) {
        newRow();
        int sz = 9;
        if (withNone) {
            chip(g, "none", current == null, none, null);
        }
        for (int c : colors) {
            if (fx + sz > fx1) {
                fx = fx0;
                fy += sz + 2;
            }
            boolean on = current != null && (current & 0xFFFFFF) == (c & 0xFFFFFF);
            g.fill(fx - (on ? 1 : 0), fy - (on ? 1 : 0), fx + sz + (on ? 1 : 0), fy + sz + (on ? 1 : 0), on ? 0xFFFFFFFF : 0xFF000000);
            g.fill(fx + 1, fy + 1, fx + sz - 1, fy + sz - 1, 0xFF000000 | c);
            int col = c;
            hots.add(new Hot(fx, fy, fx + sz, fy + sz, () -> pick.accept(0xFF000000 | col), null, null));
            fx += sz + 2;
        }
        fx = fx0;
        fy += sz + 4;
    }

    private static int[] allInks() {
        int[] all = new int[Palettes.INKS.length + Palettes.DYES.length];
        System.arraycopy(Palettes.INKS, 0, all, 0, Palettes.INKS.length);
        System.arraycopy(Palettes.DYES, 0, all, Palettes.INKS.length, Palettes.DYES.length);
        return all;
    }

    private static final int[] MARKERS = {0xFFF2E05A, 0xFFF5A3B8, 0xFF9ED9A0, 0xFF9CC8F0, 0xFFF7B66A, 0xFFD3B0F0};

    // ---- drawing -------------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        mx = mouseX;
        my = mouseY;
        hots.clear();
        g.fill(0, 0, width, height, 0xF0201410);
        drawDesk(g);
        drawPageArea(g);
        drawTray(g);
        drawProps(g);
        drawTopBar(g);
        drawBottomBar(g);
        super.render(g, mouseX, mouseY, delta);
        if (dragAsset != null && dragAssetMoved) {
            Identifier t = Scrap.get().texture(dragAsset);
            if (t != null) {
                int w = 28, h = Scrap.get().heightFor(dragAsset, w);
                g.blit(RenderPipelines.GUI_TEXTURED, t, mouseX - w / 2, mouseY - h / 2, 0, 0, w, h, w, h, 0xC0FFFFFF);
            }
        }
    }

    private void drawDesk(GuiGraphics g) {
        // a wooden desk top under the page
        Identifier wood = Scrap.get().texture("cv-08", false);
        int x0 = trayW() + 4, x1 = width - propW() - 4;
        if (wood != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, wood, x0, top(), 0, 0, x1 - x0, bottom() - top(), x1 - x0, bottom() - top(), 0xFF8A7A6A);
        } else {
            g.fill(x0, top(), x1, bottom(), 0xFF3A2818);
        }
    }

    private void drawPageArea(GuiGraphics g) {
        JournalStyle st = JournalStyle.current();
        float s = s();
        int px = pageX(view), py = pageY();
        g.fill(px + 3, py + 4, px + Math.round(PW * s) + 4, py + Math.round(PH * s) + 5, 0x60000000); // the page's shadow on the desk
        g.enableScissor(px - 2, py - 2, px + Math.round(PW * s) + 2, py + Math.round(PH * s) + 2); // screen space: set before scaling
        g.pose().pushMatrix();
        g.pose().translate(px, py);
        g.pose().scale(s, s);
        if (paper[view] != null && Scrap.get().texture(paper[view]) != null) {
            g.fill(-4, -4, PW + 4, PH + 4, 0xFFE8DCC0);
            Scrap.get().draw(g, paper[view], PW, PH, Scrap.Look.PLAIN);
        } else {
            BookArt.drawPaper(g, st, tab, -6, -6, PW + 6, PH + 6, 0, 0, 12, art());
        }
        if (view == 0 && leftLocked) {
            g.fill(-6, -6, PW + 6, PH + 6, 0x80201410);
            String t1 = "The tab's first page:", t2 = "its note and contents.";
            g.drawString(font, t1, (PW - font.width(t1)) / 2, PH / 2 - 10, 0xFFE8D6AC, false);
            g.drawString(font, t2, (PW - font.width(t2)) / 2, PH / 2 + 2, 0xFFE8D6AC, false);
        }
        List<Box> order = new ArrayList<>(boxes);
        order.sort(Comparator.comparingInt(b -> b.z));
        for (Box b : order) {
            if (b.side == view && !b.hidden) {
                drawBox(g, b);
            }
        }
        drawAging(g, aging[view], spread * 2 + view);
        drawDoodles(g, doodles[view]);
        if (guideX != null) {
            g.fill(guideX[0], -6, guideX[0] + 1, PH + 6, 0xC040A0F0);
        }
        if (guideY != null) {
            g.fill(-6, guideY[0], PW + 6, guideY[0] + 1, 0xC040A0F0);
        }
        g.pose().popMatrix();
        g.disableScissor();
        String side = view == 0 ? "Left page" : "Right page";
        g.drawString(font, side, px, py - 10 < top() ? py + Math.round(PH * s) + 2 : py - 10, DIM, false);
    }

    /** Fresh to sea-worn: a warm tint, foxing spots and a crease or two, the same every time for a page. */
    public static void drawAging(GuiGraphics g, int amount, int seed) {
        if (amount <= 0) {
            return;
        }
        int a = Math.min(150, amount * 3 / 2);
        g.fill(-6, -6, PW + 6, PH + 6, (a / 2) << 24 | 0x8A5A20);
        java.util.Random r = new java.util.Random(seed * 7919L + 13);
        int spots = amount / 4;
        for (int i = 0; i < spots; i++) {
            int sx = r.nextInt(PW), sy = r.nextInt(PH), sz = 1 + r.nextInt(3);
            g.fill(sx, sy, sx + sz, sy + sz, (Math.min(255, 40 + amount)) << 24 | 0x6A3A12);
        }
        if (amount > 40) {
            int cy = PH / 3 + r.nextInt(PH / 3);
            g.fill(0, cy, PW, cy + 1, (amount - 20) << 24 | 0x5A3A1A);
            g.fill(0, cy + 1, PW, cy + 2, (amount / 2) << 24 | 0xFFF4E0);
        }
        // darker edges
        for (int k = 0; k < 4; k++) {
            int ea = Math.max(0, a / 2 - k * 12) << 24 | 0x4A2A10;
            g.fill(-6 + k, -6, -5 + k, PH + 6, ea);
            g.fill(PW + 5 - k, -6, PW + 6 - k, PH + 6, ea);
            g.fill(-6, -6 + k, PW + 6, -5 + k, ea);
            g.fill(-6, PH + 5 - k, PW + 6, PH + 6 - k, ea);
        }
    }

    public static void drawDoodlesJson(GuiGraphics g, JsonObject am) {
        drawDoodles(g, readDoodles(am));
    }

    private static void drawDoodles(GuiGraphics g, List<Stroke> list) {
        for (Stroke s : list) {
            for (int i = 1; i < s.pts().size(); i++) {
                int[] a = s.pts().get(i - 1), b = s.pts().get(i);
                int steps = Math.max(Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1]));
                for (int k = 0; k <= steps; k++) {
                    float t = steps == 0 ? 0 : k / (float) steps;
                    int x = Math.round(a[0] + (b[0] - a[0]) * t), y = Math.round(a[1] + (b[1] - a[1]) * t);
                    g.fill(x, y, x + s.width(), y + s.width(), s.color());
                }
            }
        }
    }

    private void drawBox(GuiGraphics g, Box b) {
        g.pose().pushMatrix();
        g.pose().translate(b.x, b.y);
        g.pose().rotate((float) Math.toRadians(b.rot));
        g.pose().scale(b.scale / 100f, b.scale / 100f);
        int h = boxH(b);
        JsonObject m = meta(b);
        if ("asset".equals(b.kind)) {
            Scrap.get().draw(g, b.ref, b.w, h, new Scrap.Look(b.opacity, b.tint, b.flipX, b.flipY, b.shadow, b.mask));
        } else if ("sticker".equals(b.kind) && Scrap.get().stickerAsset(b.ref) != null) {
            Scrap.get().draw(g, Scrap.get().stickerAsset(b.ref), b.w, b.w, new Scrap.Look(b.opacity, b.tint, b.flipX, b.flipY, b.shadow, null));
        } else if ("sticker".equals(b.kind)) {
            if (art()) {
                g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture(b.ref), 0, 0, 0, 0, b.w, b.w, b.w, b.w, (Math.round(b.opacity * 2.55f) << 24) | 0xFFFFFF);
            } else {
                g.fill(0, 0, b.w, b.w, 0xFFE0C890);
            }
        } else if (isImage(b)) {
            drawImage(g, b, m);
        } else if ("entry".equals(b.kind) && !isText(b)) {
            int ly = 0;
            for (FormattedCharSequence l : font.split(Component.literal(label(b)), Math.max(20, b.w))) {
                g.drawString(font, l, 0, ly, element(b).color(), false);
                ly += lh;
            }
        } else {
            if (b.backing != null) {
                Scrap.get().draw(g, b.backing, b.w, h, new Scrap.Look(100, null, false, false, b.shadow, null));
            }
            List<RichRender.Line> ls = lines(b);
            int p = pad(b);
            if (b == editing && hasSel()) {
                int a = Math.min(caret, anchor), z = Math.max(caret, anchor);
                for (RichRender.Line l : ls) {
                    int s0 = Math.max(a, l.start()), s1 = Math.min(z, l.end());
                    if (s0 < s1 || s0 == s1 && a < l.start() && z > l.end()) {
                        int x0 = caretXY(b, List.of(l), s0)[0], x1 = caretXY(b, List.of(l), s1)[0];
                        g.fill(x0, l.y() + p, Math.max(x0 + 2, x1), l.y() + p + l.height(), 0x6060A0E0);
                    }
                }
            }
            RichRender.draw(g, font, ls, p, p + (b.arc > 0 ? 0 : b.arc < 0 ? Math.abs(b.arc) / 6 : 0), b.w - 2 * p, element(b).align(), fx(b));
            if (b == editing && (System.currentTimeMillis() / 500) % 2 == 0) {
                int[] xy = caretXY(b, ls, caret);
                g.fill(xy[0], xy[1], xy[0] + 1, xy[1] + xy[2], 0xFF1A1008);
            }
            if (b.fresh || b.textDirty) {
                g.fill(-3, 0, -2, h, 0x80B02E26); // unsaved words: a red margin tick
            }
        }
        if (b.flap) {
            g.fill(0, 0, b.w, 2, 0x50000000); // the fold line of a lift-up flap
        }
        boolean sel = b == selected || multi.contains(b);
        int outline = b == editing ? 0xFF2F5A2A : sel ? (b.locked ? 0xFF808080 : ACCENT) : b.group != null ? 0x403070B0 : 0x30402010;
        if (sel || !b.floating()) {
            g.fill(-1, -1, b.w + 1, 0, outline);
            g.fill(-1, h, b.w + 1, h + 1, outline);
            g.fill(-1, -1, 0, h + 1, outline);
            g.fill(b.w, -1, b.w + 1, h + 1, outline);
        }
        if (b == selected && b != editing && !b.locked) {
            g.fill(b.w - 2, h / 2 - 4, b.w + 2, h / 2 + 4, ACCENT); // width
            g.fill(b.w - 2, -2, b.w + 3, 3, 0xFF1F3F6B); // turn
            if ("asset".equals(b.kind) || writable(b)) {
                g.fill(b.w / 2 - 4, h - 2, b.w / 2 + 4, h + 2, 0xFF2F5A2A); // stretch
            }
        }
        g.pose().popMatrix();
    }

    private void drawImage(GuiGraphics g, Box b, JsonObject m) {
        String ref = m.has("ref") ? m.get("ref").getAsString() : b.entry.id();
        int rev = m.has("ref") ? Cfg.i(m, "refRev", 0) : b.entry.rev();
        Identifier tex = ImageCache.get().texture(ref, rev);
        if (tex != null && (b.mask != null || b.cropZoom != 100)) {
            tex = ImageCache.get().masked(tex, ref + "@" + rev, b.mask, b.cropZoom, b.cropX, b.cropY);
        }
        int iw = Cfg.i(m, "w", 256), ih = Cfg.i(m, "h", 192);
        int dw = Math.min(b.w, iw), dh = (int) (ih * (dw / (float) iw));
        g.drawString(font, Cfg.s(m, "title", ""), 0, 0, 0xFF5E1E14, false);
        String frame = b.frame != null ? b.frame : Cfg.s(m, "frame", "");
        if ("polaroid".equals(frame)) {
            g.fill(-3, 9, dw + 3, 12 + dh + 10, 0xFFF4F0E6);
        }
        int a = Math.round(b.opacity * 2.55f) << 24 | 0xFFFFFF;
        if (tex != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 12, 0, 0, dw, dh, dw, dh, a);
        } else {
            g.fill(0, 12, dw, 12 + dh, 0x40402010);
        }
        if (frame.startsWith("asset:")) {
            Scrap.get().draw(g, frame.substring(6), dw + 8, dh + 8, Scrap.Look.PLAIN);
        } else if ("tape".equals(frame)) {
            g.fill(dw / 2 - 12, 8, dw / 2 + 12, 15, 0x90E8E0C8);
        } else if ("corners".equals(frame)) {
            for (int[] c : new int[][] {{0, 12}, {dw - 6, 12}, {0, 12 + dh - 6}, {dw - 6, 12 + dh - 6}}) {
                g.fill(c[0], c[1], c[0] + 6, c[1] + 6, 0xFF2A1A10);
            }
        }
    }

    // ---- top and bottom bars ---------------------------------------------------------------------------

    private void drawTopBar(GuiGraphics g) {
        g.fill(trayW(), 0, width - propW(), top(), PANEL);
        flowStart(trayW() + 4, width - propW() - 4, 3);
        chip(g, "+Text", false, () -> addText("journal-page", "New page"), "A new page of writing (" + Keys.name(Keys.newText) + ")");
        chip(g, "+Chapter", false, () -> addText("chapter", "New chapter"), "A chapter heading: it shows in the tab's contents");
        chip(g, "+Title", false, () -> addText("title-text", "A title"), null);
        chip(g, "+Subtitle", false, () -> addText("subtitle-text", "A subtitle"), null);
        chip(g, "+Note", false, this::addNote, "A loose note that floats over the page");
        chip(g, "+Map", false, () -> {
            LogClient.get().pageAction("map-make", null, null, null, false, null);
            LogClient.get().showNotice("A treasure map of where you stand is going into your book.");
        }, "A treasure map of where you stand");
        chip(g, view == 0 ? "Page >" : "< Page", false, () -> {
            if (view == 1 && leftLocked) {
                LogClient.get().showNotice("The left page is the tab's opener.");
                return;
            }
            stopEditingIfAny();
            view = 1 - view;
            select(null);
        }, "Turn to the facing page");
        if (selected != null && !selected.locked) {
            chip(g, view == 0 ? "Move >" : "< Move", false, () -> {
                if (view == 1 && leftLocked) {
                    return;
                }
                mark();
                for (Box b : targets()) {
                    b.side = 1 - view;
                    if (!b.floating()) {
                        place(b);
                    }
                }
                select(null);
            }, null);
        }
        chip(g, "Undo", false, () -> pageUndo(false), "Ctrl+Z");
        chip(g, "Redo", false, () -> pageUndo(true), "Ctrl+Y");
        int need = fy + 15;
        if (need != topH) {
            topH = Math.max(18, need); // takes effect next frame
        }
    }

    private void stopEditingIfAny() {
        if (editing != null) {
            stopEditing();
        }
    }

    private void drawBottomBar(GuiGraphics g) {
        int y = bottom() + 4;
        g.fill(0, bottom(), width, height, PANEL);
        flowStart(4, width - 4, y);
        chip(g, "Done", false, this::save, "Save the page and go back to the book (Esc)");
        chip(g, "Cancel", false, this::cancel, "Throw away what you did here");
        chip(g, snap ? "Snapping: on" : "Snapping: off", snap, () -> snap = !snap, "Edges snap to the page and each other");
        chip(g, "Back to the template", false, this::reset, "Remove this page's arrangement (it goes to the Trash)");
        String hint = doodling ? "Doodle pen: draw on the page. Esc to stop."
                : backingPick ? "Pick a note, label or tag in the tray for the words to sit on."
                : editing != null ? "Writing: select words to change their hand, ink or highlight. Esc to finish."
                : "Click a piece in the tray, or drag it onto the page. Shift-click to pick several. Scroll: size.";
        String n = LogClient.get().notice();
        g.drawString(font, font.plainSubstrByWidth(n != null ? n : hint, Math.max(40, width - fx - 8)), fx + 6, y + 2, n != null ? 0xFFE0C890 : DIM, false);
    }

    // ---- the tray --------------------------------------------------------------------------------------

    private List<String[]> trayCats() {
        List<String[]> out = new ArrayList<>();
        Set<String> have = new HashSet<>();
        for (Scrap.Asset a : Scrap.get().assets().values()) {
            have.add("cover".equals(a.type()) ? "cover" : Scrap.trayOf(a.type()));
        }
        for (String[] c : Scrap.TRAY) {
            if (c[0].equals("fav") || c[0].equals("recent") || have.contains(c[0])) {
                out.add(c);
            }
            if (c[0].equals("recent")) {
                out.add(new String[] {"gallery", "Gallery"}); // your own photos and sketches
            }
        }
        if (have.contains("cover")) {
            out.add(new String[] {"cover", "Covers"});
        }
        return out;
    }

    private List<Scrap.Asset> trayItems() {
        String q = search.getValue();
        List<Scrap.Asset> out = new ArrayList<>();
        Map<String, Scrap.Asset> all = Scrap.get().assets();
        if (!q.isBlank()) {
            all.values().stream().filter(a -> a.matches(q)).forEach(out::add);
        } else if ("fav".equals(trayCat) || "recent".equals(trayCat)) {
            for (String id : "fav".equals(trayCat) ? favs : recent) {
                Scrap.Asset a = all.get(id);
                if (a != null) {
                    out.add(a);
                }
            }
            return out;
        } else {
            for (Scrap.Asset a : all.values()) {
                String cat = "cover".equals(a.type()) ? "cover" : Scrap.trayOf(a.type());
                if (cat.equals(trayCat)) {
                    out.add(a);
                }
            }
        }
        LogClient lc = LogClient.get();
        out.sort(Comparator.comparing((Scrap.Asset a) -> !lc.unlocked(a)));
        return out;
    }

    private void drawTray(GuiGraphics g) {
        int tw = trayW();
        g.fill(0, 0, tw, height, PANEL);
        g.drawString(font, "Tray", 4, 6, TEXT, false);
        int ux = tw - font.width("Unlocks") - 12;
        boolean uh = mx >= ux && mx < tw - 4 && my >= 3 && my < 15;
        g.fill(ux, 3, tw - 4, 15, uh ? CHIP_HOVER : CHIP);
        g.drawString(font, "Unlocks", ux + 4, 5, TEXT, false);
        hots.add(new Hot(ux, 3, tw - 4, 15, () -> minecraft.setScreen(new AchievementsScreen(this)), null,
                "Achievements and the pieces they unlock"));
        if (!Scrap.get().ready()) {
            int y = 40;
            for (FormattedCharSequence l : font.split(Component.literal(art()
                    ? "This server's art has no scrapbook pieces yet." : "The scrapbook art is still downloading from the server..."), tw - 8)) {
                g.drawString(font, l, 4, y, DIM, false);
                y += 10;
            }
            return;
        }
        // categories down the left
        List<String[]> cats = trayCats();
        int cy = 38, catW = 56;
        int visible = (bottom() - cy) / 12;
        catScroll = Math.max(0, Math.min(catScroll, Math.max(0, cats.size() - visible)));
        for (int i = catScroll; i < cats.size() && cy + 12 <= bottom(); i++) {
            String[] c = cats.get(i);
            boolean on = c[0].equals(trayCat) && search.getValue().isBlank();
            boolean hover = mx < catW && my >= cy && my < cy + 12;
            g.fill(2, cy, catW, cy + 11, on ? CHIP_ON : hover ? CHIP_HOVER : 0x00000000);
            g.drawString(font, font.plainSubstrByWidth(c[1], catW - 6), 5, cy + 2, on ? TEXT : DIM, false);
            String id = c[0];
            hots.add(new Hot(2, cy, catW, cy + 11, () -> {
                trayCat = id;
                trayScroll = 0;
                search.setValue("");
            }, null, null));
            cy += 12;
        }
        // the grid
        int gx0 = catW + 4, gy0 = 38, cell = 26, cols = Math.max(1, (tw - gx0 - 2) / (cell + 2));
        if ("gallery".equals(trayCat) && search.getValue().isBlank()) {
            drawGalleryTray(g, gx0, gy0, tw);
            return;
        }
        List<Scrap.Asset> items = trayItems();
        int rows = (bottom() - gy0) / (cell + 2);
        int maxScroll = Math.max(0, (items.size() + cols - 1) / cols - rows);
        trayScroll = Math.min(trayScroll, maxScroll);
        if (items.isEmpty()) {
            String msg = "fav".equals(trayCat) ? "Right-click any piece to keep it here." : "recent".equals(trayCat) ? "Pieces you use show up here."
                    : "Nothing matches.";
            int y = gy0 + 4;
            for (FormattedCharSequence l : font.split(Component.literal(msg), tw - gx0 - 4)) {
                g.drawString(font, l, gx0, y, DIM, false);
                y += 10;
            }
        }
        LogClient lc = LogClient.get();
        Scrap.Asset hovered = null;
        boolean hoveredLocked = false;
        g.enableScissor(gx0, gy0, tw, bottom());
        for (int i = trayScroll * cols; i < items.size(); i++) {
            int k = i - trayScroll * cols;
            int x = gx0 + (k % cols) * (cell + 2), y = gy0 + (k / cols) * (cell + 2);
            if (y > bottom()) {
                break;
            }
            Scrap.Asset a = items.get(i);
            boolean unlocked = lc.unlocked(a);
            boolean hover = mx >= x && mx < x + cell && my >= y && my < y + cell;
            boolean current = a.id().equals(paper[view]);
            g.fill(x, y, x + cell, y + cell, current ? CHIP_ON : hover ? 0xFF5A4028 : 0xFF33251A);
            Identifier t = Scrap.get().texture(a.id());
            if (t != null) {
                float sc = Math.min((cell - 4) / (float) a.w(), (cell - 4) / (float) a.h());
                int dw = Math.max(1, Math.round(a.w() * sc)), dh = Math.max(1, Math.round(a.h() * sc));
                g.blit(RenderPipelines.GUI_TEXTURED, t, x + (cell - dw) / 2, y + (cell - dh) / 2, 0, 0, dw, dh, dw, dh,
                        unlocked ? 0xFFFFFFFF : 0x60808080);
            }
            if (!unlocked) {
                // a small padlock
                g.fill(x + cell - 8, y + cell - 7, x + cell - 2, y + cell - 2, 0xFFC8A040);
                g.fill(x + cell - 7, y + cell - 10, x + cell - 6, y + cell - 7, 0xFFC8A040);
                g.fill(x + cell - 4, y + cell - 10, x + cell - 3, y + cell - 7, 0xFFC8A040);
                g.fill(x + cell - 7, y + cell - 11, x + cell - 3, y + cell - 10, 0xFFC8A040);
            }
            if (favs.contains(a.id())) {
                g.fill(x + 1, y + 1, x + 4, y + 4, 0xFFF0C040);
            }
            if (hover) {
                hovered = a;
                hoveredLocked = !unlocked;
            }
            String id = a.id();
            hots.add(new Hot(x, y, x + cell, y + cell, () -> {
                dragAsset = id;
                dragAssetX = mx;
                dragAssetY = my;
                dragAssetMoved = false;
            }, () -> toggleFav(id), null));
        }
        g.disableScissor();
        if (hovered != null) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.literal(hovered.name()));
            if (!hovered.tags().isEmpty()) {
                tip.add(Component.literal(String.join(", ", hovered.tags())).withStyle(s -> s.withColor(0xA0A0A0)));
            }
            if (hoveredLocked) {
                Messages.AchievementInfo u = lc.unlockerOf(hovered.group());
                tip.add(Component.literal(u == null ? "Locked" : "Locked: \"" + u.name() + "\" (" + u.have() + "/" + u.need() + ")")
                        .withStyle(s -> s.withColor(0xE0B040)));
                if (u != null) {
                    tip.add(Component.literal(u.how()).withStyle(s -> s.withColor(0xC0C0C0)));
                }
            } else {
                tip.add(Component.literal("paper".equals(hovered.type()) ? "Click: use as this page's paper. Drag onto the page: a loose sheet (insert)" : "cover".equals(hovered.type())
                        ? "Click: use for your book's cover" : "Click or drag onto the page. Right-click: favourite").withStyle(s -> s.withColor(0x909090)));
            }
            if (!hovered.by().isEmpty()) {
                tip.add(Component.literal(hovered.by()).withStyle(s -> s.withColor(0x707070)));
            }
            g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mx, my);
        }
    }

    /** Every photo and sketch in the Gallery, newest first. */
    private List<Messages.Entry> galleryPictures() {
        Messages.TabPage p = LogClient.get().page("photos");
        List<Messages.Entry> out = new ArrayList<>();
        if (p != null && p.items() != null) {
            for (Messages.Entry e : p.items()) {
                if (!e.hidden() && e.meta() != null && Cfg.b(e.meta(), "image", false)) {
                    out.add(e);
                }
            }
        }
        out.sort(Comparator.comparingLong(Messages.Entry::createdAt).reversed());
        return out;
    }

    private static String picRef(Messages.Entry e) {
        return e.meta().has("ref") ? e.meta().get("ref").getAsString() : e.id();
    }

    private static int picRev(Messages.Entry e) {
        return e.meta().has("ref") ? Cfg.i(e.meta(), "refRev", 0) : e.rev();
    }

    /** The tray's Gallery: thumbnails of your pictures; click or drag one onto the page. */
    private void drawGalleryTray(GuiGraphics g, int gx0, int gy0, int tw) {
        List<Messages.Entry> pics = galleryPictures();
        int cell = 40, cols = Math.max(1, (tw - gx0 - 2) / (cell + 2));
        int rows = Math.max(1, (bottom() - gy0) / (cell + 2));
        int maxScroll = Math.max(0, (pics.size() + cols - 1) / cols - rows);
        trayScroll = Math.min(trayScroll, maxScroll);
        if (pics.isEmpty()) {
            int y = gy0 + 4;
            String msg = LogClient.get().page("photos") == null ? "Opening your Gallery..."
                    : "No pictures yet. Take one with the camera, or quick snap with "
                    + com.pintland.log.client.Keys.name(com.pintland.log.client.Keys.quickSnap) + ".";
            for (FormattedCharSequence l : font.split(Component.literal(msg), tw - gx0 - 4)) {
                g.drawString(font, l, gx0, y, DIM, false);
                y += 10;
            }
            return;
        }
        Messages.Entry hovered = null;
        g.enableScissor(gx0, gy0, tw, bottom());
        for (int i = trayScroll * cols; i < pics.size(); i++) {
            int k = i - trayScroll * cols;
            int x = gx0 + (k % cols) * (cell + 2), y = gy0 + (k / cols) * (cell + 2);
            if (y > bottom()) {
                break;
            }
            Messages.Entry e = pics.get(i);
            boolean hover = mx >= x && mx < x + cell && my >= y && my < y + cell;
            g.fill(x, y, x + cell, y + cell, hover ? 0xFF5A4028 : 0xFF33251A);
            Identifier t = com.pintland.log.client.ImageCache.get().texture(picRef(e), picRev(e));
            int iw = Math.max(1, Cfg.i(e.meta(), "w", 256)), ih = Math.max(1, Cfg.i(e.meta(), "h", 192));
            float sc = Math.min((cell - 4) / (float) iw, (cell - 4) / (float) ih);
            int dw = Math.max(1, Math.round(iw * sc)), dh = Math.max(1, Math.round(ih * sc));
            if (t != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, t, x + (cell - dw) / 2, y + (cell - dh) / 2, 0, 0, dw, dh, dw, dh);
            } else {
                g.fill(x + (cell - dw) / 2, y + (cell - dh) / 2, x + (cell + dw) / 2, y + (cell + dh) / 2, 0x40F4E8D0);
            }
            if (hover) {
                hovered = e;
            }
            hots.add(new Hot(x, y, x + cell, y + cell, () -> {
                dragPicture = e;
                dragAssetX = mx;
                dragAssetY = my;
                dragAssetMoved = false;
            }, null, null));
        }
        g.disableScissor();
        if (hovered != null) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.literal(Cfg.s(hovered.meta(), "title", "A picture")));
            if (hovered.pintlandDate() != null) {
                tip.add(Component.literal(hovered.pintlandDate()).withStyle(st -> st.withColor(0xA0A0A0)));
            }
            tip.add(Component.literal("Click or drag onto the page").withStyle(st -> st.withColor(0x909090)));
            g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mx, my);
        }
    }

    /**
     * Put a Gallery picture on this page: a new entry in this tab that points at the Gallery's
     * picture (nothing is stored twice). The server makes it with the id chosen here, so the box
     * is on the page at once and stays there when the page is saved.
     */
    private void addPicture(Messages.Entry pic, Double px, Double py) {
        mark();
        String id = UUID.randomUUID().toString();
        JsonObject meta = new JsonObject();
        meta.addProperty("image", true);
        meta.addProperty("ref", picRef(pic));
        meta.addProperty("refRev", picRev(pic));
        for (String k : new String[] {"w", "h", "title", "photoStyle", "sketchLook"}) {
            if (pic.meta().has(k)) {
                meta.add(k, pic.meta().get(k));
            }
        }
        String type = pic.meta().has("sketchLook") ? "sketch" : "photo";
        LogClient.get().pageAction("file", pic.id(), List.of(id), null, false, tab);
        Messages.Entry e = new Messages.Entry(id, tab, type, System.currentTimeMillis(), pic.pintlandDate(), pic.pintlandDay(),
                null, null, null, null, null, "", 1, false, false, null, meta);
        entries.put(id, e);
        Box b = new Box();
        b.kind = "entry";
        b.entry = e;
        b.side = view;
        b.w = Math.min(PW - 10, 96);
        int iw = Math.max(1, Cfg.i(meta, "w", 256)), ih = Math.max(1, Cfg.i(meta, "h", 192));
        int h = 12 + Math.round(ih * (b.w / (float) iw));
        double cx = px != null ? px : PW / 2.0, cy = py != null ? py : PH / 2.0;
        b.x = (int) Math.round(Math.max(0, Math.min(PW - b.w, cx - b.w / 2.0)));
        b.y = (int) Math.round(Math.max(0, Math.min(PH - h, cy - h / 2.0)));
        b.rot = (int) (Math.random() * 8) - 4;
        b.z = topZ();
        boxes.add(b);
        select(b);
        layoutDirty = true;
        Sounds.rustle();
        LogClient.get().showNotice("Pinned from your Gallery. Save the page to keep it here.");
    }

    // ---- the settings panel -----------------------------------------------------------------------------

    private void drawProps(GuiGraphics g) {
        int x0 = width - propW();
        g.fill(x0, 0, width, height, PANEL);
        String[] tabs = {"Style", "Arrange", "Page"};
        int tx = x0 + 4;
        for (int i = 0; i < 3; i++) {
            int w = font.width(tabs[i]) + 8, idx = i;
            boolean on = propTab == i;
            g.fill(tx, 4, tx + w, 16, on ? CHIP_ON : CHIP);
            g.drawString(font, tabs[i], tx + 4, 6, TEXT, false);
            hots.add(new Hot(tx, 4, tx + w, 16, () -> {
                propTab = idx;
                propScroll = 0;
                fontPicker = false;
            }, null, null));
            tx += w + 2;
        }
        sendTo.visible = false;
        templateName.visible = false;
        g.enableScissor(x0, 18, width, bottom());
        flowStart(x0 + 4, width - 4, 20 - propScroll);
        if (fontPicker) {
            drawFontPicker(g, x0);
        } else if (propTab == 0) {
            drawStyleTab(g);
        } else if (propTab == 1) {
            drawArrangeTab(g);
        } else {
            drawPageTab(g);
        }
        g.disableScissor();
    }

    private void drawStyleTab(GuiGraphics g) {
        Box b = selected;
        if (b == null) {
            header(g, "Nothing picked");
            wrapText(g, "Click a box on the page to style it. The Page tab has the page's paper, aging, doodles, kits and templates.");
            return;
        }
        header(g, boxName(b));
        if (writable(b) || "date".equals(b.kind)) {
            String cur = editing != null && hasSel() ? rich(editing).styleAt(Math.min(caret, anchor)).font() : b.font;
            String name = "Journal hand";
            for (JsonObject h : hands()) {
                if (Cfg.s(h, "id", "").equals(cur)) {
                    name = Cfg.s(h, "name", name);
                }
            }
            header(g, editing != null && hasSel() ? "Selected words" : "Whole box");
            chip(g, "Hand: " + name, false, () -> fontPicker = true, "Pick a font (select words first to mix fonts in one box)");
            chip(g, "A-", false, () -> size(-1), "Smaller");
            chip(g, "A+", false, () -> size(1), "Bigger");
            boolean rich = isRich(b);
            if (rich) {
                RichText.Style at = editing != null ? (hasSel() ? rich(editing).styleAt(Math.min(caret, anchor)) : typing) : RichText.Style.PLAIN;
                chip(g, "B", at.bold(), () -> toggle(RichText.Style::bold, (st, v) -> st.withBold(v)), "Bold");
                chip(g, "I", at.italic(), () -> toggle(RichText.Style::italic, (st, v) -> st.withItalic(v)), "Italic");
                chip(g, "U", at.underline(), () -> toggle(RichText.Style::underline, (st, v) -> st.withUnderline(v)), "Underline");
                chip(g, "S", at.strike(), () -> toggle(RichText.Style::strike, (st, v) -> st.withStrike(v)), "Strikethrough");
            }
            header(g, "Ink");
            swatches(g, allInks(), b.color, this::ink, false, null);
            if (rich) {
                header(g, "Highlighter");
                swatches(g, MARKERS, null, c -> styleText(s -> s.withHighlight(0x80000000 | (c & 0xFFFFFF))), true,
                        () -> styleText(s -> s.withHighlight(null)));
                header(g, "Underline colour");
                swatches(g, allInks(), null, c -> styleText(s -> s.withUnderlineColor(c)), true,
                        () -> styleText(s -> s.withUnderlineColor(null).withUnderline(false)));
            }
            header(g, "Layout");
            chip(g, "Align: " + element(b).align(), false, () -> {
                mark();
                String a = element(b).align();
                b.align = "left".equals(a) ? "center" : "center".equals(a) ? "right" : "left";
            }, null);
            chip(g, "Spacing " + (b.spacing >= 0 ? "+" : "") + Math.round(b.spacing * 2) / 2f, false, () -> {
                mark();
                b.spacing = Math.min(4, b.spacing + 0.5f);
            }, () -> {
                mark();
                b.spacing = Math.max(-1, b.spacing - 0.5f);
            }, "Letter spacing: click wider, right-click tighter");
            chip(g, "Lines " + (b.lineH > 0 ? b.lineH : lh), false, () -> {
                mark();
                b.lineH = Math.min(30, (b.lineH > 0 ? b.lineH : lh) + 1);
            }, () -> {
                mark();
                b.lineH = Math.max(7, (b.lineH > 0 ? b.lineH : lh) - 1);
            }, "Line height: click taller, right-click shorter");
            header(g, "Effects");
            chip(g, "Outline", b.outline != null, () -> {
                mark();
                b.outline = b.outline == null ? 0xFFF4ECD8 : b.outline == 0xFFF4ECD8 ? 0xFF1A1008 : null;
            }, "Cream outline, dark outline, off");
            chip(g, "Shadow", b.tshadow, () -> {
                mark();
                b.tshadow = !b.tshadow;
            }, null);
            chip(g, "Wobble", b.jitter, () -> {
                mark();
                b.jitter = !b.jitter;
            }, "A tiny wobble and ink variation so typed words look handwritten");
            chip(g, "Curve " + b.arc, b.arc != 0, () -> {
                mark();
                b.arc = Math.min(300, b.arc + 30);
            }, () -> {
                mark();
                b.arc = Math.max(-300, b.arc - 30);
            }, "Text on a curve: click bends one way, right-click the other");
            if (rich) {
                chip(g, "Drop cap", b.dropcap, () -> {
                    mark();
                    b.dropcap = !b.dropcap;
                }, "A big first letter, like an old manuscript");
                chip(g, "List: " + (b.list == null ? "off" : b.list), b.list != null, () -> {
                    mark();
                    b.list = b.list == null ? "bullet" : "bullet".equals(b.list) ? "number" : "number".equals(b.list) ? "check" : null;
                }, "Bullets, numbers, or a checklist you can tick");
            }
            header(g, "Paper behind the words");
            chip(g, b.backing == null ? "Pick from tray" : "Change", backingPick, () -> backingPick = !backingPick,
                    "Then click a note, label, tag or ticket in the tray");
            if (b.backing != null) {
                chip(g, "Remove", false, () -> {
                    mark();
                    b.backing = null;
                }, null);
            }
        }
        if ("asset".equals(b.kind) || "sticker".equals(b.kind) || isImage(b)) {
            header(g, "Look");
            chip(g, "Opacity " + b.opacity + "%", b.opacity < 100, () -> {
                mark();
                b.opacity = Math.min(100, b.opacity + 10);
            }, () -> {
                mark();
                b.opacity = Math.max(10, b.opacity - 10);
            }, "Click: more solid, right-click: fade it into the page");
            if ("asset".equals(b.kind)) {
                chip(g, "Flip", b.flipX, () -> {
                    mark();
                    b.flipX = !b.flipX;
                }, "Mirror left to right");
                chip(g, "Flip up", b.flipY, () -> {
                    mark();
                    b.flipY = !b.flipY;
                }, null);
                chip(g, "Shadow", b.shadow, () -> {
                    mark();
                    b.shadow = !b.shadow;
                }, null);
                chip(g, "Stretch: " + (b.h > 0 ? "free" : "kept"), b.h > 0, () -> {
                    mark();
                    b.h = b.h > 0 ? 0 : Scrap.get().heightFor(b.ref, b.w);
                }, "Free lets you pull tape and paper longer or shorter (green handle)");
                header(g, "Tint");
                swatches(g, allInks(), b.tint, c -> {
                    mark();
                    b.tint = c;
                }, true, () -> {
                    mark();
                    b.tint = null;
                });
            }
        }
        if (isImage(b)) {
            header(g, "Picture");
            chip(g, "Frame: " + (b.frame == null ? "own" : b.frame.startsWith("asset:") ? "piece" : b.frame), false, () -> {
                mark();
                String[] frames = {null, "tape", "corners", "polaroid", "none"};
                int i = 0;
                for (int k = 0; k < frames.length; k++) {
                    if (Objects.equals(frames[k], b.frame)) {
                        i = k;
                    }
                }
                b.frame = frames[(i + 1) % frames.length];
            }, null);
            chip(g, "Mask: " + (b.mask == null ? "none" : b.mask), b.mask != null, () -> {
                mark();
                String[] masks = {null, "circle", "oval", "arch", "stamp", "torn"};
                int i = 0;
                for (int k = 0; k < masks.length; k++) {
                    if (Objects.equals(masks[k], b.mask)) {
                        i = k;
                    }
                }
                b.mask = masks[(i + 1) % masks.length];
            }, "Circle, oval, arch, perforated stamp edge, torn edge");
            chip(g, "Zoom " + b.cropZoom + "%", b.cropZoom != 100, () -> {
                mark();
                b.cropZoom = Math.min(300, b.cropZoom + 10);
            }, () -> {
                mark();
                b.cropZoom = Math.max(100, b.cropZoom - 10);
            }, "Crop in: click closer, right-click back out");
            if (b.cropZoom > 100) {
                chip(g, "<", false, () -> pan(b, -5, 0), null);
                chip(g, ">", false, () -> pan(b, 5, 0), null);
                chip(g, "^", false, () -> pan(b, 0, -5), null);
                chip(g, "v", false, () -> pan(b, 0, 5), null);
            }
        }
    }

    private void pan(Box b, int dx, int dy) {
        mark();
        b.cropX = Math.max(-50, Math.min(50, b.cropX + dx));
        b.cropY = Math.max(-50, Math.min(50, b.cropY + dy));
    }

    private void drawArrangeTab(GuiGraphics g) {
        Box b = selected;
        if (b == null) {
            header(g, "Nothing picked");
            wrapText(g, "Click a box. Shift-click more boxes to group them.");
            return;
        }
        header(g, multi.size() > 1 ? multi.size() + " boxes" : boxName(b));
        chip(g, "Tilt -", false, () -> turn(-5), null);
        chip(g, "Tilt +", false, () -> turn(5), null);
        chip(g, "Straighten", b.rot == 0, () -> {
            mark();
            targets().forEach(t -> t.rot = 0);
        }, null);
        header(g, "Layer");
        chip(g, "Forward", false, () -> order(1), Keys.name(Keys.forward));
        chip(g, "Back", false, () -> order(-1), Keys.name(Keys.backward));
        chip(g, "To front", false, () -> {
            mark();
            int z = topZ();
            for (Box t : targets()) {
                t.z = z++;
            }
        }, null);
        chip(g, "To back", false, () -> {
            mark();
            int z = boxes.stream().mapToInt(x -> x.z).min().orElse(0) - targets().size();
            for (Box t : targets()) {
                t.z = z++;
            }
        }, null);
        header(g, "Hold");
        chip(g, b.locked ? "Unlock" : "Lock", b.locked, () -> {
            mark();
            boolean v = !b.locked;
            targets().forEach(t -> t.locked = v);
        }, "Locked boxes can't be moved by accident (good for backgrounds)");
        chip(g, "Group", false, this::groupSelection, "Shift-click boxes first; grouped boxes move together");
        if (b.group != null) {
            chip(g, "Ungroup", false, this::ungroup, null);
        }
        chip(g, "Duplicate", false, this::duplicate, "Ctrl+D");
        header(g, "Style");
        chip(g, "Copy style", false, this::copyStyle, null);
        chip(g, "Paste style", copiedStyle != null, copiedStyle == null ? null : this::pasteStyle, null);
        if (b.floating()) {
            header(g, "In the book");
            chip(g, "Lift-up flap", b.flap, () -> {
                mark();
                b.flap = !b.flap;
            }, "Readers click it to lift it and see what's underneath (envelopes, pockets, fold-outs)");
        }
        header(g, "Box");
        if ("entry".equals(b.kind) && !b.fresh) {
            chip(g, "Move to tab...", false, this::moveToTab, null);
            chip(g, "More...", false, () -> minecraft.setScreen(new EntryActionsScreen(b.entry, tab, this)), "Tear out, send, bottle, time capsule, lectern");
        }
        chip(g, trashArmed ? "Click again to bin" : "Bin", trashArmed, this::bin, Keys.name(Keys.binBox));
    }

    private void drawPageTab(GuiGraphics g) {
        header(g, view == 0 ? "Left page" : "Right page");
        Scrap.Asset p = Scrap.get().asset(paper[view]);
        chip(g, "Paper: " + (p == null ? "the tab's own" : p.name()), false, () -> {
            trayCat = "paper";
            search.setValue("");
        }, "Pick a paper in the tray's Papers tab");
        if (paper[view] != null) {
            chip(g, "Plain", false, () -> {
                mark();
                paper[view] = null;
            }, null);
        }
        header(g, "Aging");
        chip(g, "-", false, () -> {
            mark();
            aging[view] = Math.max(0, aging[view] - 10);
        }, "Fresher");
        int bw = Math.max(20, fx1 - fx - 24);
        g.fill(fx, fy + 4, fx + bw, fy + 8, 0xFF201410);
        g.fill(fx, fy + 4, fx + bw * aging[view] / 100, fy + 8, 0xFFA07040);
        fx += bw + 2;
        chip(g, "+", false, () -> {
            mark();
            aging[view] = Math.min(100, aging[view] + 10);
        }, "Sea-worn: foxing, creases, darker edges");
        header(g, "Doodle pen");
        chip(g, doodling ? "Pen: on" : "Pen: off", doodling, () -> {
            doodling = !doodling;
            select(null);
        }, "Quick arrows, circles and underlines over the page");
        chip(g, "Width " + doodleWidth, false, () -> doodleWidth = doodleWidth % 3 + 1, null);
        if (!doodles[view].isEmpty()) {
            chip(g, "Clear", false, () -> {
                mark();
                doodles[view].clear();
            }, "Remove this page's doodles");
        }
        swatches(g, allInks(), doodleColor, c -> doodleColor = c, false, null);
        header(g, "Theme kits");
        for (Kit k : kits()) {
            chip(g, k.name(), false, () -> applyKit(k), "Paper, hand and a few pieces that go together");
        }
        header(g, "Your templates");
        List<JsonObject> ts = templates();
        for (int i = 0; i < ts.size(); i++) {
            JsonObject t = ts.get(i);
            int idx = i;
            chip(g, Cfg.s(t, "name", "Template"), false, () -> applyTemplate(t), () -> deleteTemplate(idx),
                    "Click: lay it out here. Right-click: delete it");
        }
        newRow();
        templateName.setX(fx0);
        templateName.setY(fy);
        templateName.setWidth(fx1 - fx0 - 40);
        templateName.visible = fy > 18 && fy < bottom() - 12;
        fx = fx1 - 36;
        chip(g, "Save", false, this::saveTemplate, "Save this page's layout as a template");
        header(g, "Send this layout to a friend");
        newRow();
        sendTo.setX(fx0);
        sendTo.setY(fy);
        sendTo.setWidth(fx1 - fx0 - 40);
        sendTo.visible = fy > 18 && fy < bottom() - 12;
        fx = fx1 - 36;
        chip(g, "Send", false, this::sendLayout, "They get the arrangement as a template to fill with their own pictures");
        header(g, "Layers (top first)");
        List<Box> order = new ArrayList<>(boxes);
        order.removeIf(b -> b.side != view);
        order.sort((a, c) -> Integer.compare(c.z, a.z));
        for (Box b : order) {
            newRow();
            boolean on = b == selected;
            int y = fy;
            g.fill(fx0, y, fx1, y + 12, on ? CHIP_ON : 0x20000000);
            g.drawString(font, font.plainSubstrByWidth(boxName(b), fx1 - fx0 - 34), fx0 + 2, y + 2, b.hidden ? DIM : TEXT, false);
            hots.add(new Hot(fx0, y, fx1 - 32, y + 12, () -> select(b), null, null));
            String eye = b.hidden ? "-" : "o";
            g.drawString(font, eye, fx1 - 28, y + 2, TEXT, false);
            hots.add(new Hot(fx1 - 30, y, fx1 - 18, y + 12, () -> {
                mark();
                b.hidden = !b.hidden;
            }, null, null));
            g.drawString(font, b.locked ? "L" : "u", fx1 - 14, y + 2, b.locked ? 0xFFE0B040 : DIM, false);
            hots.add(new Hot(fx1 - 16, y, fx1, y + 12, () -> {
                mark();
                b.locked = !b.locked;
            }, null, null));
            fy += 13;
        }
    }

    private void drawFontPicker(GuiGraphics g, int x0) {
        header(g, "Pick a hand");
        chip(g, "Back", false, () -> fontPicker = false, null);
        chip(g, "Journal hand", false, () -> setFont(null), "Use your journal style's hand");
        String lastGroup = null;
        List<JsonObject> hs = hands();
        int skip = fontScroll;
        for (JsonObject h : hs) {
            String grp = Cfg.s(h, "group", "Other");
            if (!grp.equals(lastGroup)) {
                header(g, grp);
                lastGroup = grp;
            }
            if (skip-- > 0) {
                continue;
            }
            newRow();
            String id = Cfg.s(h, "id", "");
            String f = Cfg.s(h, "font", "minecraft:default");
            Style st = art() || f.startsWith("minecraft:") ? Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(f))) : Style.EMPTY;
            Component c = Component.literal(Cfg.s(h, "name", id)).withStyle(st);
            boolean hover = mx >= fx0 && mx < fx1 && my >= fy && my < fy + 14;
            g.fill(fx0, fy, fx1, fy + 13, hover ? CHIP_HOVER : 0x20000000);
            g.drawString(font, c, fx0 + 3, fy + 3, TEXT, false);
            int yy = fy;
            hots.add(new Hot(fx0, yy, fx1, yy + 13, () -> setFont(id), null, null));
            fy += 14;
        }
    }

    private void wrapText(GuiGraphics g, String s) {
        newRow();
        for (FormattedCharSequence l : font.split(Component.literal(s), fx1 - fx0)) {
            g.drawString(font, l, fx0, fy, DIM, false);
            fy += 10;
        }
    }
}
