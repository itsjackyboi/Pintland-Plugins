package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.ImageCache;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import com.pintland.log.client.custom.BookArt;
import com.pintland.log.client.custom.BookTabs;
import com.pintland.log.client.custom.JournalStyle;
import com.pintland.log.client.custom.PressedArt;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.Messages;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * The book. A renderer only: tabs, sizes, colours, fonts, icons and sounds come from the server's
 * layout.yml (see {@link Cfg}), art from the asset bundle, and words from the server. Without the
 * bundle it still works, drawn with plain colours and the default font.
 *
 * <p>Pages are laid out once into lists of draw operations and click areas, then drawn every
 * frame. Cosmetic effects (smudges, stains, blood, aging) are applied only while drawing; the
 * stored text is never touched.
 */
public final class LogBookScreen extends Screen {

    private static final int LEATHER = 0xFF5A2C18, PARCHMENT = 0xFFE8D6AC, PARCHMENT_EDGE = 0xFFC8B48C;
    private static final int FOOTER_SPACE = 30;

    private String tab;
    private int spread;
    private long flipStart;
    private final List<Page> pages = new ArrayList<>();
    private final List<TabHit> tabHits = new ArrayList<>();
    private int bx, by;
    private float scale = 1f;
    private int virtualWidth;
    private int[] prevArrow = new int[4], nextArrow = new int[4], newPageBtn = new int[4], settingsBtn = new int[4];
    private int[] firstArrow = new int[4], lastArrow = new int[4];
    private int[] arrangeBtn = new int[4], cameraBtn = new int[4], ribbonBtn = new int[4];
    private final List<int[]> ribbonHits = new ArrayList<>();
    private EditBox searchBox;
    private String notice;
    private long noticeUntil;
    private boolean nauseous;

    public LogBookScreen(String tab) {
        super(Component.literal("Captain's Log"));
        this.tab = tab;
    }

    /** Show the last page as soon as this entry (or a copy pointing at it) has arrived. */
    private String endFor;

    /** Open a tab at its last page, where a just-saved picture lands. */
    public static LogBookScreen atEnd(String tab, String expectId) {
        LogBookScreen b = new LogBookScreen(tab);
        b.endFor = expectId;
        b.spread = Integer.MAX_VALUE;
        return b;
    }

    private void maybeJumpToEnd() {
        if (endFor == null) {
            return;
        }
        spread = Math.max(0, (pages.size() + 1) / 2 - 1);
        Messages.TabPage d = LogClient.get().page(tab);
        if (d != null && d.items() != null && d.items().stream().anyMatch(e -> endFor.equals(e.id())
                || e.meta() != null && endFor.equals(Cfg.s(e.meta(), "ref", "")))) {
            endFor = null; // it's here: from now on the player turns the pages
        }
    }

    /** Reopen at a spread (where the book was left, or a ribbon). */
    public LogBookScreen(String tab, int spread) {
        this(tab);
        this.spread = Math.max(0, spread);
    }

    @Override
    public void removed() {
        if (tab != null && !tab.startsWith("lectern:") && !"search".equals(tab) && !tab.isEmpty()) {
            LogClient.resumeTab = tab;
            LogClient.resumeSpread = spread;
        }
        super.removed();
    }

    private boolean readOnly() {
        return tab != null && tab.startsWith("lectern:");
    }

    private JsonObject cfg() {
        return LogClient.get().config();
    }

    @Override
    protected void init() {
        if (flipStart == 0) {
            play(Cfg.s(cfg(), "book.open-sound", "minecraft:item.book.put"));
        }
        LogClient.get().requestTab(tab, 0);
        LogClient.get().requestTab("decor", 0);
        LogClient.get().requestTab(Protocol.TAB_LAYOUT, 0);
        computeScale();
        int sw = Math.round(200 * scale);
        String old = searchBox == null ? "" : searchBox.getValue();
        searchBox = new EditBox(font, (width - sw) / 2, Math.max(2, Math.round((by - 18) * scale)), sw, 14, Component.literal("Search"));
        searchBox.setHint(Component.literal("Search every tab..."));
        searchBox.setMaxLength(64);
        searchBox.setValue(old);
        addRenderableWidget(searchBox);
        layoutPages();
        maybeJumpToEnd();
        if (!readOnly() && LogClient.get().connected() && !TourScreen.seen() && minecraft != null && minecraft.screen == this) {
            minecraft.execute(() -> minecraft.setScreen(new TourScreen(this))); // the first time the book opens
        }
    }

    /** Where a part of the book is on screen, for the guided tour: {x0, y0, x1, y1}, or null. */
    public int[] tourTarget(String what) {
        int bw = Cfg.i(cfg(), "book.width", 340), bh = Cfg.i(cfg(), "book.height", 210);
        int[] r = switch (what) {
            case "book" -> new int[] {bx, by, bx + bw, by + bh};
            case "left" -> new int[] {bx + 8, by + 6, bx + bw / 2 - 1, by + bh - 6};
            case "tabs" -> {
                if (tabHits.isEmpty()) {
                    yield null;
                }
                int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
                for (TabHit t : tabHits) {
                    x0 = Math.min(x0, t.x0());
                    y0 = Math.min(y0, t.y0());
                    x1 = Math.max(x1, t.x1());
                    y1 = Math.max(y1, t.y1());
                }
                yield new int[] {x0, y0, x1, y1};
            }
            case "arrange" -> arrangeBtn[2] > 0 ? arrangeBtn : newPageBtn;
            case "camera" -> cameraBtn;
            case "settings" -> settingsBtn;
            default -> null;
        };
        if (r == null || r[2] <= r[0]) {
            return null;
        }
        return new int[] {Math.round(r[0] * scale), Math.round(r[1] * scale), Math.round(r[2] * scale), Math.round(r[3] * scale)};
    }

    private void computeScale() {
        int bw = Cfg.i(cfg(), "book.width", 340), bh = Cfg.i(cfg(), "book.height", 210);
        int needW = bw + 2 * (Cfg.i(cfg(), "book.tab-marker.active-poke", 58) + 6);
        int needH = bh + FOOTER_SPACE + 24;
        scale = Math.min(1f, Math.min(width / (float) needW, height / (float) needH));
        int vw = Math.round(width / scale), vh = Math.round(height / scale);
        virtualWidth = vw;
        bx = (vw - bw) / 2;
        by = (vh - bh - FOOTER_SPACE) / 2 + 12;
    }

    /** Switch to another tab, as if its marker was clicked. */
    public void showTab(String id) {
        if (!id.equals(tab)) {
            tab = id;
            spread = 0;
            if (!"search".equals(id)) {
                LogClient.get().requestTab(tab, 0);
            }
            layoutPages();
            flip();
        }
    }

    /** Server data or config changed: lay the pages out again. */
    public void contentChanged() {
        layoutPages();
        maybeJumpToEnd();
    }

    /** Turn forward (1) or back (-1) one spread, as the arrows do. */
    public void turnPage(int dir) {
        turn(dir);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void notice(String s) {
        notice = s;
        noticeUntil = System.currentTimeMillis() + 4000;
    }

    // ---- page model -----------------------------------------------------------------------

    /** Something drawn at a position relative to the page's top-left corner. */
    @FunctionalInterface
    private interface Op {
        void draw(GuiGraphics g, int px, int py);
    }

    private record Hit(Messages.Entry entry, int y0, int y1, int x0, int x1) {
        Hit(Messages.Entry entry, int y0, int y1) {
            this(entry, y0, y1, -1000, 1000);
        }
    }

    private static final class Page {
        final List<Op> ops = new ArrayList<>();
        final List<Op> overlays = new ArrayList<>(); // effects, drawn over the ink
        final List<Hit> hits = new ArrayList<>();
        long oldest = Long.MAX_VALUE;
        int height;
        JsonObject arrangement;
        /** Lift-up flaps on a hand-made page: page-local rectangle and the flap's key. */
        final List<Flap> flaps = new ArrayList<>();
        /** Clickable contents lines: y0, y1 and a holder for the page they lead to. */
        final List<Jump> jumps = new ArrayList<>();
    }

    private record Jump(int y0, int y1, int[] target) {}

    private record Flap(int x0, int y0, int x1, int y1, String key) {}

    /** Flaps a reader has lifted (until the book is closed). */
    private final java.util.Set<String> liftedFlaps = new java.util.HashSet<>();
    /** Text effects of the arranged box being laid out (desk editor), or null. */
    private com.pintland.log.client.custom.RichRender.Fx boxFx;

    private String pendingJump;
    private String highlightId;
    private long highlightUntil;

    private boolean art() {
        return LogClient.get().bundle().isActive();
    }

    private Style fontStyle(String fontId) {
        return art() ? Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(fontId))) : Style.EMPTY;
    }

    private JournalStyle st = null;
    /** Element looks for this layout pass. */
    private JournalStyle.Element eTitle, eDate, eText, eQuote, eGm, eCap, eNote, eLabel;
    /** Template engine knobs for this layout pass. */
    private String engine = "flow";
    private int textXBase = 24;
    private JsonObject templateCfg = new JsonObject();

    private JournalStyle style() {
        return st == null ? (st = JournalStyle.current()) : st;
    }

    private Style styleOf(JournalStyle.Element el) {
        Style s = fontStyle(style().fontFor(el.font()));
        return el.italic() ? s.withItalic(true) : s;
    }

    private Component styled(String text, JournalStyle.Element el) {
        return Component.literal(text).withStyle(styleOf(el));
    }

    /** The player's chosen handwriting (their setting), else the server's default. */
    private Style handStyle() {
        if (eText != null) {
            return styleOf(eText);
        }
        String hand = LogClient.get().setting("hand", Cfg.s(cfg(), "fonts.default-hand", "caveat"));
        for (JsonElement e : Cfg.arr(cfg(), "fonts.hands")) {
            if (e.isJsonObject() && hand.equals(Cfg.s(e.getAsJsonObject(), "id", ""))) {
                return fontStyle(Cfg.s(e.getAsJsonObject(), "font", "minecraft:default"));
            }
        }
        return Style.EMPTY;
    }

    private Style labelStyle() {
        return fontStyle(Cfg.s(cfg(), "fonts.label", "minecraft:default"));
    }

    private boolean effectOn(String key) {
        return Cfg.b(cfg(), "effects." + key + ".enabled", true) && style().effect(key);
    }

    // ---- layout ----------------------------------------------------------------------------

    private Page page;
    private int y, w, h, lh;

    private void newPage() {
        page = new Page();
        pages.add(page);
        y = 0;
    }

    /** Formatted text (bold, colours, sizes, hands per word), wrapped and carried over pages. */
    private void richBody(String body, int x, int width, Style base, int color, float scale) {
        var lines = com.pintland.log.client.custom.RichRender.layout(font, com.pintland.log.common.RichText.parse(body), width, base, color, scale,
                boxLineH > 0 ? boxLineH : lh, art(), boxFx == null ? com.pintland.log.client.custom.RichRender.Fx.NONE : boxFx);
        for (var line : lines) {
            if (y + line.height() > h) {
                newPage();
            }
            int ly = y;
            List<com.pintland.log.client.custom.RichRender.Line> one = List.of(new com.pintland.log.client.custom.RichRender.Line(line.pieces(), 0,
                    line.height(), line.start(), line.end(), line.marker(), line.indent()));
            String al = boxAlign != null ? boxAlign : "left";
            var fxNow = boxFx == null ? com.pintland.log.client.custom.RichRender.Fx.NONE : boxFx;
            page.ops.add((g, px, py) -> com.pintland.log.client.custom.RichRender.draw(g, font, one, px + x, py + ly, width, al, fxNow));
            y += line.height();
        }
    }

    private void textScaled(FormattedCharSequence s, int x, int ty, int color, float scale) {
        if (scale == 1f) {
            text(s, x, ty, color, false);
            return;
        }
        page.ops.add((g, px, py) -> {
            g.pose().pushMatrix();
            g.pose().translate(px + x, py + ty);
            g.pose().scale(scale, scale);
            g.drawString(font, s, 0, 0, color, false);
            g.pose().popMatrix();
        });
    }

    private void text(FormattedCharSequence s, int x, int ty, int color, boolean small) {
        page.ops.add((g, px, py) -> {
            if (small) {
                g.pose().pushMatrix();
                g.pose().translate(px + x, py + ty);
                g.pose().scale(0.75f, 0.75f);
                g.drawString(font, s, 0, 0, color, false);
                g.pose().popMatrix();
                return;
            }
            if (nauseous && effectOn("nausea-smudge")) {
                // Render-time ink smudge: faint ghost copies drift a little. Text itself unchanged.
                float off = (float) Cfg.i(cfg(), "effects.nausea-smudge.max-offset", 2);
                double t = System.currentTimeMillis() / 600.0;
                int a = (int) (Math.sin(t + ty) * off), b = (int) (Math.cos(t * 0.7 + x) * off * 0.5);
                g.drawString(font, s, px + x + a, py + ty + b, (color & 0x00FFFFFF) | 0x50000000, false);
            }
            g.drawString(font, s, px + x, py + ty, color, false);
        });
    }

    private void layoutPages() {
        pages.clear();
        if (font == null) {
            return;
        }
        w = Cfg.i(cfg(), "book.left-page.width", 138);
        h = Cfg.i(cfg(), "book.left-page.height", 172);
        lh = Cfg.i(cfg(), "fonts.line-height", 12);
        int ink = Cfg.color(cfg(), "colors.ink", 0xFF3A2414);
        int heading = Cfg.color(cfg(), "colors.heading", 0xFF5E1E14);
        int faded = Cfg.color(cfg(), "colors.ink-faded", 0xFF7A5B3E);
        int ruleColor = Cfg.color(cfg(), "colors.date-rule", 0xFF9C7A52);
        int gmInk = Cfg.color(cfg(), "colors.gm-ink", 0xFF1F3F6B);
        st = JournalStyle.current();
        Integer paperInk = st.paperInk(st.paper(tab));
        if (paperInk != null) {
            ink = paperInk;
            heading = paperInk;
            faded = (paperInk & 0x00FFFFFF) | 0xB0000000;
        }
        eTitle = st.element("page-title", heading);
        eDate = st.element("date", heading);
        eText = st.element("entry-text", ink);
        eQuote = st.element("quote", ink);
        eGm = st.element("gm", gmInk);
        eCap = st.element("caption", faded);
        eNote = st.element("margin-note", faded);
        eLabel = st.element("label", faded);
        ink = eText.color();
        heading = eTitle.color();
        faded = eCap.color();
        gmInk = eGm.color();
        lh = Math.max(8, st.i("line-spacing", lh));
        Style hand = styleOf(eText);
        Style label = styleOf(eLabel);
        String templateId = st.template(tab);
        templateCfg = new JsonObject();
        for (JsonElement t : Cfg.arr(cfg(), "page-templates")) {
            if (t.isJsonObject() && templateId.equals(Cfg.s(t.getAsJsonObject(), "id", ""))) {
                templateCfg = t.getAsJsonObject();
            }
        }
        engine = Cfg.s(templateCfg, "engine", "flow");
        textXBase = "margin".equals(engine) ? Cfg.i(templateCfg, "margin", 26) : 24;
        if ("columns".equals(engine)) {
            w = (w - Cfg.i(templateCfg, "gap", 6)) / 2;
        }

        newPage();
        FormattedCharSequence titleSeq = styled(tabTitle(tab), eTitle).getVisualOrderText();
        text(titleSeq, alignX(eTitle, font.width(titleSeq), w, true), y, heading, false);
        y += lh + 4;
        Map<String, int[]> chapterPage = new HashMap<>();
        Map<String, int[]> categoryPage = new HashMap<>();
        boolean opener = !"search".equals(tab) && !"trash".equals(tab) && !readOnly();
        if (opener) {
            layoutOpener(LogClient.get().page(tab), chapterPage, categoryPage);
        }

        Messages.TabPage data = LogClient.get().page(tab);
        List<Messages.Entry> items = data == null || data.items() == null ? List.of() : data.items();
        if (items.isEmpty()) {
            String msg = "crew".equals(tab) && LogClient.get().selectedCrew() == null
                    ? "No ship's log yet. Found a crew or accept an invitation: click Crews below."
                    : data == null
                    ? ("search".equals(tab) ? "Searching..." : LogClient.get().connected() ? "Turning the pages..." : "Not synced yet.")
                    : "search".equals(tab) ? "Nothing found." : "Nothing written here yet.";
            text(Component.literal(msg).withStyle(hand).getVisualOrderText(), 0, y, faded, false);
            return;
        }
        // Every tab reads front to back: the newest entries are the last pages (search keeps its ranking).
        if (!"search".equals(tab)) {
            items = new ArrayList<>(items);
            items.sort(java.util.Comparator.comparingLong(Messages.Entry::createdAt).thenComparing(Messages.Entry::id));
        }
        // Field notes and NPC boxes follow the picture they belong to, whatever their age.
        items = followPictures(items);
        if ("fieldguide".equals(tab)) {
            items = byCategory(items);
        }
        if (opener) {
            newPage(); // the opener has a page to itself; the tab's pages start on the next
        }
        String lastCategory = null;
        String lastDate = null;
        boolean contentOnPage = false;
        // Arranged pages: entries the player placed by hand, kept together where the first one falls.
        Map<String, JsonObject> arrangementAt = new HashMap<>();
        java.util.Set<String> arranged = new java.util.HashSet<>();
        Map<String, Messages.Entry> byId = new HashMap<>();
        for (Messages.Entry e : items) {
            byId.put(e.id(), e);
        }
        Messages.TabPage layouts = LogClient.get().page(Protocol.TAB_LAYOUT);
        if (layouts != null && layouts.items() != null && !"search".equals(tab) && !"trash".equals(tab)) {
            for (Messages.Entry a : layouts.items()) {
                JsonObject am = arrangementBody(a);
                if (am == null || !tab.equals(Cfg.s(am, "tab", "")) || !byId.containsKey(Cfg.s(am, "anchor", ""))) {
                    continue;
                }
                am.addProperty("_id", a.id());
                am.addProperty("_rev", a.rev());
                arrangementAt.put(Cfg.s(am, "anchor", ""), am);
                for (JsonElement id : Cfg.arr(am, "entries")) {
                    arranged.add(id.getAsString());
                }
            }
        }
        // a crew's pages are arranged in the crew's own log, so every crewmate sees the same page
        if ("crew".equals(tab)) {
            for (Messages.Entry a : items) {
                if (!Protocol.TYPE_ARRANGEMENT.equals(a.type())) {
                    continue;
                }
                JsonObject am = arrangementBody(a);
                if (am == null || !byId.containsKey(Cfg.s(am, "anchor", ""))) {
                    continue;
                }
                am.addProperty("_id", a.id());
                am.addProperty("_rev", a.rev());
                arrangementAt.put(Cfg.s(am, "anchor", ""), am);
                for (JsonElement id : Cfg.arr(am, "entries")) {
                    arranged.add(id.getAsString());
                }
            }
        }
        List<Messages.Entry> pictures = new ArrayList<>();
        for (Messages.Entry e : items) {
            JsonObject meta = e.meta() == null ? new JsonObject() : e.meta();
            if (arrangementAt.containsKey(e.id())) {
                if (contentOnPage) {
                    newPage();
                }
                layoutArranged(arrangementAt.get(e.id()), byId);
                for (JsonElement id : Cfg.arr(arrangementAt.get(e.id()), "entries")) { // chapters on a hand-arranged page
                    int[] at = chapterPage.get(id.getAsString());
                    if (at != null) {
                        at[0] = pages.size() - 1;
                    }
                }
                newPage();
                contentOnPage = false;
                lastDate = null;
                continue;
            }
            if (arranged.contains(e.id()) || Protocol.TYPE_ARRANGEMENT.equals(e.type()) || "scrap-page".equals(e.type())) {
                continue; // arrangements and blank scrapbook pages only show through their page
            }
            if ("fieldguide".equals(tab)) {
                String cat = Cfg.s(meta, "category", "");
                if (!cat.isEmpty() && !cat.equals(lastCategory)) {
                    if (contentOnPage) {
                        newPage();
                        contentOnPage = false;
                    }
                    lastCategory = cat;
                    if (categoryPage.containsKey(cat)) {
                        categoryPage.get(cat)[0] = pages.size() - 1;
                    }
                    String head = categoryTitle(cat);
                    FormattedCharSequence hs = styled(head, st.element("chapter", eTitle.color())).getVisualOrderText();
                    text(hs, (w - font.width(hs)) / 2, y, eTitle.color(), false);
                    y += lh + 6;
                }
            }
            if ("chapter".equals(e.type())) {
                if (contentOnPage) {
                    newPage();
                    contentOnPage = false;
                    lastDate = null;
                }
                if (chapterPage.containsKey(e.id())) {
                    chapterPage.get(e.id())[0] = pages.size() - 1;
                }
            }
            if ("title-text".equals(e.type()) && chapterPage.containsKey(e.id())) {
                chapterPage.get(e.id())[0] = pages.size() - 1;
            }
            if ("facing".equals(engine) && Cfg.b(meta, "image", false)) {
                pictures.add(e); // drawn on the left pages afterwards
                continue;
            }
            String pageTitle = Cfg.s(meta, "title", null);
            boolean isImage = Cfg.b(meta, "image", false);
            boolean pageBreak = Cfg.b(meta, "pageBreak", false) || isImage && Cfg.b(meta, "fullPage", false)
                    || "plate".equals(engine) && (pageTitle != null || isImage);
            if (pageBreak && contentOnPage) {
                newPage();
                lastDate = null;
            }
            contentOnPage = true;
            String date = dateText(e);
            if (date != null && !date.equals(lastDate) && !"letter".equals(e.type()) && !"ledger".equals(engine)) {
                List<FormattedCharSequence> dl = font.split(styled(date, eDate), w);
                if (y + dl.size() * lh + 6 + lh > h) {
                    newPage();
                }
                for (FormattedCharSequence l : dl) {
                    text(l, alignX(eDate, font.width(l), w, false), y, eDate.color(), false);
                    y += lh;
                }
                int ry = y;
                String divider = st.divider();
                int dividerW = w;
                page.ops.add((g, px, py) -> BookArt.drawDivider(g, divider, px, py + ry, dividerW, ruleColor));
                y += 4;
                lastDate = date;
            }
            Page startPage = page;
            int startY = y;
            // The Log is a dated scrapbook: every kind of entry there shows its time, not only plain ones.
            if ("log".equals(tab) && st.b("times", true) && (pageTitle != null || isImage || "letter".equals(e.type()))) {
                String hhmm = new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date(e.createdAt()));
                FormattedCharSequence tseq = Component.literal(hhmm).withStyle(label).getVisualOrderText();
                text(tseq, w - (int) (font.width(tseq) * 0.75f) - 1, y + 1, faded, true);
            }
            int opsBefore = page.ops.size();
            String fmt = Cfg.s(meta, "format", "");
            if (Cfg.b(meta, "sealed", false) && (e.text() == null || e.text().isEmpty())) {
                layoutSealed(e, meta);
            } else if ("chapter".equals(e.type()) || "title-text".equals(e.type()) || "subtitle-text".equals(e.type())) {
                layoutHeading(e, meta);
            } else if ("achievement".equals(e.type())) {
                layoutAchievement(e, meta);
            } else if ("treasure-map".equals(e.type())) {
                layoutMap(e, meta);
            } else if ("margin-note".equals(fmt) || "photo-note".equals(e.type())) {
                layoutNote(e, meta);
            } else if ("npc-box".equals(e.type())) {
                layoutNpcBox(e, meta, faded);
            } else if ("ledger".equals(engine) && !isImage && pageTitle == null && !"letter".equals(e.type())) {
                layoutLedgerRow(e, meta, ink, faded, hand, label);
            } else if ("letter".equals(e.type())) {
                layoutLetter(e, meta, ink, faded, hand);
            } else if (isImage) {
                layoutImage(e, meta, heading, faded, hand);
            } else if (pageTitle != null) {
                layoutTitled(e, meta, pageTitle, ink, heading, faded, hand, label);
            } else {
                layoutEntry(e, meta, ink, gmInk, faded, hand, label);
            }
            if (("scrapbook".equals(engine) || "card".equals(fmt)) && startPage == page && page.ops.size() > opsBefore) {
                cardify(page, opsBefore, startY, y, e.id().hashCode());
                y += 6; // a little paper between the cards
            }
            // click areas, and per-page facts for effects
            if (startPage == page) {
                page.hits.add(new Hit(e, startY, y));
            } else {
                startPage.hits.add(new Hit(e, startY, h));
                page.hits.add(new Hit(e, 0, y));
            }
            startPage.oldest = Math.min(startPage.oldest, e.createdAt());
            addFx(startPage, meta, startY);
        }
        if ("facing".equals(engine)) {
            facePictures(pictures);
        } else if ("columns".equals(engine)) {
            mergeColumns(Cfg.i(templateCfg, "gap", 6));
        }
        layoutDecor();
        if (pendingJump != null) {
            for (int i = 0; i < pages.size(); i++) {
                for (Hit hh : pages.get(i).hits) {
                    if (hh.entry().id().equals(pendingJump)) {
                        spread = i / 2;
                        highlightId = pendingJump;
                        highlightUntil = System.currentTimeMillis() + 3500;
                        pendingJump = null;
                        break;
                    }
                }
                if (pendingJump == null) {
                    break;
                }
            }
        }
        spread = Math.max(0, Math.min(spread, (pages.size() - 1) / 2));
    }

    // ---- 0.4.0: opener, contents, headings, achievements, maps, capsules -------------------------

    private String introFor(String id) {
        for (JsonElement t : Cfg.arr(cfg(), "tabs")) {
            if (t.isJsonObject() && id.equals(Cfg.s(t.getAsJsonObject(), "id", ""))) {
                return Cfg.s(t.getAsJsonObject(), "intro", null);
            }
        }
        BookTabs.Tab bt = BookTabs.get(id);
        return bt != null && bt.custom() ? "Your own tab. Start a chapter for each part of it and it will be listed below." : null;
    }

    /** The first page of a tab: what it's for, then its contents (chapters, or the Field Guide's parts). */
    private void layoutOpener(Messages.TabPage data, Map<String, int[]> chapterPage, Map<String, int[]> categoryPage) {
        String intro = introFor(tab);
        JournalStyle.Element note = st.element("caption", eCap.color());
        if (intro != null) {
            for (FormattedCharSequence l : font.split(styled(intro, note), (int) (w / 0.9f))) {
                textScaled(l, 0, y, note.color(), 0.9f);
                y += Math.round(lh * 0.9f);
            }
            y += 6;
        }
        int ruleY = y;
        int rc = (eTitle.color() & 0x00FFFFFF) | 0x80000000;
        page.ops.add((g, px, py) -> BookArt.drawDivider(g, "flourish", px, py + ruleY, w, rc));
        y += 8;
        FormattedCharSequence contents = styled("Contents", st.element("subtitle", eTitle.color())).getVisualOrderText();
        text(contents, (w - font.width(contents)) / 2, y, eTitle.color(), false);
        y += lh + 2;
        if ("fieldguide".equals(tab)) {
            Messages.FieldGuideCounts counts = LogClient.get().fieldGuide();
            if (counts == null || counts.categories() == null || counts.categories().isEmpty()) {
                LogClient.get().requestFieldGuide();
                noteLines("Counting your plates...");
                return;
            }
            String section = null;
            for (Messages.FieldGuideCategory c : counts.categories()) {
                if (!c.section().equals(section)) {
                    section = c.section();
                    text(styled(section, st.element("subtitle", eTitle.color())).getVisualOrderText(), 0, y, eTitle.color(), false);
                    y += lh;
                }
                int[] target = categoryPage.computeIfAbsent(c.id(), k -> new int[] {-1});
                tocLine("   " + c.name(), c.have() + " / " + c.total(), target, c.have() >= c.total() && c.total() > 0);
            }
            return;
        }
        // Chapters, with the titles inside them indented, in reading order. The contents grow onto
        // as many pages as they need; the tab's own pages simply start later.
        List<Messages.Entry> chapters = new ArrayList<>();
        if (data != null && data.items() != null) {
            for (Messages.Entry e : data.items()) {
                if ("chapter".equals(e.type()) || "title-text".equals(e.type())) {
                    chapters.add(e);
                }
            }
        }
        chapters.sort(java.util.Comparator.comparingLong(Messages.Entry::createdAt).thenComparing(Messages.Entry::id));
        if (chapters.stream().noneMatch(c -> "chapter".equals(c.type()))) {
            noteLines("No chapters yet. Add one in the page editor: Edit page, then + Chapter.");
            if (chapters.isEmpty()) {
                return;
            }
        }
        for (Messages.Entry ch : chapters) {
            int[] target = chapterPage.computeIfAbsent(ch.id(), k -> new int[] {-1});
            boolean chapter = "chapter".equals(ch.type());
            String title = com.pintland.log.common.RichText.plain(Objects.requireNonNullElse(ch.text(), "")).strip();
            if (title.isEmpty()) {
                title = chapter ? "Untitled chapter" : "Untitled";
            }
            tocLine(chapter ? title : "   " + title, null, target, false);
        }
    }

    /** A small faded note, wrapped to the page. */
    private void noteLines(String note) {
        for (FormattedCharSequence l : font.split(Component.literal(note).withStyle(styleOf(eLabel)), w)) {
            text(l, 0, y, eCap.color(), true);
            y += 10;
        }
    }

    /** One contents line: a title, dotted leader, and the page it leads to (filled in after layout). */
    private void tocLine(String title, String right, int[] target, boolean done) {
        if (y + lh > h) { // the contents carry on over the page
            newPage();
            FormattedCharSequence more = styled("Contents, continued", st.element("caption", eCap.color())).getVisualOrderText();
            text(more, (w - font.width(more)) / 2, y, eCap.color(), false);
            y += lh + 2;
        }
        int ly = y;
        JournalStyle.Element el = eText;
        FormattedCharSequence t = styled(title.length() > 34 ? title.substring(0, 33) + "..." : title, el).getVisualOrderText();
        int color = done ? 0xFF2F5A2A : el.color();
        page.ops.add((g, px, py) -> {
            g.drawString(font, t, px, py + ly, color, false);
            String num = right != null ? right : target[0] >= 0 ? "p. " + (target[0] + 1) : "";
            int nw = font.width(num);
            int start = px + font.width(t) + 3, end = px + w - nw - 3;
            for (int x = start; x < end; x += 3) {
                g.fill(x, py + ly + 7, x + 1, py + ly + 8, (color & 0x00FFFFFF) | 0x70000000);
            }
            g.drawString(font, num, px + w - nw, py + ly, color, false);
        });
        page.jumps.add(new Jump(ly, ly + lh, target));
        y += lh;
    }

    private String categoryTitle(String cat) {
        Messages.FieldGuideCounts counts = LogClient.get().fieldGuide();
        if (counts != null && counts.categories() != null) {
            for (Messages.FieldGuideCategory c : counts.categories()) {
                if (c.id().equals(cat)) {
                    return c.section() + ": " + c.name();
                }
            }
        }
        return cat;
    }

    private List<Messages.Entry> byCategory(List<Messages.Entry> items) {
        List<String> order = new ArrayList<>();
        Messages.FieldGuideCounts counts = LogClient.get().fieldGuide();
        if (counts != null && counts.categories() != null) {
            counts.categories().forEach(c -> order.add(c.id()));
        }
        List<Messages.Entry> sorted = new ArrayList<>(items);
        sorted.sort(java.util.Comparator.comparingInt(e -> {
            String c = e.meta() != null && e.meta().has("category") ? e.meta().get("category").getAsString() : "";
            int i = order.indexOf(c);
            return i < 0 ? order.size() : i;
        }));
        return sorted;
    }

    /** Chapter heads, titles and subtitles, each with its own look (Journal Style). */
    private void layoutHeading(Messages.Entry e, JsonObject meta) {
        String kind = "chapter".equals(e.type()) ? "chapter" : "title-text".equals(e.type()) ? "title" : "subtitle";
        float defScale = "chapter".equals(kind) ? 1.6f : "title".equals(kind) ? 1.3f : 1.1f;
        JournalStyle.Element el = st.element(kind, eTitle.color());
        float scale = el.scale() == 1f ? defScale : el.scale();
        String body = com.pintland.log.common.RichText.plain(Objects.requireNonNullElse(e.text(), ""));
        int step = Math.round(lh * scale);
        if (y + step > h) {
            newPage();
        }
        for (FormattedCharSequence l : font.split(styled(body, el), (int) (w / scale))) {
            int lw = Math.round(font.width(l) * scale);
            int x = "left".equals(el.align()) && !"chapter".equals(kind) ? 0 : "right".equals(el.align()) ? w - lw : (w - lw) / 2;
            textScaled(l, x, y, el.color(), scale);
            y += step;
        }
        if ("chapter".equals(kind)) {
            int ry = y + 1, rc = (el.color() & 0x00FFFFFF) | 0x90000000;
            page.ops.add((g, px, py) -> BookArt.drawDivider(g, "flourish", px, py + ry, w, rc));
            y += 8;
        } else {
            y += 3;
        }
    }

    /** An achievement, kept in the Log: a wax medal with the item, its name and what it was for. */
    private void layoutAchievement(Messages.Entry e, JsonObject meta) {
        if (y + 36 > h) {
            newPage();
        }
        int ay = y;
        String item = Cfg.s(meta, "item", "minecraft:writable_book");
        String title = Cfg.s(meta, "title", "Achievement");
        page.ops.add((g, px, py) -> {
            int cx = px + 14, cy = py + ay + 14;
            for (int r = 13; r >= 0; r--) {
                int c = r > 11 ? 0xFF6E1A12 : r > 9 ? 0xFF8C1E14 : 0xFFA8322A;
                g.fill(cx - r, cy - (int) Math.sqrt(169 - r * r) + 1, cx + r, cy + (int) Math.sqrt(169 - r * r) - 1, c);
            }
            g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(item))), cx - 8, cy - 8);
        });
        text(styled(title, st.element("subtitle", eTitle.color())).getVisualOrderText(), 32, y + 2, eTitle.color(), false);
        int ty = y + 2 + lh;
        for (FormattedCharSequence l : font.split(styled(Objects.requireNonNullElse(e.text(), ""), eCap), w - 32)) {
            text(l, 32, ty, eCap.color(), false);
            ty += lh;
        }
        y = Math.max(ay + 32, ty) + 4;
    }

    /** A treasure map page: an old chart with a dotted trail and an X. */
    private void layoutMap(Messages.Entry e, JsonObject meta) {
        int mh = 80;
        if (y + mh + lh > h) {
            newPage();
        }
        int my = y;
        int seed = Cfg.i(meta, "seed", e.id().hashCode());
        boolean found = Cfg.b(meta, "found", false);
        page.ops.add((g, px, py) -> {
            int x0 = px + 4, y0 = py + my, x1 = px + w - 4, y1 = py + my + mh;
            g.fill(x0, y0, x1, y1, 0xFFE2CB96);
            for (int i = 0; i < 5; i++) { // islands
                int ix = x0 + 10 + Math.floorMod(seed * (i + 3) * 31, Math.max(1, x1 - x0 - 30));
                int iy = y0 + 8 + Math.floorMod(seed * (i + 7) * 17, mh - 24);
                g.fill(ix, iy, ix + 10 + i * 2, iy + 6, 0xFFB89A5E);
            }
            int sx = x0 + 8, sy = y1 - 10, ex = x0 + (x1 - x0) * 2 / 3, ey = y0 + mh / 3;
            for (int k = 0; k <= 20; k += 2) { // the dotted trail
                int tx = sx + (ex - sx) * k / 20, ty = sy + (ey - sy) * k / 20 + (int) (Math.sin(k + seed) * 4);
                g.fill(tx, ty, tx + 2, ty + 1, 0xFF5A3A1E);
            }
            g.fill(ex - 3, ey - 3, ex - 2, ey - 2, 0xFFB02E26);
            for (int k = -3; k <= 3; k++) { // the X
                g.fill(ex + k, ey + k, ex + k + 1, ey + k + 1, 0xFFB02E26);
                g.fill(ex + k, ey - k, ex + k + 1, ey - k + 1, 0xFFB02E26);
            }
            BookArt.drawStamp(g, font, x1 - 16, y0 + 14, found ? "FOUND" : "N", seed, "round", 0xFF5A3A1E, false);
        });
        y += mh + 3;
        for (FormattedCharSequence l : font.split(styled(Objects.requireNonNullElse(e.text(), ""), eText), w)) {
            if (y + lh > h) {
                newPage();
            }
            text(l, 0, y, eText.color(), false);
            y += lh;
        }
        y += 4;
    }

    /** A time capsule still sealed: wax and the day it opens. The server keeps its words until then. */
    private void layoutSealed(Messages.Entry e, JsonObject meta) {
        if (y + 40 > h) {
            newPage();
        }
        int sy = y;
        String until;
        if (meta.has("sealedUntil")) {
            until = new java.text.SimpleDateFormat("d MMMM yyyy").format(new java.util.Date(meta.get("sealedUntil").getAsLong()));
        } else {
            until = "Pintland day " + Cfg.i(meta, "sealedUntilDay", 0);
        }
        page.ops.add((g, px, py) -> {
            g.fill(px + 4, py + sy, px + w - 4, py + sy + 34, 0xFFD8C08C);
            int cx = px + w / 2, cy = py + sy + 17;
            g.fill(cx - 7, cy - 5, cx + 7, cy + 5, 0xFF8C1E14);
            g.fill(cx - 5, cy - 7, cx + 5, cy + 7, 0xFF8C1E14);
            g.fill(cx - 3, cy - 3, cx + 3, cy + 3, 0xFFA8322A);
        });
        y += 36;
        text(Component.literal("A time capsule, sealed until " + until + ".").withStyle(styleOf(eLabel)).getVisualOrderText(), 4, y, eCap.color(), true);
        y += 12;
    }

    private static List<Messages.Entry> followPictures(List<Messages.Entry> items) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        items.forEach(e -> ids.add(e.id()));
        Map<String, List<Messages.Entry>> attached = new HashMap<>();
        List<Messages.Entry> rest = new ArrayList<>();
        for (Messages.Entry e : items) {
            String to = e.meta() != null && e.meta().has("attachedTo") ? e.meta().get("attachedTo").getAsString() : null;
            if (to != null && ids.contains(to)) {
                attached.computeIfAbsent(to, k -> new ArrayList<>()).add(e);
            } else {
                rest.add(e);
            }
        }
        if (attached.isEmpty()) {
            return items;
        }
        List<Messages.Entry> out = new ArrayList<>();
        for (Messages.Entry e : rest) {
            out.add(e);
            List<Messages.Entry> notes = attached.get(e.id());
            if (notes != null) {
                notes.sort(java.util.Comparator.comparingLong(Messages.Entry::createdAt));
                out.addAll(notes);
            }
        }
        return out;
    }

    // ---- template helpers ---------------------------------------------------------------------

    private int alignX(JournalStyle.Element el, int textW, int width, boolean centreDefault) {
        String a = el.align();
        if ("right".equals(a)) {
            return Math.max(0, width - textW);
        }
        if ("center".equals(a) || centreDefault && "left".equals(a) && el == eTitle && !st.doc().has("el")) {
            return Math.max(0, (width - textW) / 2);
        }
        return 0;
    }

    private String dateText(Messages.Entry e) {
        String fmt = st.dateFormat();
        String pint = Objects.requireNonNullElse(e.pintlandDate(), "Unknown date");
        String real = new java.text.SimpleDateFormat("d MMM yyyy").format(new java.util.Date(e.createdAt()));
        return switch (fmt) {
            case "none" -> null;
            case "real" -> real;
            case "both" -> pint + " (" + real + ")";
            default -> pint;
        };
    }

    /** Scrapbook: the entry becomes a little card, tilted and taped, seeded so it never jumps. */
    private void cardify(Page p, int from, int y0, int y1, int seed) {
        List<Op> inner = new ArrayList<>(p.ops.subList(from, p.ops.size()));
        p.ops.subList(from, p.ops.size()).clear();
        int tilt = Cfg.i(templateCfg, "tilt", 4);
        float rot = (float) Math.toRadians(((Math.floorMod(seed, 2 * tilt + 1)) - tilt) * 0.8);
        int card = Cfg.color(templateCfg, "card", 0xFFF4ECD8);
        int cw = w;
        p.ops.add((g, px, py) -> {
            g.pose().pushMatrix();
            g.pose().translate(px + cw / 2f, py + (y0 + y1) / 2f);
            g.pose().rotate(rot);
            g.pose().translate(-(px + cw / 2f), -(py + (y0 + y1) / 2f));
            g.fill(px - 3, py + y0 - 2, px + cw + 3, py + y1, card);
            g.fill(px - 3, py + y1, px + cw + 3, py + y1 + 1, 0x40000000);
            for (Op op : inner) {
                op.draw(g, px, py);
            }
            g.fill(px + cw / 2 - 8, py + y0 - 5, px + cw / 2 + 8, py + y0 + 1, 0x90E8E0C8);
            g.pose().popMatrix();
        });
    }

    /** Two columns: the column pages laid out at half width are paired side by side. */
    private void mergeColumns(int gap) {
        List<Page> cols = new ArrayList<>(pages);
        pages.clear();
        int colW = w;
        for (int i = 0; i < cols.size(); i += 2) {
            Page left = cols.get(i);
            Page merged = new Page();
            merged.ops.addAll(left.ops);
            merged.overlays.addAll(left.overlays);
            merged.hits.addAll(left.hits.stream().map(hh -> new Hit(hh.entry(), hh.y0(), hh.y1(), 0, colW)).toList());
            merged.oldest = left.oldest;
            if (i + 1 < cols.size()) {
                Page right = cols.get(i + 1);
                int off = colW + gap;
                right.ops.forEach(op -> merged.ops.add((g, px, py) -> op.draw(g, px + off, py)));
                right.overlays.forEach(op -> merged.overlays.add((g, px, py) -> op.draw(g, px + off, py)));
                right.hits.forEach(hh -> merged.hits.add(new Hit(hh.entry(), hh.y0(), hh.y1(), off, off + colW)));
                merged.oldest = Math.min(merged.oldest, right.oldest);
                int lineX = colW + gap / 2;
                merged.ops.add(0, (g, px, py) -> g.fill(px + lineX, py + 14, px + lineX + 1, py + h - 4, 0x30402010));
            }
            pages.add(merged);
        }
        w = colW * 2 + gap;
    }

    /** Pictures left, words right: each spread puts a picture page beside a page of writing. */
    private void facePictures(List<Messages.Entry> pictures) {
        List<Page> words = new ArrayList<>(pages);
        List<Page> pics = new ArrayList<>();
        pages.clear();
        for (Messages.Entry e : pictures) {
            newPage();
            JsonObject meta = e.meta() == null ? new JsonObject() : e.meta().deepCopy();
            meta.addProperty("fullPage", true);
            layoutImage(e, meta, eTitle.color(), eCap.color(), styleOf(eText));
            page.hits.add(new Hit(e, 0, h));
            pics.add(page);
        }
        pages.clear();
        int n = Math.max(words.size(), pics.size());
        for (int i = 0; i < n; i++) {
            pages.add(i < pics.size() ? pics.get(i) : new Page());
            pages.add(i < words.size() ? words.get(i) : new Page());
        }
    }

    /** Ledger: date | entry | amount on ruled columns. */
    private void layoutLedgerRow(Messages.Entry e, JsonObject meta, int ink, int faded, Style hand, Style label) {
        int textX = 38, amountW = 32;
        List<FormattedCharSequence> lines = font.split(Component.literal(Objects.requireNonNullElse(e.text(), "")).withStyle(hand), w - textX - amountW - 2);
        if (y + lh > h) {
            newPage();
        }
        String day = new java.text.SimpleDateFormat("d MMM").format(new java.util.Date(e.createdAt()));
        text(Component.literal(day).withStyle(label).getVisualOrderText(), 0, y + 2, faded, true);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9][0-9,]*) Duckets").matcher(Objects.requireNonNullElse(e.text(), ""));
        if (m.find()) {
            String amt = ("duckets-out".equals(e.type()) ? "-" : "+") + m.group(1);
            FormattedCharSequence a = Component.literal(amt).withStyle(hand).getVisualOrderText();
            text(a, w - font.width(a), y, "duckets-out".equals(e.type()) ? 0xFF8C1E14 : 0xFF2F5A2A, false);
        }
        for (FormattedCharSequence l : lines) {
            if (y + lh > h) {
                newPage();
            }
            text(l, textX, y, ink, false);
            y += lh;
        }
    }

    /** A field note written beside a photo or sketch. */
    private void layoutNote(Messages.Entry e, JsonObject meta) {
        List<FormattedCharSequence> lines = font.split(styled(Objects.requireNonNullElse(e.text(), ""), eNote), (int) ((w - 10) / eNote.scale()));
        if (y + lh > h) {
            newPage();
        }
        int iy = y;
        page.ops.add((g, px, py) -> {
            if (art()) {
                g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/icon_leaf"), px, py + iy + 1, 0, 0, 7, 7, 9, 9, eNote.color());
            }
        });
        for (FormattedCharSequence l : lines) {
            if (y + lh > h) {
                newPage();
            }
            textScaled(l, 10, y, eNote.color(), eNote.scale());
            y += Math.round(lh * eNote.scale());
        }
        y += 4;
    }

    /** The box beside a photo of an NPC, waiting for the player's own description. */
    private void layoutNpcBox(Messages.Entry e, JsonObject meta, int faded) {
        String body = Objects.requireNonNullElse(e.text(), "");
        boolean empty = body.isBlank();
        String placeholder = Cfg.s(meta, "hint", "Describe them...");
        if (empty && meta.has("dialogue") && meta.get("dialogue").isJsonArray() && !meta.getAsJsonArray("dialogue").isEmpty()) {
            StringBuilder q = new StringBuilder();
            for (JsonElement d : meta.getAsJsonArray("dialogue")) {
                q.append(q.isEmpty() ? "" : "\n").append('"').append(d.getAsString()).append('"');
            }
            placeholder = q.toString();
        }
        List<FormattedCharSequence> lines = font.split(empty ? styled(placeholder, eNote) : styled(body, eText), w - 10);
        int boxH = Math.max(34, lines.size() * lh + 16);
        if (y + boxH > h) {
            newPage();
        }
        int by0 = y;
        String npc = Cfg.s(meta, "npc", "");
        page.ops.add((g, px, py) -> {
            int x0 = px + 1, y0 = py + by0, x1 = px + w - 1, y1 = py + by0 + boxH - 2;
            for (int i = x0; i < x1; i += 3) {
                g.fill(i, y0, i + 2, y0 + 1, 0x80402010);
                g.fill(i, y1 - 1, i + 2, y1, 0x80402010);
            }
            for (int j = y0; j < y1; j += 3) {
                g.fill(x0, j, x0 + 1, j + 2, 0x80402010);
                g.fill(x1 - 1, j, x1, j + 2, 0x80402010);
            }
            g.pose().pushMatrix();
            g.pose().translate(x0 + 4, y0 + 3);
            g.pose().scale(0.75f, 0.75f);
            g.drawString(font, Component.literal(npc).withStyle(labelStyle()), 0, 0, faded, false);
            g.pose().popMatrix();
        });
        int ty = by0 + 12;
        for (FormattedCharSequence l : lines) {
            text(l, 5, ty, empty ? (eNote.color() & 0x00FFFFFF) | 0x90000000 : eText.color(), false);
            ty += lh;
        }
        y = by0 + boxH + 2;
    }

    private JsonObject arrangementBody(Messages.Entry a) {
        try {
            return a.text() == null ? null : com.google.gson.JsonParser.parseString(a.text()).getAsJsonObject();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Lay one entry out on its own, at a given width, for placing by hand. */
    private Page renderBlock(Messages.Entry e, int width, String part) {
        Page savedPage = page;
        int savedY = y, savedW = w, savedH = h;
        String savedEngine = engine;
        engine = "flow";
        page = new Page();
        y = 0;
        w = Math.max(30, width);
        h = 4000;
        JsonObject meta = e.meta() == null ? new JsonObject() : e.meta();
        if ("date".equals(part)) {
            String d = dateText(e);
            for (FormattedCharSequence l : font.split(styled(d == null ? "" : d, eDate), w)) {
                text(l, 0, y, eDate.color(), false);
                y += lh;
            }
        } else if (Cfg.b(meta, "sealed", false) && (e.text() == null || e.text().isEmpty())) {
            layoutSealed(e, meta);
        } else if ("chapter".equals(e.type()) || "title-text".equals(e.type()) || "subtitle-text".equals(e.type())) {
            layoutHeading(e, meta);
        } else if ("achievement".equals(e.type())) {
            layoutAchievement(e, meta);
        } else if ("treasure-map".equals(e.type())) {
            layoutMap(e, meta);
        } else if ("photo-note".equals(e.type())) {
            layoutNote(e, meta);
        } else if ("npc-box".equals(e.type())) {
            layoutNpcBox(e, meta, eCap.color());
        } else if ("letter".equals(e.type())) {
            layoutLetter(e, meta, eText.color(), eCap.color(), styleOf(eText));
        } else if (Cfg.b(meta, "image", false)) {
            JsonObject m = meta.deepCopy();
            m.addProperty("fullPage", false);
            if (boxFrame != null) {
                m.addProperty("format", boxFrame);
                m.addProperty("frame", "polaroid".equals(boxFrame) ? "tape" : boxFrame);
            }
            layoutImage(e, m, eTitle.color(), eCap.color(), styleOf(eText));
        } else if (Cfg.s(meta, "title", null) != null) {
            layoutTitled(e, meta, Cfg.s(meta, "title", ""), eText.color(), eTitle.color(), eCap.color(), styleOf(eText), styleOf(eLabel));
        } else {
            layoutEntry(e, meta, eText.color(), eGm.color(), eCap.color(), styleOf(eText), styleOf(eLabel));
        }
        Page out = page;
        out.height = y;
        page = savedPage;
        y = savedY;
        w = savedW;
        h = savedH;
        engine = savedEngine;
        return out;
    }

    private String boxFrame, boxAlign;

    private static JournalStyle.Element boxElement(JsonObject b, JournalStyle.Element el) {
        return new JournalStyle.Element(Cfg.s(b, "font", el.font()), b.has("color") ? Cfg.color(b, "color", el.color()) : el.color(),
                el.scale(), el.italic(), Cfg.s(b, "align", el.align()));
    }

    /** A page the player arranged: every block where they put it, plus their margin notes. */
    /** One placed block of an arranged page, drawn at its own origin. */
    private record Placed(JsonObject b, List<Op> ops, int height, int width, Messages.Entry entry) {}

    private int boxLineH;

    private static com.pintland.log.client.custom.RichRender.Fx fxOf(JsonObject b) {
        java.util.Set<Integer> checked = new java.util.HashSet<>();
        Cfg.arr(b, "checked").forEach(c -> checked.add(c.getAsInt()));
        return new com.pintland.log.client.custom.RichRender.Fx(b.has("ls") ? b.get("ls").getAsFloat() : 0,
                b.has("outline") ? Cfg.color(b, "outline", 0xFF000000) : null, Cfg.b(b, "tshadow", false), Cfg.b(b, "jitter", false),
                Cfg.i(b, "arc", 0), Cfg.b(b, "dropcap", false), Cfg.s(b, "list", null), checked);
    }

    private static boolean floating(String kind) {
        return "note".equals(kind) || "sticker".equals(kind) || "asset".equals(kind);
    }

    private void layoutArranged(JsonObject am, Map<String, Messages.Entry> byId) {
        Page target = page;
        List<Placed> placed = new ArrayList<>();
        for (JsonElement el0 : Cfg.arr(am, "blocks")) {
            if (!el0.isJsonObject()) {
                continue;
            }
            JsonObject b = el0.getAsJsonObject();
            if (Cfg.b(b, "hidden", false)) {
                continue;
            }
            int bw2 = Cfg.i(b, "w", w);
            String kind = Cfg.s(b, "kind", "entry");
            var look = com.pintland.log.client.custom.Scrap.look(b);
            String backing = Cfg.s(b, "backing", null);
            if ("note".equals(kind)) {
                JournalStyle.Element el = new JournalStyle.Element(Cfg.s(b, "font", eNote.font()),
                        Cfg.color(b, "color", eNote.color()), 1f, false, Cfg.s(b, "align", "left"));
                var rt = b.has("rich") ? com.pintland.log.common.RichText.parse(Cfg.s(b, "rich", ""))
                        : com.pintland.log.common.RichText.of(Cfg.s(b, "text", ""));
                int padN = backing != null ? 5 : 0;
                var fx = fxOf(b);
                var lines = com.pintland.log.client.custom.RichRender.layout(font, rt, Math.max(20, bw2 - 2 * padN), styleOf(el), el.color(), 1f,
                        Cfg.i(b, "lh", 0) > 0 ? Cfg.i(b, "lh", 0) : lh, art(), fx);
                int arc = Cfg.i(b, "arc", 0);
                int hgt = Math.max(Cfg.i(b, "h", 0), Math.max(lh, com.pintland.log.client.custom.RichRender.height(lines)) + 2 * padN
                        + (arc != 0 ? Math.abs(arc) / 6 : 0));
                String al = el.align();
                Op op = (g, px, py) -> {
                    if (backing != null) {
                        g.pose().pushMatrix();
                        g.pose().translate(px, py);
                        com.pintland.log.client.custom.Scrap.get().draw(g, backing, bw2, hgt,
                                new com.pintland.log.client.custom.Scrap.Look(100, null, false, false, look.shadow(), null));
                        g.pose().popMatrix();
                    }
                    com.pintland.log.client.custom.RichRender.draw(g, font, lines, px + padN, py + padN + (arc < 0 ? Math.abs(arc) / 6 : 0),
                            bw2 - 2 * padN, al, fx);
                };
                placed.add(new Placed(b, List.of(op), hgt, bw2, null));
                continue;
            }
            if ("sticker".equals(kind)) {
                Identifier tex = Cfg.texture(Cfg.s(b, "ref", "pintland_log:gui/stickers/anchor"));
                boolean showArt = art();
                int col = Math.round(look.opacity() * 2.55f) << 24 | 0xFFFFFF;
                String real = com.pintland.log.client.custom.Scrap.get().stickerAsset(Cfg.s(b, "ref", ""));
                Op op = (g, px, py) -> {
                    if (real != null) {
                        g.pose().pushMatrix();
                        g.pose().translate(px, py);
                        com.pintland.log.client.custom.Scrap.get().draw(g, real, bw2, bw2, look);
                        g.pose().popMatrix();
                    } else if (showArt) {
                        g.blit(RenderPipelines.GUI_TEXTURED, tex, px, py, 0, 0, bw2, bw2, bw2, bw2, col);
                    }
                };
                placed.add(new Placed(b, List.of(op), bw2, bw2, null));
                continue;
            }
            if ("asset".equals(kind)) {
                String ref = Cfg.s(b, "ref", "");
                int hgt = Cfg.i(b, "h", 0) > 0 ? Cfg.i(b, "h", 0) : com.pintland.log.client.custom.Scrap.get().heightFor(ref, bw2);
                Op op = (g, px, py) -> {
                    g.pose().pushMatrix();
                    g.pose().translate(px, py);
                    com.pintland.log.client.custom.Scrap.get().draw(g, ref, bw2, hgt, look);
                    g.pose().popMatrix();
                };
                placed.add(new Placed(b, List.of(op), hgt, bw2, null));
                continue;
            }
            Messages.Entry e = byId.get(Cfg.s(b, "entry", ""));
            if (e == null) {
                continue;
            }
            // the box's own hand, ink, alignment and effects (set at the desk) over the journal style
            JournalStyle.Element savedText = eText, savedTitle = eTitle, savedDate = eDate;
            if (b.has("font") || b.has("color") || b.has("align")) {
                eText = boxElement(b, eText);
                eTitle = boxElement(b, eTitle);
                eDate = boxElement(b, eDate);
            }
            boxFrame = Cfg.s(b, "frame", null);
            boxAlign = Cfg.s(b, "align", null);
            boxFx = fxOf(b);
            boxLineH = Cfg.i(b, "lh", 0);
            int padE = backing != null ? 5 : 0;
            Page block = renderBlock(e, bw2 - 2 * padE, Cfg.s(b, "part", "entry"));
            eText = savedText;
            eTitle = savedTitle;
            eDate = savedDate;
            boxFrame = null;
            boxAlign = null;
            boxFx = null;
            boxLineH = 0;
            List<Op> ops = new ArrayList<>();
            int hgt = block.height + 2 * padE;
            if (backing != null) {
                ops.add((g, px, py) -> {
                    g.pose().pushMatrix();
                    g.pose().translate(px, py);
                    com.pintland.log.client.custom.Scrap.get().draw(g, backing, bw2, hgt, com.pintland.log.client.custom.Scrap.Look.PLAIN);
                    g.pose().popMatrix();
                });
            }
            for (Op op : block.ops) {
                ops.add((g, px, py) -> op.draw(g, px + padE, py + padE));
            }
            placed.add(new Placed(b, ops, hgt, bw2, e));
        }
        // Settle the writing with the real drawn heights: a box that came out taller here than at
        // the desk pushes the ones below it down. Scrapbook pieces float where they were put.
        List<Integer> flowing = new ArrayList<>();
        List<com.pintland.log.common.BoxLayout.Box> geo = new ArrayList<>();
        for (int i = 0; i < placed.size(); i++) {
            Placed p = placed.get(i);
            float sc = Cfg.i(p.b(), "scale", 100) / 100f;
            geo.add(new com.pintland.log.common.BoxLayout.Box(Cfg.i(p.b(), "x", 0), Cfg.i(p.b(), "y", 0),
                    Math.round(p.width() * sc), Math.round(p.height() * sc)));
            if (!floating(Cfg.s(p.b(), "kind", "entry"))) {
                flowing.add(i);
            }
        }
        List<com.pintland.log.common.BoxLayout.Box> fl = new ArrayList<>();
        flowing.forEach(i -> fl.add(geo.get(i)));
        com.pintland.log.common.BoxLayout.resolve(fl, -1, w, h, 2);
        for (int k = 0; k < flowing.size(); k++) {
            geo.set(flowing.get(k), fl.get(k));
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < placed.size(); i++) {
            order.add(i);
        }
        order.sort(java.util.Comparator.comparingInt(i -> Cfg.i(placed.get(i).b(), "z", 0)));
        String amId = Cfg.s(am, "_id", Cfg.s(am, "anchor", "page"));
        for (int i : order) {
            Placed p = placed.get(i);
            int bxp = geo.get(i).x, byp = geo.get(i).y;
            float rot = (float) Math.toRadians(Cfg.i(p.b(), "rot", 0)), sc = Cfg.i(p.b(), "scale", 100) / 100f;
            List<Op> ops = p.ops();
            boolean flap = Cfg.b(p.b(), "flap", false);
            String flapKey = amId + "#" + i;
            int pw = Math.round(p.width() * sc), ph = Math.round(p.height() * sc);
            target.ops.add((g, px, py) -> {
                boolean lifted = flap && liftedFlaps.contains(flapKey);
                g.pose().pushMatrix();
                g.pose().translate(px + bxp, py + byp);
                g.pose().rotate(rot);
                if (lifted) { // folded up out of the way: a sliver of its back shows at the top
                    g.pose().scale(sc, sc * 0.18f);
                    g.fill(0, 0, p.width(), p.height(), 0xD0E8DCC0);
                    g.fill(0, p.height() - 6, p.width(), p.height(), 0x60000000);
                } else {
                    g.pose().scale(sc, sc);
                    for (Op op : ops) {
                        op.draw(g, 0, 0);
                    }
                    if (flap) {
                        g.fill(0, 0, p.width(), 2, 0x40000000);
                    }
                }
                g.pose().popMatrix();
            });
            if (flap) {
                target.flaps.add(new Flap(bxp, byp, bxp + pw, byp + Math.max(8, ph), flapKey));
            }
            if (p.entry() != null) {
                target.hits.add(new Hit(p.entry(), byp, byp + ph, bxp, bxp + pw));
                target.oldest = Math.min(target.oldest, p.entry().createdAt());
            }
        }
        target.arrangement = am;
    }


    private void layoutTitled(Messages.Entry e, JsonObject meta, String pageTitle, int ink, int heading, int faded, Style hand, Style label) {
        int need = meta.has("item") ? Math.max(lh * 4, Cfg.b(meta, "pressed", false) ? 44 : lh * 3) : lh * 3;
        if (y > 0 && y + need > h) {
            newPage();
        }
        Style titleStyle = eTitle == null ? hand : styleOf(eTitle);
        for (FormattedCharSequence l : font.split(Component.literal(pageTitle).withStyle(titleStyle), w - 30)) {
            text(l, 0, y, heading, false);
            y += lh;
        }
        // Field guide plates: the creature, plant or relic, drawn large beside the name.
        if (meta.has("item")) {
            String itemId = meta.get("item").getAsString();
            boolean pressed = Cfg.b(meta, "pressed", false);
            long readyAt = meta.has("readyAt") ? meta.get("readyAt").getAsLong() : 0;
            boolean inPress = pressed && Cfg.b(meta, "pressing", false) && readyAt > System.currentTimeMillis();
            boolean plateMode = "plate".equals(engine);
            int iy = y - lh;
            if (pressed && !inPress) {
                // The real pressed specimen, from the flower's own texture: big on a plate page.
                int scaleP = plateMode ? 4 : 2;
                int pw = 24 * scaleP, ph = 20 * scaleP;
                int pxOff = plateMode ? (w - pw) / 2 : w - pw + 2;
                int pyOff = plateMode ? y + 2 : iy;
                page.ops.add((g, px, py) -> {
                    Identifier pt = PressedArt.texture(itemId);
                    if (pt != null) { // scale the 24x20 specimen up, pixel for pixel
                        g.pose().pushMatrix();
                        g.pose().translate(px + pxOff, py + pyOff);
                        g.pose().scale(scaleP, scaleP);
                        g.blit(RenderPipelines.GUI_TEXTURED, pt, 0, 0, 0, 0, 24, 20, 24, 20);
                        g.pose().popMatrix();
                    } else {
                        g.pose().pushMatrix();
                        g.pose().translate(px + pxOff, py + pyOff);
                        g.pose().scale(pw / 16f * 0.7f, pw / 16f * 0.7f);
                        g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId))), 0, 0);
                        g.pose().popMatrix();
                        g.fill(px + pxOff, py + pyOff, px + pxOff + pw, py + pyOff + ph, 0x6AC8A870);
                    }
                    g.fill(px + pxOff - 3, py + pyOff + 2, px + pxOff + 9, py + pyOff + 6, 0x90E8E0C8);
                    g.fill(px + pxOff + pw - 9, py + pyOff + ph - 6, px + pxOff + pw + 3, py + pyOff + ph - 2, 0x90E8E0C8);
                });
                if (plateMode) {
                    y += ph + 6;
                }
            } else {
                page.ops.add((g, px, py) -> {
                    g.pose().pushMatrix();
                    g.pose().translate(px + w - 20, py + iy);
                    g.pose().scale(1.5f, 1.5f);
                    g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId))), 0, 0);
                    g.pose().popMatrix();
                    if (inPress) { // between two boards of the press
                        g.fill(px + w - 24, py + iy - 2, px + w + 4, py + iy + 2, 0xFF7A5230);
                        g.fill(px + w - 24, py + iy + 24, px + w + 4, py + iy + 28, 0xFF7A5230);
                    }
                });
                if (inPress) {
                    long mins = Math.max(1, (readyAt - System.currentTimeMillis() + 59_999) / 60_000);
                    text(Component.literal("in the press, ready in " + mins + " min").withStyle(labelStyle()).getVisualOrderText(), 0, y, faded, true);
                    y += 9;
                }
            }
            if (meta.has("latin")) {
                text(Component.literal(meta.get("latin").getAsString()).withStyle(hand.withItalic(true)).getVisualOrderText(), 0, y, faded, false);
                y += lh;
            }
        }
        // Places get a passport stamp, slightly crooked, beside the name.
        if (meta.has("place") && effectOn("stamps")) {
            String name = pageTitle;
            int sy = y - lh;
            JsonObject ps = Cfg.obj(cfg(), "place-stamps." + Objects.requireNonNullElse(e.region(), ""));
            String shape = Cfg.s(ps, "shape", "round");
            int stampColor = Cfg.color(ps, "color", 0xFF8C1E14);
            String stampText = Cfg.s(ps, "text", name);
            page.ops.add((g, px, py) -> BookArt.drawStamp(g, font, px + w - 16, py + sy + 4, stampText, e.id().hashCode(), shape, stampColor, true));
        }
        y += 2;
        float bodyScale = eText == null ? 1f : eText.scale();
        int bodyStep = Math.max(6, Math.round(lh * bodyScale));
        if (com.pintland.log.common.RichText.isRich(e.text())) {
            richBody(e.text(), 0, w, hand, ink, bodyScale);
        } else {
            for (FormattedCharSequence l : font.split(Component.literal(Objects.requireNonNullElse(e.text(), "")).withStyle(hand), (int) (w / bodyScale))) {
                if (y + bodyStep > h) {
                    newPage();
                }
                textScaled(l, 0, y, ink, bodyScale);
                y += bodyStep;
            }
        }
        if (Cfg.b(meta, "fill", false)) {
            y = h;
        } else {
            y += 6;
        }
    }

    private void layoutEntry(Messages.Entry e, JsonObject meta, int ink, int gmInk, int faded, Style hand, Style label) {
        boolean icons = style().b("icons", true);
        int textX = icons || !"flow".equals(engine) ? textXBase : 0;
        JsonObject type = Cfg.obj(cfg(), "entry-types." + e.type());
        boolean gm = "gm".equals(Cfg.s(type, "style", ""));
        boolean quote = meta.has("who");
        JournalStyle.Element el = gm ? eGm : quote ? eQuote : eText;
        if (el != null) {
            hand = styleOf(el);
        }
        int color = el != null ? el.color() : gm ? gmInk : ink;
        float scale = el != null ? el.scale() : 1f;
        List<FormattedCharSequence> lines = font.split(Component.literal(com.pintland.log.common.RichText.plain(Objects.requireNonNullElse(e.text(), "")))
                .withStyle(hand), (int) ((w - textX) / scale));
        if (y + Math.min(Math.max(lines.size() * lh, 20), lh * 2) > h) {
            newPage();
        }
        String iconId = Cfg.s(meta, "icon", Cfg.s(type, "icon", "pintland_log:gui/icon_log"));
        Identifier icon = Cfg.texture(iconId);
        String iconItem = Cfg.s(meta, "item-icon", Cfg.s(type, "item", style().iconItem(iconId)));
        int iconColor = Cfg.color(type, "tint", ink);
        int iy = y;
        if (icons) {
            page.ops.add((g, px, py) -> {
                if (iconItem != null) { // a Minecraft item from the player's own game, at 9 px
                    g.pose().pushMatrix();
                    g.pose().translate(px, py + iy + 1);
                    g.pose().scale(0.5625f, 0.5625f);
                    g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(iconItem))), 0, 0);
                    g.pose().popMatrix();
                } else if (art()) {
                    g.blit(RenderPipelines.GUI_TEXTURED, icon, px, py + iy + 1, 0, 0, 9, 9, 9, 9, iconColor);
                } else {
                    g.fill(px + 2, py + iy + 3, px + 7, py + iy + 8, iconColor);
                }
            });
        }
        if (!meta.has("seed") && style().b("times", true) && textX >= 20) {
            String time = new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date(e.createdAt()));
            text(Component.literal(gm ? "GM " + time : time).withStyle(label).getVisualOrderText(), 0, y + 12, faded, true);
        }
        int entryTop = y;
        int step = Math.max(6, Math.round(lh * scale));
        if (com.pintland.log.common.RichText.isRich(e.text())) {
            richBody(e.text(), textX, w - textX, hand, color, scale);
            lines = List.of();
        }
        for (FormattedCharSequence l : lines) {
            if (y + step > h) {
                newPage();
            }
            textScaled(l, textX, y, color, scale);
            y += step;
        }
        // Quotes: who said it, and where.
        if (meta.has("who")) {
            String by = "said by " + meta.get("who").getAsString() + (meta.has("where") ? ", at " + meta.get("where").getAsString() : "");
            for (FormattedCharSequence l : font.split(Component.literal(by).withStyle(hand), w - textX)) {
                if (y + lh > h) {
                    newPage();
                }
                text(l, textX, y, faded, false);
                y += lh;
            }
        }
        if (meta.has("from") && (gm || "received-note".equals(e.type()))) {
            text(Component.literal("from " + meta.get("from").getAsString()).withStyle(label).getVisualOrderText(), textX, y, faded, true);
            y += 8;
        }
        if (e.conflict()) {
            text(Component.literal("two versions kept").withStyle(label).getVisualOrderText(), textX, y, faded, true);
            y += 8;
        }
        if ("trash".equals(tab)) {
            text(Component.literal("click to restore").withStyle(label).getVisualOrderText(), textX, y, faded, true);
            y += 8;
        }
        y = Math.max(y, entryTop + 20) + 4;
    }

    /** An envelope tucked between the pages: sealed until clicked. */
    private void layoutLetter(Messages.Entry e, JsonObject meta, int ink, int faded, Style hand) {
        boolean opened = Cfg.b(meta, "opened", false);
        String from = Cfg.s(meta, "from", "someone");
        if (y + 46 > h) {
            newPage();
        }
        int ey = y;
        int seal = Cfg.color(meta, "seal-color", 0xFF8C1E14);
        page.ops.add((g, px, py) -> {
            int x0 = px + 8, y0 = py + ey, x1 = px + w - 8, y1 = py + ey + 40;
            g.fill(x0, y0, x1, y1, 0xFFDCC79A);
            g.fill(x0, y0, x1, y0 + 1, 0xFF9C7A52);
            g.fill(x0, y1 - 1, x1, y1, 0xFF9C7A52);
            g.fill(x0, y0, x0 + 1, y1, 0xFF9C7A52);
            g.fill(x1 - 1, y0, x1, y1, 0xFF9C7A52);
            int cx = (x0 + x1) / 2;
            for (int i = 0; i < 18; i++) { // flap
                int fx0 = x0 + (cx - x0) * i / 18, fx1 = x1 - (x1 - cx) * i / 18;
                g.fill(fx0, y0 + i, fx0 + 1, y0 + i + 1, 0xFFB09870);
                g.fill(fx1 - 1, y0 + i, fx1, y0 + i + 1, 0xFFB09870);
            }
            if (!opened) {
                g.fill(cx - 5, y0 + 15, cx + 5, y0 + 25, seal);
                g.fill(cx - 3, y0 + 13, cx + 3, y0 + 27, seal);
                g.fill(cx - 2, y0 + 17, cx + 2, y0 + 23, (seal & 0x00FFFFFF) | 0xFF000000 | 0x202020);
            }
            g.drawString(font, Component.literal("from " + from).withStyle(handStyle()), x0 + 4, y1 - 11, faded, false);
        });
        y += 44;
        if (opened) {
            for (FormattedCharSequence l : font.split(Component.literal(Objects.requireNonNullElse(e.text(), "")).withStyle(hand), w)) {
                if (y + lh > h) {
                    newPage();
                }
                text(l, 0, y, ink, false);
                y += lh;
            }
        } else {
            text(Component.literal("click to break the seal").withStyle(labelStyle()).getVisualOrderText(), 8, y, faded, true);
            y += 10;
        }
        y += 4;
    }

    /** A sketch, snapshot or chart: an image fetched from the server and taped in. */
    private void layoutImage(Messages.Entry e, JsonObject meta, int heading, int faded, Style hand) {
        boolean full = Cfg.b(meta, "fullPage", false);
        int iw = Cfg.i(meta, "w", 256), ih = Cfg.i(meta, "h", 192);
        boolean album = "polaroid".equals(engine) || "scrapbook".equals(engine);
        int maxW = album ? w - 16 : w, maxH = full ? h - lh * 2 : album ? 80 : 96;
        String refId = meta.has("ref") ? meta.get("ref").getAsString() : e.id();
        int refRev = meta.has("ref") ? Cfg.i(meta, "refRev", 0) : e.rev();
        boolean instant = "instant".equals(Cfg.s(meta, "photoStyle", ""));
        float s = Math.min(maxW / (float) iw, maxH / (float) ih);
        int dw = Math.max(8, (int) (iw * s)), dh = Math.max(8, (int) (ih * s));
        if (y + dh + lh * 2 > h) {
            newPage();
        }
        String title = Cfg.s(meta, "title", "A sketch");
        text(Component.literal(title).withStyle(eTitle == null ? hand : styleOf(eTitle)).getVisualOrderText(), 0, y, heading, false);
        y += lh;
        int iy = y;
        int tiltMax = album ? Cfg.i(templateCfg, "tilt", 3) : 3;
        float tilt = Cfg.b(meta, "snapshot", false) || album ? ((Math.floorMod(e.id().hashCode(), 2 * tiltMax + 1)) - tiltMax) * 0.02f : 0f;
        String fmtFrame = Cfg.s(meta, "format", "");
        String frameKind = "polaroid".equals(fmtFrame) ? "tape" : "tape".equals(fmtFrame) || "corners".equals(fmtFrame) ? fmtFrame
                : Cfg.s(meta, "frame", style().frame());
        page.ops.add((g, px, py) -> {
            Identifier tex = ImageCache.get().texture(refId, refRev);
            int x0 = px + (w - dw) / 2, y0 = py + iy;
            g.pose().pushMatrix();
            g.pose().translate(x0 + dw / 2f, y0 + dh / 2f);
            g.pose().rotate(tilt);
            g.pose().translate(-dw / 2f, -dh / 2f);
            if (tex == null) {
                g.fill(0, 0, dw, dh, 0x30402010);
                g.drawString(font, "...", dw / 2 - 4, dh / 2 - 4, faded, false);
            } else {
                g.fill(1, 1, dw + 1, dh + 1, 0x40000000); // a soft shadow
                g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0, 0, dw, dh, dw, dh);
                if (instant) { // develops from milky grey the first time it's seen
                    long t = System.currentTimeMillis() - ImageCache.get().firstSeen(refId);
                    if (t < 5000) {
                        int a = (int) (230 * (1 - t / 5000.0));
                        g.fill(0, 0, dw, dh, (a << 24) | 0xE8E4DC);
                    }
                }
            }
            if (Cfg.b(meta, "tape", true)) {
                BookArt.drawFrame(g, frameKind, dw, dh, art());
            }
            g.pose().popMatrix();
        });
        y += dh + 4;
        if (meta.has("lore") && meta.get("lore").isJsonArray()) { // an artifact's own lore, as written on the item
            for (JsonElement lore : meta.getAsJsonArray("lore")) {
                for (FormattedCharSequence l : font.split(Component.literal(lore.getAsString()).withStyle(styleOf(eQuote).withItalic(true)), w - 6)) {
                    if (y + lh > h) {
                        newPage();
                    }
                    text(l, 6, y, eQuote.color(), false);
                    y += lh;
                }
            }
            y += 2;
        } else if (e.text() != null && !e.text().isBlank()) {
            for (FormattedCharSequence l : font.split(Component.literal(e.text()).withStyle(hand), w)) {
                if (y + lh > h) {
                    newPage();
                }
                text(l, 0, y, faded, false);
                y += lh;
            }
        }
        if (full) {
            y = h;
        } else {
            y += 4;
        }
    }

    /** Stickers, tape, stamps and drawn items players placed on their pages (the "decor" tab). */
    private void layoutDecor() {
        Messages.TabPage decor = LogClient.get().page("decor");
        if (decor == null || decor.items() == null) {
            return;
        }
        Map<String, Integer> pageOf = new HashMap<>();
        for (int i = 0; i < pages.size(); i++) {
            for (Hit hit : pages.get(i).hits) {
                pageOf.putIfAbsent(hit.entry().id(), i);
            }
        }
        for (Messages.Entry d : decor.items()) {
            JsonObject m = d.meta();
            if (m == null || !m.has("page")) {
                continue;
            }
            Integer idx = pageOf.get(m.get("page").getAsString());
            if (idx == null) {
                continue;
            }
            int dx = Cfg.i(m, "x", 10), dy = Cfg.i(m, "y", 10);
            float rot = (float) Math.toRadians(Cfg.i(m, "rot", 0));
            String kind = Cfg.s(m, "kind", "sticker");
            String ref = Cfg.s(m, "ref", "pintland_log:gui/icon_star");
            int tint = Cfg.color(m, "tint", 0xFFFFFFFF);
            int size = Cfg.i(m, "size", 16);
            pages.get(idx).ops.add((g, px, py) -> {
                g.pose().pushMatrix();
                g.pose().translate(px + dx, py + dy);
                g.pose().rotate(rot);
                switch (kind) {
                    case "item" -> {
                        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(ref)));
                        g.pose().scale(size / 16f, size / 16f);
                        g.renderItem(stack, -8, -8);
                    }
                    case "tape" -> g.fill(-size, -3, size, 3, 0x90E8E0C8);
                    case "stamp" -> drawStamp(g, 0, 0, Cfg.s(m, "label", ""), d.id().hashCode());
                    case "cosmetic" -> {
                        Identifier tex = ImageCache.get().cosmetic(ref);
                        if (tex != null) {
                            g.blit(RenderPipelines.GUI_TEXTURED, tex, -size / 2, -size / 2, 0, 0, size, size, size, size);
                            // every impression is a little different: patchy ink where the pad ran thin
                            int seed = d.id().hashCode();
                            for (int sy2 = -size / 2; sy2 < size / 2; sy2++) {
                                for (int sx2 = -size / 2; sx2 < size / 2; sx2++) {
                                    if (com.pintland.log.common.Looks.hash(sx2, sy2, seed) < 0.12f) {
                                        g.fill(sx2, sy2, sx2 + 1, sy2 + 1, 0x90E8D6AC);
                                    }
                                }
                            }
                        }
                    }
                    default -> {
                        if (art()) {
                            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture(ref), -size / 2, -size / 2, 0, 0, size, size, size, size, tint);
                        }
                    }
                }
                g.pose().popMatrix();
            });
        }
    }

    /** A round ink stamp with a name around the middle, rotated a little. */
    private void drawStamp(GuiGraphics g, int cx, int cy, String name, int seed) {
        int color = 0xB08C1E14;
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().rotate(((seed % 9) - 4) * 0.05f);
        int r = 12;
        for (int a = 0; a < 360; a += 6) {
            double rad = Math.toRadians(a);
            int x0 = (int) Math.round(Math.cos(rad) * r), y0 = (int) Math.round(Math.sin(rad) * r);
            g.fill(x0, y0, x0 + 1, y0 + 1, color);
            int x1 = (int) Math.round(Math.cos(rad) * (r - 2)), y1 = (int) Math.round(Math.sin(rad) * (r - 2));
            g.fill(x1, y1, x1 + 1, y1 + 1, color);
        }
        String shortName = name.length() > 9 ? name.substring(0, 9) : name;
        g.pose().scale(0.5f, 0.5f);
        g.drawString(font, shortName, -font.width(shortName) / 2, -4, color, false);
        g.pose().popMatrix();
    }

    /** Cosmetic overlays for entries written right after swimming, heavy damage, or a drink. */
    private void addFx(Page p, JsonObject meta, int atY) {
        if (!meta.has("fx") || !meta.get("fx").isJsonArray()) {
            return;
        }
        for (JsonElement fx : meta.getAsJsonArray("fx")) {
            String kind = fx.getAsString();
            String key = switch (kind) {
                case "water" -> "water-stain";
                case "blood" -> "blood-spots";
                case "ale" -> "ale-rings";
                default -> null;
            };
            if (key == null) {
                continue;
            }
            int seed = Math.abs(atY * 31 + kind.hashCode() + p.hashCode() % 7);
            Identifier overlay = Cfg.texture(stainVariant(key, kind, seed));
            int size = "water".equals(kind) ? 48 : "ale".equals(kind) ? 40 : 32;
            int ox = Math.abs((atY * 31 + kind.hashCode()) % Math.max(1, w - size));
            int oy = Math.max(0, Math.min(h - size, atY - 8)); // inside the page, top to bottom
            p.overlays.add((g, px, py) -> {
                if (effectOn(key) && art()) {
                    g.blit(RenderPipelines.GUI_TEXTURED, overlay, px + ox, py + oy, 0, 0, size, size, size, size);
                }
            });
            if ("ale".equals(kind) && seed % 2 == 0) { // a tipsy hand sometimes blots the ink too
                Identifier blot = Cfg.texture(stainVariant("nausea-smudge", "smudge", seed / 2));
                int bxo = Math.abs((ox + 47) % Math.max(1, w - 32)), byo = Math.max(0, Math.min(h - 32, oy + 14));
                p.overlays.add((g, px, py) -> {
                    if (effectOn("nausea-smudge") && art()) {
                        g.blit(RenderPipelines.GUI_TEXTURED, blot, px + bxo, py + byo, 0, 0, 32, 32, 32, 32, 0xC0FFFFFF);
                    }
                });
            }
        }
    }

    /** One of the stain's variants (effects.<key>.variants), the same one every time for this spot. */
    private String stainVariant(String key, String kind, int seed) {
        JsonArray vs = Cfg.arr(cfg(), "effects." + key + ".variants");
        if (vs.size() > 0) {
            return vs.get(Math.floorMod(seed, vs.size())).getAsString();
        }
        return Cfg.s(cfg(), "effects." + key + ".overlay", "pintland_log:effect/" + kind);
    }

    private String tabTitle(String id) {
        if ("search".equals(id)) {
            Messages.SearchResult r = LogClient.get().searchResult();
            return "Search: " + (r == null ? "" : r.query());
        }
        BookTabs.Tab bt = BookTabs.get(id);
        if (bt != null) {
            return bt.title();
        }
        return id.isEmpty() ? id : Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    // ---- drawing ---------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        nauseous = minecraft != null && minecraft.player != null && minecraft.player.hasEffect(MobEffects.NAUSEA);
        JsonObject c = cfg();
        int bw = Cfg.i(c, "book.width", 340), bh = Cfg.i(c, "book.height", 210);
        computeScale();
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);

        drawTabs(g, c, bw);
        st = JournalStyle.current();
        if (st.catalogTexture("covers", st.cover()) != null) {
            BookArt.drawBook(g, st, bx, by, bw, bh, art());
            int lx = Cfg.i(c, "book.left-page.x", 20), rx = Cfg.i(c, "book.right-page.x", 182), ty = Cfg.i(c, "book.left-page.y", 18);
            int lineH = Math.max(8, st.i("line-spacing", Cfg.i(c, "fonts.line-height", 12)));
            BookArt.drawPaper(g, st, tab, bx + 8, by + 6, bx + bw / 2 - 1, by + bh - 6, bx + lx, by + ty, lineH, art());
            BookArt.drawPaper(g, st, tab, bx + bw / 2 + 1, by + 6, bx + bw - 8, by + bh - 6, bx + rx, by + ty, lineH, art());
            g.fill(bx + bw / 2 - 1, by + 6, bx + bw / 2 + 1, by + bh - 6, 0x50402010);
        } else if (art()) {
            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture(Cfg.s(c, "book.spread-texture", "pintland_log:gui/spread")),
                    bx, by, 0, 0, bw, bh, bw, bh);
        } else {
            g.fill(bx, by, bx + bw, by + bh, LEATHER);
            g.fill(bx + 8, by + 6, bx + bw / 2 - 2, by + bh - 6, PARCHMENT);
            g.fill(bx + bw / 2 + 2, by + 6, bx + bw - 8, by + bh - 6, PARCHMENT);
            g.fill(bx + bw / 2 - 1, by + 6, bx + bw / 2 + 1, by + bh - 6, PARCHMENT_EDGE);
        }
        drawPage(g, c, "left-page", spread * 2);
        drawPage(g, c, "right-page", spread * 2 + 1);
        if (highlightId != null && System.currentTimeMillis() < highlightUntil) {
            int a = (int) (90 * (highlightUntil - System.currentTimeMillis()) / 3500.0);
            for (String which : new String[] {"left-page", "right-page"}) {
                int idx = spread * 2 + (which.startsWith("left") ? 0 : 1);
                if (idx < pages.size()) {
                    int px = bx + Cfg.i(c, "book." + which + ".x", which.startsWith("left") ? 20 : 182);
                    int py = by + Cfg.i(c, "book." + which + ".y", 18);
                    for (Hit hh : pages.get(idx).hits) {
                        if (hh.entry().id().equals(highlightId)) {
                            g.fill(px - 2, py + hh.y0() - 1, px + w + 2, py + hh.y1(), (a << 24) | 0xFFE060);
                        }
                    }
                }
            }
        }
        drawFlip(g, c, bw, bh);
        drawFooter(g, c, bw, bh);
        g.pose().popMatrix();
        super.render(g, mouseX, mouseY, delta); // the search box, unscaled
    }

    private void drawPage(GuiGraphics g, JsonObject c, String which, int index) {
        if (index >= pages.size()) {
            return;
        }
        int px = bx + Cfg.i(c, "book." + which + ".x", which.startsWith("left") ? 20 : 182);
        int py = by + Cfg.i(c, "book." + which + ".y", 18);
        Page p = pages.get(index);
        String ownPaper = p.arrangement == null ? null : Cfg.s(p.arrangement, "paper", null);
        if (ownPaper != null && com.pintland.log.client.custom.Scrap.get().texture(ownPaper) != null) {
            g.pose().pushMatrix();
            g.pose().translate(px, py);
            g.fill(-6, -6, w + 6, h + 4, 0xFFE8DCC0);
            com.pintland.log.client.custom.Scrap.get().draw(g, ownPaper, w, h, com.pintland.log.client.custom.Scrap.Look.PLAIN);
            g.pose().popMatrix();
        }
        // Aging: pages yellow a little over real weeks. Cosmetic only.
        if (effectOn("aging") && p.oldest != Long.MAX_VALUE) {
            long days = (System.currentTimeMillis() - p.oldest) / 86_400_000L;
            int alpha = (int) Math.min(48, days / 3);
            if (alpha > 0) {
                g.fill(px - 6, py - 6, px + w + 6, py + h + 4, (alpha << 24) | 0x8A6A2A);
            }
        }
        if (p.arrangement != null) {
            g.enableScissor(px - 6, py - 6, px + w + 6, py + h + 4); // a hand-made page never spills off the paper
        }
        for (Op op : p.ops) {
            op.draw(g, px, py);
        }
        if (p.arrangement != null) {
            g.disableScissor();
        }
        if (p.arrangement != null && (Cfg.i(p.arrangement, "aging", 0) > 0 || p.arrangement.has("doodles"))) {
            g.enableScissor(px - 6, py - 6, px + w + 6, py + h + 4);
            g.pose().pushMatrix();
            g.pose().translate(px, py);
            PageEditorScreen.drawAging(g, Cfg.i(p.arrangement, "aging", 0), index);
            PageEditorScreen.drawDoodlesJson(g, p.arrangement);
            g.pose().popMatrix();
            g.disableScissor();
        }
        // Stains, drops and rings stay on the paper, never on the cover or the desk.
        g.enableScissor(px - 6, py - 6, px + w + 6, py + h + 4);
        for (Op op : p.overlays) {
            op.draw(g, px, py);
        }
        g.disableScissor();
    }

    private void drawTabs(GuiGraphics g, JsonObject c, int bw) {
        tabHits.clear();
        int tw = Cfg.i(c, "book.tab-marker.width", 64), th = Cfg.i(c, "book.tab-marker.height", 17);
        int gap = Cfg.i(c, "book.tab-marker.gap", 2), top = Cfg.i(c, "book.tab-marker.top", 12);
        int poke = Cfg.i(c, "book.tab-marker.poke", 16), activePoke = Cfg.i(c, "book.tab-marker.active-poke", 58);
        Identifier tabTex = Cfg.texture(Cfg.s(c, "book.tab-marker.texture", "pintland_log:gui/tab"));
        int i = 0;
        boolean styled = JournalStyle.current().catalogTexture("covers", JournalStyle.current().cover()) != null;
        if (styled) {
            tabTex = Cfg.texture(JournalStyle.current().tabMarkerTexture());
        }
        for (BookTabs.Tab bt : BookTabs.visible()) {
            String id = bt.id();
            boolean on = id.equals(tab);
            int color = bt.color();
            if (!on) {
                color = 0xFF000000 | (((color >> 16 & 0xFF) * 4 / 5) << 16) | (((color >> 8 & 0xFF) * 4 / 5) << 8) | ((color & 0xFF) * 4 / 5);
            }
            int x = bx + bw - (tw - (on ? activePoke : poke)) - 2;
            int ty = by + top + i * (th + gap);
            if (art()) {
                g.blit(RenderPipelines.GUI_TEXTURED, tabTex, x, ty, 0, 0, tw, th, tw, th, color);
                String item = bt.iconItem() != null ? bt.iconItem() : JournalStyle.current().iconItem(bt.icon());
                if (item != null) {
                    g.pose().pushMatrix();
                    g.pose().translate(bx + bw, ty + 3);
                    g.pose().scale(0.6875f, 0.6875f);
                    g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(item))), 0, 0);
                    g.pose().popMatrix();
                } else {
                    g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture(bt.icon()), bx + bw + 1, ty + 4, 0, 0, 9, 9, 9, 9, 0xFFF2E6C8);
                }
            } else {
                g.fill(x, ty, x + tw, ty + th, color);
            }
            if (on) {
                g.drawString(font, Component.literal(bt.title()).withStyle(labelStyle()), bx + bw + 13, ty + 5, 0xFFF6ECD2, true);
            }
            tabHits.add(new TabHit(id, bx + bw - 2, ty, bx + bw - 2 + (on ? activePoke : poke), ty + th));
            i++;
        }
    }

    private record TabHit(String id, int x0, int y0, int x1, int y1) {
        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    private void drawFlip(GuiGraphics g, JsonObject c, int bw, int bh) {
        long ms = Cfg.i(c, "book.flip-ticks", 6) * 50L;
        long t = System.currentTimeMillis() - flipStart;
        if (flipStart == 0 || t >= ms) {
            return;
        }
        float k = (float) t / ms;
        float ease = 1 - (1 - k) * (1 - k);
        int pageW = bw / 2 - 10;
        int x = bx + bw / 2 + (int) ((1 - 2 * ease) * pageW);
        int left = Math.min(bx + bw / 2, x), right = Math.max(bx + bw / 2, x);
        if (right > left) {
            g.fill(left, by + 6, right, by + bh - 6, 0xE0E8D6AC);
            g.fill(x - 1, by + 6, x + 1, by + bh - 6, 0x60402010);
        }
    }

    private void drawFooter(GuiGraphics g, JsonObject c, int bw, int bh) {
        int fy = by + bh + 6;
        int light = 0xFFE6D6B4;
        int total = Math.max(1, (pages.size() + 1) / 2);
        Component mid = Component.literal((spread * 2 + 1) + "-" + (spread * 2 + 2) + " / " + (total * 2)).withStyle(labelStyle());
        int mw = font.width(mid);
        g.drawString(font, mid, (virtualWidth - mw) / 2, fy, light, true);
        int px = (virtualWidth - mw) / 2 - 16, nx = (virtualWidth + mw) / 2 + 10;
        prevArrow = new int[] {px - 4, fy - 3, px + 10, fy + 11};
        nextArrow = new int[] {nx - 4, fy - 3, nx + 10, fy + 11};
        g.drawString(font, Component.literal("<").withStyle(labelStyle()), px, fy, spread > 0 ? light : 0x80E6D6B4, true);
        g.drawString(font, Component.literal(">").withStyle(labelStyle()), nx, fy, spread + 1 < total ? light : 0x80E6D6B4, true);
        // jump to the first page (the tab's contents) or the last (the newest entries)
        Component first = Component.literal("<<").withStyle(labelStyle()), last = Component.literal(">>").withStyle(labelStyle());
        int fx = px - 6 - font.width(first), lx = nx + 14;
        firstArrow = new int[] {fx - 3, fy - 3, fx + font.width(first) + 3, fy + 11};
        lastArrow = new int[] {lx - 3, fy - 3, lx + font.width(last) + 3, fy + 11};
        g.drawString(font, first, fx, fy, spread > 0 ? light : 0x80E6D6B4, true);
        g.drawString(font, last, lx, fy, spread + 1 < total ? light : 0x80E6D6B4, true);

        // Settings (gear) bottom left; New page bottom right on writable tabs.
        settingsBtn = new int[] {bx, fy - 2, bx + 12, fy + 10};
        if (art()) {
            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/tool_settings"), bx + 1, fy - 1, 0, 0, 9, 9, 9, 9, light);
        } else {
            g.drawString(font, "*", bx + 2, fy, light, true);
        }
        newPageBtn = new int[4];
        arrangeBtn = new int[4];
        cameraBtn = new int[] {bx + 14, fy - 2, bx + 26, fy + 10};
        if (art()) {
            g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/tool_camera"), bx + 15, fy - 1, 0, 0, 9, 9, 9, 9, light);
        }
        if (!"search".equals(tab) && !"trash".equals(tab) && spread * 2 < pages.size()) {
            Component ar = Component.literal("Edit page").withStyle(labelStyle());
            arrangeBtn = new int[] {bx + 30, fy - 2, bx + 32 + font.width(ar), fy + 10};
            g.drawString(font, ar, bx + 30, fy, light, true);
        }
        if (!"search".equals(tab) && !readOnly()) {
            Component rb = Component.literal("Ribbon").withStyle(labelStyle());
            int rx = bx + 34 + font.width(Component.literal("Edit page").withStyle(labelStyle())) + 6;
            ribbonBtn = new int[] {rx, fy - 2, rx + font.width(rb) + 2, fy + 10};
            g.drawString(font, rb, rx, fy, light, true);
        }
        drawRibbons(g, bw, bh);
        drawChips(g);
        BookTabs.Tab here = BookTabs.get(tab);
        boolean customTab = here != null && here.custom();
        if (!"search".equals(tab) && !"trash".equals(tab) && !"fieldguide".equals(tab) && !readOnly() && !tab.isEmpty()) {
            Component np = Component.literal("crew".equals(tab) && LogClient.get().selectedCrew() == null ? "Crews..." : "+ New page").withStyle(labelStyle());
            int npw = font.width(np);
            newPageBtn = new int[] {bx + bw - npw - 2, fy - 2, bx + bw, fy + 10};
            g.drawString(font, np, bx + bw - npw, fy, light, true);
        }

        LogClient lc = LogClient.get();
        String status = null;
        if (notice != null && System.currentTimeMillis() < noticeUntil) {
            status = notice;
        } else if (lc.notice() != null) {
            status = lc.notice();
        } else if (!lc.connected()) {
            status = "Offline: showing your last synced log" + (lc.queued() > 0 ? ", " + lc.queued() + " change(s) saved here" : "");
        } else if (lc.rejected() > 0) {
            status = lc.rejected() + " change(s) refused by the server and kept safe here";
        } else if (lc.queued() > 0) {
            status = lc.queued() + " change(s) syncing...";
        }
        if (status != null) {
            g.drawString(font, Component.literal(status).withStyle(labelStyle()), bx, fy + 13, 0xFFE0C890, true);
        }
        if (lc.updateAvailable()) {
            g.drawString(font, Component.literal("Captain's Log update available").withStyle(labelStyle()), 6, 6, 0xFFE0C890, true);
        }
    }

    // ---- input -----------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true; // the search box
        }
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        double mx = event.x() / scale, my = event.y() / scale;
        for (TabHit hit : tabHits) {
            if (hit.contains(mx, my)) {
                showTab(hit.id());
                return true;
            }
        }
        if (inside(firstArrow, mx, my)) {
            turn(-100000);
            return true;
        }
        if (inside(lastArrow, mx, my)) {
            turn(100000);
            return true;
        }
        if (inside(prevArrow, mx, my)) {
            turn(-1);
            return true;
        }
        if (inside(nextArrow, mx, my)) {
            turn(1);
            return true;
        }
        if (inside(settingsBtn, mx, my)) {
            minecraft.setScreen(new SettingsScreen(tab));
            return true;
        }
        if (inside(cameraBtn, mx, my)) {
            minecraft.setScreen(null);
            ViewfinderScreen.open(tab);
            return true;
        }
        if (inside(arrangeBtn, mx, my) && !readOnly()) {
            minecraft.setScreen(new PageEditorScreen(tab, spread, arrangeSpread(), null));
            return true;
        }
        if (inside(ribbonBtn, mx, my)) {
            layRibbon();
            return true;
        }
        for (int[] r : ribbonHits) {
            if (mx >= r[0] && mx < r[2] && my >= r[1] && my < r[3]) {
                jumpToRibbon(r[4]);
                return true;
            }
        }
        if (clickContents(mx, my)) {
            return true;
        }
        if (inside(newPageBtn, mx, my)) {
            if ("crew".equals(tab) && LogClient.get().selectedCrew() == null) {
                minecraft.setScreen(new CrewScreen(tab));
                return true;
            }
            minecraft.setScreen(new JournalEditScreen(null, tab));
            return true;
        }
        for (int[] c : chipHits) {
            if (mx >= c[0] && mx < c[2] && my >= c[1] && my < c[3]) {
                cycleChip(c[4]);
                return true;
            }
        }
        if (clickFlap(mx, my)) {
            return true;
        }
        Messages.Entry hit = entryAt(mx, my);
        if (hit != null) {
            onEntryClicked(hit, event.button());
            return true;
        }
        return false;
    }

    // ---- development autopilot hooks (the dev test run only) ------------------------------------------

    /** Autopilot: turn to the first hand-made page that has its own paper. */
    public void autopilotShowScrapbookPage() {
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).arrangement != null && pages.get(i).arrangement.has("paper")) {
                spread = i / 2;
                return;
            }
        }
    }

    public void autopilotRibbon() {
        layRibbon();
    }

    public void autopilotJumpRibbon(int i) {
        jumpToRibbon(i);
    }

    public void autopilotSearch(String q, int kind) {
        lastQuery = q;
        chipKind = kind;
        runSearch();
        tab = "";
        showTab("search");
    }

    /** Click the first search result, as a player would. */
    public void autopilotOpenFirstResult() {
        for (Page pg : pages) {
            if (!pg.hits.isEmpty()) {
                onEntryClicked(pg.hits.get(0).entry(), 0);
                return;
            }
        }
    }

    /** Turn to the spread holding this entry and light it up. */
    public void autopilotShow(String id) {
        pendingJump = id;
        layoutPages();
    }

    // ---- search filters ------------------------------------------------------------------------------

    private static final String[] KINDS = {null, "pages", "photos", "sketches", "quotes", "artifacts", "letters"};
    private static final String[] KIND_NAMES = {"anything", "pages", "photos", "sketches", "quotes", "artifacts", "letters"};
    private static final long[] SPANS = {0, 7, 30, 365};
    private static final String[] SPAN_NAMES = {"any time", "last 7 days", "last 30 days", "last year"};
    private static String lastQuery = "";
    private static int chipTab, chipKind, chipSpan;
    private final List<int[]> chipHits = new ArrayList<>();

    private List<BookTabs.Tab> searchTabs() {
        return BookTabs.destinations();
    }

    private void runSearch() {
        List<BookTabs.Tab> tabs = searchTabs();
        String t = chipTab == 0 || chipTab > tabs.size() ? null : tabs.get(chipTab - 1).id();
        Long from = SPANS[chipSpan] == 0 ? null : System.currentTimeMillis() - SPANS[chipSpan] * 86_400_000L;
        LogClient.get().search(lastQuery, t, KINDS[chipKind], from, null);
        if (lastQuery != null && !lastQuery.isBlank()) {
            LogClient.get().scrapEvent("searches", lastQuery.toLowerCase(java.util.Locale.ROOT));
        }
    }

    private void cycleChip(int which) {
        switch (which) {
            case 0 -> chipTab = (chipTab + 1) % (searchTabs().size() + 1);
            case 1 -> chipKind = (chipKind + 1) % KINDS.length;
            default -> chipSpan = (chipSpan + 1) % SPANS.length;
        }
        com.pintland.log.client.custom.Sounds.click();
        if (!lastQuery.isEmpty()) {
            runSearch();
        }
    }

    /** Three chips under the search box while searching: which tab, what kind, how recent. */
    private void drawChips(GuiGraphics g) {
        chipHits.clear();
        if (!"search".equals(tab)) {
            return;
        }
        List<BookTabs.Tab> tabs = searchTabs();
        String tabName = chipTab == 0 || chipTab > tabs.size() ? "every tab" : tabs.get(chipTab - 1).title();
        String[] labels = {"In: " + tabName, "Kind: " + KIND_NAMES[chipKind], "When: " + SPAN_NAMES[chipSpan]};
        int total = 0;
        for (String l : labels) {
            total += font.width(l) + 12;
        }
        int x = bx + (Cfg.i(cfg(), "book.width", 340) - total) / 2, y = by - 4;
        for (int i = 0; i < labels.length; i++) {
            int cw = font.width(labels[i]) + 8;
            g.fill(x, y, x + cw, y + 11, 0xC0302014);
            g.drawString(font, labels[i], x + 4, y + 2, 0xFFE8D6AC, false);
            chipHits.add(new int[] {x, y, x + cw, y + 11, i});
            x += cw + 4;
        }
    }

    // ---- ribbons and contents ---------------------------------------------------------------------

    private static final int[] RIBBON_COLORS = {0xFFB02E26, 0xFF1F4F7A, 0xFF5E7C16};

    private com.google.gson.JsonArray ribbons() {
        JsonObject d = JournalStyle.current().doc();
        return d.has("ribbons") && d.get("ribbons").isJsonArray() ? d.getAsJsonArray("ribbons") : new com.google.gson.JsonArray();
    }

    /** Lay a ribbon on the open spread (up to three; the oldest moves when a fourth is laid). */
    private void layRibbon() {
        LogClient.get().scrapEvent("ribbons", tab + ":" + spread);
        JsonObject doc = JournalStyle.current().editable();
        com.google.gson.JsonArray rs = doc.has("ribbons") && doc.get("ribbons").isJsonArray() ? doc.getAsJsonArray("ribbons") : new com.google.gson.JsonArray();
        for (JsonElement r : rs) {
            JsonObject o = r.getAsJsonObject();
            if (tab.equals(Cfg.s(o, "tab", "")) && Cfg.i(o, "spread", -1) == spread) {
                notice("There's already a ribbon here. Right-click its tail to take it out.");
                return;
            }
        }
        if (rs.size() >= 3) {
            rs.remove(0);
        }
        JsonObject o = new JsonObject();
        o.addProperty("tab", tab);
        o.addProperty("spread", spread);
        int used = 0;
        for (JsonElement r : rs) {
            used |= 1 << Math.max(0, Cfg.i(r.getAsJsonObject(), "color", 0));
        }
        int color = (used & 1) == 0 ? 0 : (used & 2) == 0 ? 1 : 2;
        o.addProperty("color", color);
        rs.add(o);
        doc.add("ribbons", rs);
        JournalStyle.save(doc);
        com.pintland.log.client.custom.Sounds.rustle();
        notice("Ribbon laid. Click its tail at the top of the book to come back here.");
    }

    private void drawRibbons(GuiGraphics g, int bw, int bh) {
        ribbonHits.clear();
        com.google.gson.JsonArray rs = ribbons();
        for (int i = 0; i < rs.size(); i++) {
            JsonObject o = rs.get(i).getAsJsonObject();
            int c = RIBBON_COLORS[Math.max(0, Math.min(2, Cfg.i(o, "color", i)))];
            // tails hang out over the top edge of the book, right of the search box
            int x = bx + bw - 70 + i * 14, y0 = by + 4;
            String ribbonTex = Cfg.s(cfg(), "book.ribbon-texture", null);
            if (art() && ribbonTex != null) { // a real ribbon, tinted with this ribbon's colour
                g.blit(RenderPipelines.GUI_TEXTURED, Cfg.texture(ribbonTex), x - 1, y0 - 18, 0, 0, 7, 52, 7, 52,
                        0xFF000000 | ((c & 0xFFFFFF) | 0x404040));
            } else {
                g.fill(x, y0 - 14, x + 6, y0, c);
                g.fill(x, y0 - 17, x + 3, y0 - 14, c);
                g.fill(x + 3, y0 - 16, x + 6, y0 - 14, c);
                g.fill(x + 5, y0 - 14, x + 6, y0, (c & 0x00FFFFFF) | 0x60000000);
            }
            ribbonHits.add(new int[] {x - 2, y0 - 18, x + 8, y0, i});
        }
    }

    private void jumpToRibbon(int i) {
        com.google.gson.JsonArray rs = ribbons();
        if (i >= rs.size()) {
            return;
        }
        JsonObject o = rs.get(i).getAsJsonObject();
        String t = Cfg.s(o, "tab", "log");
        int sp = Cfg.i(o, "spread", 0);
        if (!t.equals(tab)) {
            showTab(t);
        }
        spread = sp;
        flip();
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            double mx = event.x() / scale, my = event.y() / scale;
            for (int[] r : ribbonHits) {
                if (mx >= r[0] && mx < r[2] && my >= r[1] && my < r[3]) {
                    JsonObject doc = JournalStyle.current().editable();
                    if (doc.has("ribbons") && doc.get("ribbons").isJsonArray() && r[4] < doc.getAsJsonArray("ribbons").size()) {
                        doc.getAsJsonArray("ribbons").remove(r[4]);
                        JournalStyle.save(doc);
                        notice("Ribbon taken out.");
                    }
                    return true;
                }
            }
        }
        return super.mouseReleased(event);
    }

    /** A click on a contents line turns to that chapter or Field Guide part. */
    private boolean clickContents(double mx, double my) {
        JsonObject c = cfg();
        for (String which : new String[] {"left-page", "right-page"}) {
            int idx = spread * 2 + (which.startsWith("left") ? 0 : 1);
            if (idx >= pages.size()) {
                continue;
            }
            int px = bx + Cfg.i(c, "book." + which + ".x", which.startsWith("left") ? 20 : 182);
            int py = by + Cfg.i(c, "book." + which + ".y", 18);
            for (Jump j : pages.get(idx).jumps) {
                if (mx >= px && mx < px + w && my - py >= j.y0() && my - py < j.y1() && j.target()[0] >= 0) {
                    spread = j.target()[0] / 2;
                    flip();
                    return true;
                }
            }
        }
        return false;
    }

    /** What Arrange mode needs: the entries on the current spread and any arrangement already there. */
    public record SpreadContents(List<Messages.Entry> left, List<Messages.Entry> right, JsonObject leftArrangement, JsonObject rightArrangement,
                                 boolean leftIsOpener) {}

    public SpreadContents arrangeContents() {
        return arrangeSpread();
    }

    private SpreadContents arrangeSpread() {
        List<Messages.Entry> l = new ArrayList<>(), r = new ArrayList<>();
        JsonObject la = null, ra = null;
        int li = spread * 2, ri = spread * 2 + 1;
        if (li < pages.size()) {
            pages.get(li).hits.forEach(hh -> {
                if (!l.contains(hh.entry())) {
                    l.add(hh.entry());
                }
            });
            la = pages.get(li).arrangement;
        }
        if (ri < pages.size()) {
            pages.get(ri).hits.forEach(hh -> {
                if (!r.contains(hh.entry())) {
                    r.add(hh.entry());
                }
            });
            ra = pages.get(ri).arrangement;
        }
        boolean opener = spread == 0 && !"search".equals(tab) && !"trash".equals(tab) && !readOnly() && l.isEmpty();
        return new SpreadContents(l, r, la, ra, opener);
    }

    /** Lift a flap on a hand-made page (or let it fall back). */
    private boolean clickFlap(double mx, double my) {
        JsonObject c = cfg();
        for (String which : new String[] {"left-page", "right-page"}) {
            int idx = spread * 2 + (which.startsWith("left") ? 0 : 1);
            if (idx >= pages.size()) {
                continue;
            }
            int px = bx + Cfg.i(c, "book." + which + ".x", which.startsWith("left") ? 20 : 182);
            int py = by + Cfg.i(c, "book." + which + ".y", 18);
            for (Flap f : pages.get(idx).flaps) {
                boolean lifted = liftedFlaps.contains(f.key());
                int y1 = lifted ? f.y0() + Math.max(6, (f.y1() - f.y0()) / 5) : f.y1();
                if (mx >= px + f.x0() && mx < px + f.x1() && my >= py + f.y0() && my < py + y1) {
                    if (!liftedFlaps.remove(f.key())) {
                        liftedFlaps.add(f.key());
                    }
                    com.pintland.log.client.custom.Sounds.rustle();
                    return true;
                }
            }
        }
        return false;
    }

    private Messages.Entry entryAt(double mx, double my) {
        JsonObject c = cfg();
        for (String which : new String[] {"left-page", "right-page"}) {
            int idx = spread * 2 + (which.startsWith("left") ? 0 : 1);
            if (idx >= pages.size()) {
                continue;
            }
            int px = bx + Cfg.i(c, "book." + which + ".x", which.startsWith("left") ? 20 : 182);
            int py = by + Cfg.i(c, "book." + which + ".y", 18);
            if (mx < px || mx > px + w || my < py || my > py + h) {
                continue;
            }
            for (Hit hit : pages.get(idx).hits) {
                if (my - py >= hit.y0() && my - py < hit.y1() && mx - px >= hit.x0() && mx - px < hit.x1()) {
                    return hit.entry();
                }
            }
        }
        return null;
    }

    private void onEntryClicked(Messages.Entry e, int button) {
        try {
            if (e.hidden() || "trash".equals(tab)) {
                LogClient.get().restore(e.id());
                notice("Restored from the Trash.");
                return;
            }
            if ("letter".equals(e.type())) {
                LogClient.get().openLetter(e.id());
                play("minecraft:item.book.page_turn");
                return;
            }
            if (readOnly()) {
                return; // a lectern's pages: read only
            }
            if ("search".equals(tab)) { // jump to the result in its own tab, lit up for a moment
                pendingJump = e.id();
                tab = "";
                showTab(e.tab());
                return;
            }
            if (Cfg.b(e.meta() == null ? new JsonObject() : e.meta(), "sealed", false) && (e.text() == null || e.text().isEmpty())) {
                notice("Sealed until its day. Not even you can peek.");
                return;
            }
            minecraft.setScreen(new PageEditorScreen(tab, spread, arrangeSpread(), e.id()));
        } catch (IOException ex) {
            notice("Could not save locally: " + ex.getMessage());
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY != 0) {
            turn(scrollY < 0 ? 1 : -1);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (searchBox != null && searchBox.isFocused()) {
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                String q = searchBox.getValue().strip();
                if (q.length() >= 2) {
                    lastQuery = q;
                    runSearch();
                    tab = "";
                    showTab("search");
                }
                return true;
            }
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setValue("");
                setFocused(null);
                return true;
            }
            return super.keyPressed(event);
        }
        if (PintlandLogClient.openKey.matches(event)) {
            onClose();
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_HOME || event.key() == GLFW.GLFW_KEY_END) {
            turn(event.key() == GLFW.GLFW_KEY_HOME ? -100000 : 100000);
            return true;
        }
        if (com.pintland.log.client.Keys.matches(com.pintland.log.client.Keys.nextPage, event) || event.key() == GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(1);
            return true;
        }
        if (com.pintland.log.client.Keys.matches(com.pintland.log.client.Keys.prevPage, event) || event.key() == GLFW.GLFW_KEY_PAGE_UP) {
            turn(-1);
            return true;
        }
        return super.keyPressed(event);
    }

    /** Drop a picture file on the book to add it. */
    @Override
    public void onFilesDrop(List<java.nio.file.Path> files) {
        if (!files.isEmpty()) {
            String err = PhotoScreen.fromFile(files.get(0), "search".equals(tab) || "trash".equals(tab) ? "photos" : tab);
            if (err != null) {
                notice(err);
            }
        }
    }

    private static boolean inside(int[] r, double x, double y) {
        return x >= r[0] && x < r[2] && y >= r[1] && y < r[3];
    }

    private void turn(int dir) {
        int total = Math.max(1, (pages.size() + 1) / 2);
        int next = Math.max(0, Math.min(total - 1, spread + dir));
        if (next != spread) {
            spread = next;
            flip();
        }
    }

    private void flip() {
        flipStart = System.currentTimeMillis();
        play(Cfg.s(cfg(), "book.page-sound", "minecraft:item.book.page_turn"));
    }

    private void play(String soundId) {
        if (minecraft == null) {
            return;
        }
        try {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                    SoundEvent.createVariableRangeEvent(Identifier.parse(soundId)), 1.0f));
        } catch (RuntimeException e) {
            LogClient.LOG.debug("Bad sound id {}", soundId);
        }
    }
}
