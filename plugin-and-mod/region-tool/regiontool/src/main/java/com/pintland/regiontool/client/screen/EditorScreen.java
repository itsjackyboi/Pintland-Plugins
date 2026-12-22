package com.pintland.regiontool.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.pintland.regiontool.client.ArenaForm;
import com.pintland.regiontool.client.Keys;
import com.pintland.regiontool.client.SelectionTool;
import com.pintland.regiontool.client.ToolClient;
import com.pintland.regiontool.client.render.RegionColours;
import com.pintland.regiontool.client.render.ToolHud;
import com.pintland.regiontool.common.arena.ArenaRules;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.Ray;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

/**
 * The region editor: docked panels on both sides of the world view, a menu bar and a status bar.
 * The mouse is free while it is open: point at the world to use the tool, hold the right button and
 * drag to look around, and fly with the usual movement keys.
 *
 * <p>The editor has its own interface size (View menu), independent of Minecraft's GUI scale: it is
 * drawn inside a scaled pose, so the layout works in "virtual" pixels ({@link #vw} by {@link #vh}).
 * Each side panel scrolls with the mouse wheel. Every button is registered as a hotspot while it is
 * drawn, and clicks are matched against the hotspots from the last frame.
 */
public final class EditorScreen extends Screen {

    // ---- look -----------------------------------------------------------------------------------
    static final int MENU_H = 13, STATUS_H = 13, ROW = 11, PAD = 4;
    static final int C_PANEL = 0xFF141619, C_EDGE = 0xFF2B3139, C_MENU = 0xFF0D0E11, C_VIOLET = 0xFFC79BFF, C_BUTTON_OFF = 0xFF1E242C, C_FIELD = 0xFF0B0D10, C_TEXT = 0xFFE8ECF2, C_DIM = 0xFF96A3B3, C_GREEN = 0xFF7CFF8A,
            C_RED = 0xFFFF6B6B, C_YELLOW = 0xFFFFD54F, C_ORANGE = 0xFFFFA94D, C_BLUEGREY = 0xFF9FB4CC, C_ROW_HOVER = 0xFF1F2A38,
            C_DISABLED_TEXT = 0xFF5C6673;

    /** Blue while drawing real regions, violet for play areas: see {@link #palette}. */
    private static int C_HEADER, C_HEADER_HOVER, C_BUTTON, C_BUTTON_HOVER, C_BUTTON_ON, C_ON_EDGE, C_ROW_ON;

    private static void palette(boolean arenas) {
        C_HEADER = arenas ? 0xFF4B2F78 : 0xFF27466F;
        C_HEADER_HOVER = arenas ? 0xFF5E3C94 : 0xFF30578A;
        C_BUTTON = arenas ? 0xFF4A3275 : 0xFF294A77;
        C_BUTTON_HOVER = arenas ? 0xFF6A48A6 : 0xFF3565A3;
        C_BUTTON_ON = arenas ? 0xFF8F62DB : 0xFF4A86D6;
        C_ON_EDGE = arenas ? 0xFFE2CFFF : 0xFFBFE0FF;
        C_ROW_ON = arenas ? 0xFF3A2A58 : 0xFF223A58;
    }

    static {
        palette(false);
    }

    /** Panel state that lasts while the game runs. */
    private static final Set<String> collapsed = new HashSet<>();
    private static boolean hidePanels;
    private static boolean help;
    /** The editor's own interface size, like a GUI scale: 1 small, 2 normal, 3 and 4 big. */
    private static int uiSize = 2;
    private static int leftScroll, rightScroll;

    /** The autopilot puts the cursor here (real GUI coordinates) instead of using the real mouse. */
    static double[] cursorOverride;

    private record Hot(String id, int x0, int y0, int x1, int y1, Runnable action, String tip, boolean visible) {
        boolean contains(double x, double y) {
            return visible && x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    private record MenuItem(String label, String shortcut, Runnable action, boolean on) {}

    private final SelectionTool tool = SelectionTool.get();
    private List<Hot> hots = new ArrayList<>();
    private List<Hot> building = new ArrayList<>();
    private String openMenu;
    private int menuX;
    private EditBox idBox, priorityBox, topBox, bottomBox, nameBox, townBox;
    /** Which play area the name and town fields were last filled in for. */
    private int formFor = -1;
    /** The play area whose Delete was pressed, waiting for a yes. */
    private String deleting;
    private boolean townList;
    private static boolean regionList;
    private boolean looking;
    private double lookMoved;
    private boolean suppressPriority;
    /** The region the id field was last filled in for. */
    private String idFor;

    /** Virtual size and scale: virtual pixels times {@link #ui} gives GUI pixels. */
    private double ui = 1;
    private int vw, vh, lw, rw;
    /** Where drawing is allowed right now (the scrolled panel's visible strip). */
    private int clipTop, clipBottom;

    public EditorScreen() {
        super(Component.literal("Region Editor"));
    }

    // ---- set up ---------------------------------------------------------------------------------

    @Override
    protected void init() {
        layout();
        idBox = new EditBox(font, 0, 0, 100, 12, Component.literal("Region id"));
        idBox.setBordered(false);
        idBox.setMaxLength(64);
        idBox.setFilter(s -> s.matches("[A-Za-z0-9_,'\\-+/]*"));
        idBox.setHint(Component.literal("region id"));
        idBox.setTextColor(C_TEXT);
        idFor = tool.editingId();
        if (idFor != null) idBox.setValue(idFor);
        addWidget(idBox);

        priorityBox = new EditBox(font, 0, 0, 40, 12, Component.literal("Priority"));
        priorityBox.setBordered(false);
        priorityBox.setMaxLength(6);
        priorityBox.setFilter(s -> s.matches("-?[0-9]*"));
        priorityBox.setTextColor(C_TEXT);
        priorityBox.setValue(Integer.toString(tool.myPriority()));
        priorityBox.setResponder(s -> {
            Integer p = priority();
            if (p != null && !suppressPriority) tool.previewPriority(p);
        });
        addWidget(priorityBox);
        topBox = heightBox("Top");
        bottomBox = heightBox("Bottom");
        nameBox = wordBox("Name", "e.g. The Harbour", tool::arenaName);
        townBox = wordBox("Town", "none", tool::arenaTown);
        formFor = -1;
        setFocused(null);
    }

    private EditBox wordBox(String name, String hint, java.util.function.Consumer<String> typed) {
        EditBox b = new EditBox(font, 0, 0, 100, 12, Component.literal(name));
        b.setBordered(false);
        b.setMaxLength(ArenaRules.MAX_NAME);
        b.setHint(Component.literal(hint));
        b.setTextColor(C_TEXT);
        // only what is typed counts: filling the field in for another play area is not an edit
        b.setResponder(v -> {
            if (b.isFocused() && tool.arenaMode() && tool.form().key() == formFor) typed.accept(v);
        });
        addWidget(b);
        return b;
    }

    /** Keeps the name and town fields showing the play area that is on screen. */
    private void syncForm() {
        if (!tool.arenaMode()) return;
        ArenaForm f = tool.form();
        if (f.key() != formFor) {
            formFor = -1;
            nameBox.setValue(f.name());
            townBox.setValue(f.town());
            formFor = f.key();
            deleting = null;
            townList = false;
        }
        if (!nameBox.isFocused() && !nameBox.getValue().equals(f.name())) nameBox.setValue(f.name());
        if (!townBox.isFocused() && !townBox.getValue().equals(f.town())) townBox.setValue(f.town());
    }

    private EditBox heightBox(String name) {
        EditBox b = new EditBox(font, 0, 0, 40, 12, Component.literal(name));
        b.setBordered(false);
        b.setMaxLength(6);
        b.setFilter(v -> v.matches("-?[0-9]*"));
        b.setTextColor(C_TEXT);
        addWidget(b);
        return b;
    }

    /** A typed height counts once you press Enter or click anywhere else, not while you are still typing it. */
    @Override
    public void setFocused(GuiEventListener next) {
        GuiEventListener was = getFocused();
        super.setFocused(next);
        if (was == next || was == null || was != topBox && was != bottomBox) return;
        try {
            tool.setHeight(was == topBox, Integer.parseInt(((EditBox) was).getValue()));
        } catch (NumberFormatException e) {
            // left empty: the field goes back to the real height
        }
    }

    private void layout() {
        int gs = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        ui = (double) uiSize / gs;
        vw = (int) Math.round(width / ui);
        vh = (int) Math.round(height / ui);
        lw = Math.max(122, Math.min(156, (int) (vw * 0.16)));
        rw = Math.max(166, Math.min(210, (int) (vw * 0.22)));
    }

    /** The editor's scale relative to Minecraft's GUI, for drawing things (like region labels) at the same size. */
    public static double uiScale() {
        int gs = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        return Minecraft.getInstance().screen instanceof EditorScreen ? (double) uiSize / gs : 1;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        // no blur and no dimming: the world is the canvas
    }

    @Override
    public void removed() {
        KeyMapping.releaseAll(); // nothing stays held when the editor closes
        tool.setEditorLeft(false);
        ToolHud.setPointer(null);
        cursorOverride = null;
    }

    // ---- where the cursor points ------------------------------------------------------------------

    /** The cursor in real GUI coordinates. */
    double[] cursor() {
        if (cursorOverride != null) return cursorOverride;
        Minecraft mc = Minecraft.getInstance();
        var w = mc.getWindow();
        return new double[] {mc.mouseHandler.xpos() * width / Math.max(1, w.getScreenWidth()),
                mc.mouseHandler.ypos() * height / Math.max(1, w.getScreenHeight())};
    }

    /** Whether a point in virtual coordinates is over the world rather than a panel. */
    private boolean inViewport(double x, double y) {
        if (help || openMenu != null || overSwitch(x, y)) return false;
        int x0 = hidePanels ? 0 : lw, x1 = hidePanels ? vw : vw - rw;
        return x >= x0 && x < x1 && y >= MENU_H && y < vh - STATUS_H;
    }

    /** The ray from the camera through the cursor, or null while the cursor is over a panel. */
    public Ray cursorRay() {
        layout();
        double[] c = cursor();
        ToolHud.setPointer(c);
        if (!inViewport(c[0] / ui, c[1] / ui)) return null;
        return ToolHud.rayThrough(c[0], c[1], width, height); // the projection works in real GUI pixels
    }

    // ---- drawing --------------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        layout();
        double[] c = cursor();
        int mx = (int) (c[0] / ui), my = (int) (c[1] / ui);
        building = new ArrayList<>();
        // loading another region (or undoing that) changes the name in the field with it, so Redefine can't hit the wrong town
        if (!java.util.Objects.equals(idFor, tool.editingId())) {
            idFor = tool.editingId();
            idBox.setValue(idFor == null ? "" : idFor);
        }
        idBox.visible = false;
        priorityBox.visible = false;
        topBox.visible = false;
        bottomBox.visible = false;
        nameBox.visible = false;
        townBox.visible = false;
        palette(tool.arenaMode());
        syncForm();

        g.pose().pushMatrix();
        g.pose().scale((float) ui, (float) ui);
        if (!hidePanels) {
            leftPanel(g, mx, my);
            rightPanel(g, mx, my);
        }
        if (tool.arenaMode()) { // a violet frame round the world, so there is no mistaking the mode
            int fx0 = hidePanels ? 0 : lw, fx1 = hidePanels ? vw : vw - rw;
            for (int i = 0; i < 2; i++) g.renderOutline(fx0 + i, MENU_H + i, fx1 - fx0 - 2 * i, vh - STATUS_H - MENU_H - 2 * i, i == 0 ? 0xFF8F62DB : 0x808F62DB);
        }
        modeSwitch(g, mx, my);
        messages(g);
        statusBar(g);
        menuBar(g, mx, my);
        if (idBox.visible) idBox.render(g, mx, my, delta);
        for (EditBox b : List.of(priorityBox, topBox, bottomBox, nameBox, townBox)) if (b.visible) b.render(g, mx, my, delta);
        g.nextStratum();
        if (openMenu != null) dropdown(g, mx, my);
        if (help) helpPanel(g);
        hots = building;
        Hot under = hotAt(mx, my);
        if (under != null && under.tip() != null && openMenu == null && !help) tooltip(g, mx, my, under.tip());
        g.pose().popMatrix();
    }

    private Hot hotAt(double x, double y) {
        for (int i = hots.size() - 1; i >= 0; i--) {
            if (hots.get(i).contains(x, y)) return hots.get(i); // later ones are drawn on top
        }
        return null;
    }

    /** Registers a hotspot. One that is scrolled out of view can't be clicked, but the autopilot can still find it by id. */
    private void hot(String id, int x0, int y0, int x1, int y1, Runnable action, String tip) {
        building.add(new Hot(id, x0, y0, x1, y1, action, tip, y0 >= clipTop && y1 <= clipBottom));
    }

    private boolean shown(int y, int h) {
        return y >= clipTop && y + h <= clipBottom;
    }

    private void noClip() {
        clipTop = 0;
        clipBottom = vh;
    }

    // ---- the Regions / Play areas switch ------------------------------------------------------------

    private static final int SWITCH_W = 172, SWITCH_H = 17;

    private int switchX() {
        return ((hidePanels ? 0 : lw) + (hidePanels ? vw : vw - rw) - SWITCH_W) / 2;
    }

    private boolean overSwitch(double x, double y) {
        return ToolClient.get().arenas() && x >= switchX() - 2 && x < switchX() + SWITCH_W + 2 && y >= MENU_H && y < MENU_H + 6 + SWITCH_H;
    }

    /** Two big tabs over the world. Not there at all when the server has no play areas, or you may not change them. */
    private void modeSwitch(GuiGraphics g, int mx, int my) {
        if (!ToolClient.get().arenas()) return;
        int x = switchX(), y = MENU_H + 5, half = SWITCH_W / 2;
        g.fill(x - 2, y - 2, x + SWITCH_W + 2, y + SWITCH_H + 2, 0xE00D0E11);
        for (int i = 0; i < 2; i++) {
            boolean arenas = i == 1, on = tool.arenaMode() == arenas;
            int x0 = x + i * half, x1 = x0 + half;
            boolean hover = mx >= x0 && mx < x1 && my >= y && my < y + SWITCH_H;
            g.fill(x0, y, x1, y + SWITCH_H, on ? arenas ? 0xFF8F62DB : 0xFF4A86D6 : hover ? 0xFF343B46 : 0xFF1B1F26);
            if (on) g.renderOutline(x0, y, half, SWITCH_H, arenas ? 0xFFE2CFFF : 0xFFBFE0FF);
            g.drawCenteredString(font, arenas ? "Play areas" : "Regions", (x0 + x1) / 2, y + 5, on ? 0xFFFFFFFF : C_DIM);
            hot(arenas ? "mode:arenas" : "mode:regions", x0, y, x1, y + SWITCH_H, () -> tool.setArenaMode(arenas),
                    arenas ? "Play areas (" + key(Keys.ARENAS) + ")\nDraw where minigames are played. The real regions are never touched. Your region drawing is kept."
                            : "Regions (" + key(Keys.ARENAS) + ")\nDraw the real, protected regions. Your play area drawing is kept.");
        }
    }

    // ---- left: tools and tool options ---------------------------------------------------------------

    private void leftPanel(GuiGraphics g, int mx, int my) {
        int x0 = 0, x1 = lw;
        g.fill(x0, MENU_H, x1, vh - STATUS_H, C_PANEL);
        g.fill(x1 - 1, MENU_H, x1, vh - STATUS_H, C_EDGE);
        clipTop = MENU_H;
        clipBottom = vh - STATUS_H;
        int top = MENU_H - leftScroll, y = top;

        y = header(g, "tools", "Tools", x0, y, x1 - 1, mx, my);
        if (!collapsed.contains("tools")) {
            int size = 22, gap = 3, cols = Math.max(4, (x1 - 1 - PAD * 2 + gap) / (size + gap));
            int[] icons = {Icons.POLYGON, Icons.BOX, Icons.MOVE, Icons.PICK, Icons.UNDO, Icons.REDO, Icons.SEND, Icons.LOAD,
                    Icons.DEFINE, Icons.REGIONS, Icons.REMOVE_CORNER, Icons.CLEAR, Icons.SNAP, Icons.CROSSHAIR, Icons.CLOSE, Icons.HIGHLIGHT, Icons.HEIGHT};
            int[] buttons = tool.arenaMode() ? new int[] {0, 1, 16, 2, 3, 4, 5, 10, 11, 9, 15, 13, 14}
                    : new int[] {0, 1, 16, 2, 3, 4, 5, 10, 6, 7, 8, 11, 9, 15, 12, 13, 14}; // the order they are shown in
            int by = y + PAD;
            for (int i = 0; i < buttons.length; i++) {
                int x = PAD + (i % cols) * (size + gap), yy = by + (i / cols) * (size + gap);
                toolButton(g, icons[buttons[i]], buttons[i], x, yy, size, mx, my);
            }
            y = by + ((buttons.length + cols - 1) / cols) * (size + gap) + 2;
        }

        y = header(g, "options", "Tool Options", x0, y, x1 - 1, mx, my);
        if (!collapsed.contains("options")) {
            y += 3;
            String name = switch (tool.tool()) {
                case POLYGON -> "Polygon";
                case BOX -> "Box";
                case MOVE -> "Move";
                case HEIGHT -> "Height";
                case PICK -> tool.arenaMode() ? "Pick a play area" : "Pick a region";
            };
            if (shown(y, 9)) g.drawString(font, name, PAD + 2, y, C_TEXT, false);
            y += ROW + 1;
            String how = switch (tool.tool()) {
                case POLYGON -> "Click blocks to place corners. Click the first corner, or right-click, to close it. "
                        + "Drag a white knob to move a corner. Click any border line to add one. Drag or scroll a wall to push it.";
                case BOX -> "Click a block and drag to another. Drag or scroll a face to move just that face. Click any border line "
                        + "to add a corner there, which makes it a polygon.";
                case HEIGHT -> "Drag the blue handles to set the top and the orange ones to set the bottom, or scroll on one (Ctrl for 10). "
                        + "Choose All corners or One corner on the right, or type exact heights there.";
                case MOVE -> "Drag the shape to move it over the ground. Grab its top or bottom to move it up or down. Arrow keys nudge.";
                case PICK -> tool.arenaMode() ? "Click a play area's corner or its name to load it. Change it, then press Save on the right."
                        : "Click a region's corner or its name to load it. Change it, then Redefine it on the right.";
            };
            y = wrapped(g, how, PAD + 2, y, x1 - PAD * 2 - 3, C_DIM) + 4;
            boolean arena = tool.arenaMode();
            y = checkbox(g, "overlay", arena ? "Show real regions" : "Show regions", tool.overlay(), PAD + 2, y, x1 - 1, mx, my, tool::toggleOverlay,
                    arena ? "Show the real regions faintly, as a guide. Click a name to copy that region. (" + key(Keys.OVERLAY) + ")" : "Outline the WorldGuard regions near you, with their names. (" + key(Keys.OVERLAY) + ")");
            y = checkbox(g, "highlight", "Highlight all", tool.highlightAll(), PAD + 2, y, x1 - 1, mx, my, tool::toggleHighlightAll,
                    "Every " + (arena ? "play area" : "region") + " nearby at once, each in its own colour. (" + key(Keys.HIGHLIGHT) + ")");
            y = checkbox(g, "xray", "X-ray lines", tool.seeThrough(), PAD + 2, y, x1 - 1, mx, my, tool::toggleSeeThrough,
                    "Draw a faint copy of the shape on top of everything, so it never hides behind a hill.");
            if (!arena) y = checkbox(g, "snap", "Snapping", tool.snapping(), PAD + 2, y, x1 - 1, mx, my, tool::toggleSnapping,
                    "Corners and walls stop one block clear of neighbouring regions. Switch it off to draw under or over a neighbour on purpose.");
            if (tool.tool() == SelectionTool.Tool.POLYGON) {
                y = wrapped(g, "New polygons run from y " + tool.nextBottom() + " to " + tool.nextTop() + ". Change that under Heights.", PAD + 2, y + 2, x1 - PAD * 2 - 3, C_DIM);
            }
            y += 4;
        }
        leftScroll = clampScroll(leftScroll, y - top);
        scrollBar(g, x1 - 3, leftScroll, y - top);
        noClip();
    }

    private void toolButton(GuiGraphics g, int icon, int which, int x, int y, int size, int mx, int my) {
        SelectionTool.Tool t = tool.tool();
        boolean selected = switch (which) {
            case 0 -> t == SelectionTool.Tool.POLYGON;
            case 1 -> t == SelectionTool.Tool.BOX;
            case 2 -> t == SelectionTool.Tool.MOVE;
            case 3 -> t == SelectionTool.Tool.PICK;
            case 16 -> t == SelectionTool.Tool.HEIGHT;
            case 9 -> tool.overlay();
            case 15 -> tool.highlightAll();
            default -> false;
        };
        boolean enabled = switch (which) {
            case 4 -> tool.canUndo();
            case 5 -> tool.canRedo();
            case 6, 8 -> tool.shape() != null && tool.draft() == null;
            case 7 -> tool.worldEditSelection() != null;
            case 10 -> tool.draft() != null || (tool.shape() != null && tool.shape().isPolygon());
            case 11 -> tool.shape() != null || tool.draft() != null || !tool.others().isEmpty();
            default -> true;
        };
        String tip = switch (which) {
            case 0 -> "Polygon (" + key(Keys.MODE) + ")\nTrace an outline, corner by corner. Best for towns.";
            case 1 -> "Box (" + key(Keys.MODE) + ")\nDrag from one block to another.";
            case 2 -> "Move (or hold " + key(Keys.MOVE) + ")\nDrag the whole shape.";
            case 3 -> tool.arenaMode() ? "Pick a play area\nClick one to load it for editing." : "Pick a region\nClick an existing region to load it for editing.";
            case 4 -> "Undo (Ctrl+" + key(Keys.UNDO) + ")";
            case 5 -> "Redo (Ctrl+" + key(Keys.REDO) + ")";
            case 6 -> "Send to WorldEdit (" + key(Keys.SEND) + ")\nMake this your WorldEdit selection.";
            case 7 -> "Load from WorldEdit\nBring your WorldEdit selection into the tool.";
            case 8 -> "Define a region (" + key(Keys.DEFINE) + ")\nType its id in the Region panel on the right.";
            case 9 -> (tool.arenaMode() ? "Show the real regions, as a guide (" : "Show regions (") + key(Keys.OVERLAY) + ")";
            case 10 -> "Remove corner (" + key(Keys.DELETE) + ")\nThe one you point at, or the last one while drawing.";
            case 11 -> tool.arenaMode() ? "New play area\nPut this one away and start another. Undo brings it back." : "Clear the selection\nUndo brings it back.";
            case 12 -> "Snap to neighbours: " + (tool.snapping() ? "on" : "off") + "\nCorners and walls stop one block clear of neighbouring regions. "
                    + "Switch it off to draw under or over a neighbour on purpose.";
            case 13 -> "Crosshair mode\nHide the editor and aim with the crosshair. " + key(Keys.TOGGLE) + " brings it back.";
            case 16 -> "Height\nSet the top and bottom: of the whole shape, or of each corner for sloping floors and ceilings.";
            case 15 -> tool.arenaMode() ? "Highlight all play areas (" + key(Keys.HIGHLIGHT) + ")\nEach in its own colour. The Play areas nearby list on the right is the colour key."
                    : "Highlight all regions (" + key(Keys.HIGHLIGHT) + ")\nShow every region nearby at once, each in its own colour. "
                    + "The Regions nearby list on the right is the colour key.";
            default -> "Close (Esc or " + key(Keys.TOGGLE) + ")\nClose the editor and turn the tool off.";
        };
        if (shown(y, size)) {
            boolean hover = mx >= x && mx < x + size && my >= y && my < y + size;
            int bg = selected ? C_BUTTON_ON : !enabled ? C_BUTTON_OFF : hover ? C_BUTTON_HOVER : C_BUTTON;
            if (which == 12) bg = tool.snapping() ? 0xFF1E5A36 : C_BUTTON_OFF;
            g.fill(x, y, x + size, y + size, bg);
            g.fill(x, y, x + size, y + 1, selected ? 0xFF8FC2FF : 0x30FFFFFF); // a light top edge
            if (selected) g.renderOutline(x, y, size, size, C_ON_EDGE);
            int pad = (size - 16) / 2;
            Icons.draw(g, icon, x + pad, y + pad, 16);
            if (!enabled) g.fill(x, y, x + size, y + size, 0x99141619);
        }
        Runnable action = switch (which) {
            case 0 -> () -> tool.setTool(SelectionTool.Tool.POLYGON);
            case 1 -> () -> tool.setTool(SelectionTool.Tool.BOX);
            case 2 -> () -> tool.setTool(SelectionTool.Tool.MOVE);
            case 3 -> () -> tool.setTool(SelectionTool.Tool.PICK);
            case 4 -> tool::undo;
            case 5 -> tool::redo;
            case 6 -> tool::send;
            case 7 -> tool::loadFromWorldEdit;
            case 8 -> this::focusDefine;
            case 9 -> tool::toggleOverlay;
            case 10 -> tool::removeCorner;
            case 11 -> tool::clear;
            case 12 -> tool::toggleSnapping;
            case 13 -> tool::crosshairMode;
            case 14 -> tool::turnOff;
            case 15 -> tool::toggleHighlightAll;
            case 16 -> () -> tool.setTool(SelectionTool.Tool.HEIGHT);
            default -> () -> { };
        };
        hot("tool" + which, x, y, x + size, y + size, enabled ? action : () -> { }, tip);
    }

    // ---- right: selection, region, regions nearby, history -----------------------------------------

    private void rightPanel(GuiGraphics g, int mx, int my) {
        int x0 = vw - rw, x1 = vw;
        int tx = x0 + PAD + 2, tw = rw - PAD * 2 - 5;
        g.fill(x0, MENU_H, x1, vh - STATUS_H, C_PANEL);
        g.fill(x0, MENU_H, x0 + 1, vh - STATUS_H, C_EDGE);
        clipTop = MENU_H;
        clipBottom = vh - STATUS_H;
        int top = MENU_H - rightScroll, y = top;

        boolean arena = tool.arenaMode();
        if (arena) {
            y = arenaSection(g, x0, y, x1, tx, tw, mx, my);
            y = arenaList(g, x0, y, x1, tx, tw, mx, my);
            y = copySection(g, x0, y, x1, tx, tw, mx, my);
        }

        // Selection
        if (!arena) y = header(g, "selection", "Selection", x0 + 1, y, x1, mx, my);
        if (!arena && !collapsed.contains("selection")) {
            y += 3;
            Shape s = tool.shape();
            if (tool.draft() != null) {
                y = row(g, "Drawing", tool.draft().size() + " corner" + (tool.draft().size() == 1 ? "" : "s"), tx, y, tw, C_ORANGE);
                y = wrapped(g, "Click the first corner, or right-click, to close it.", tx, y, tw, C_DIM);
            } else if (s == null) {
                y = wrapped(g, tool.others().isEmpty() ? "Nothing selected. Pick Polygon or Box on the left, then click in the world."
                        : "Draw the new part in the world, or pick another part below.", tx, y, tw, C_DIM);
            } else {
                y = row(g, "Type", s.isPolygon() ? "Polygon, " + s.points().size() + " corners" : "Box", tx, y, tw, C_TEXT);
                y = row(g, "Size", s.width() + " x " + s.height() + " x " + s.depth(), tx, y, tw, C_TEXT);
                y = row(g, "Blocks", String.format("%,d", PolygonMath.columns(s)) + " per layer", tx, y, tw, C_TEXT);
                if (s.isCuboid()) {
                    y = row(g, "From", s.minX() + ", " + s.minY() + ", " + s.minZ(), tx, y, tw, C_DIM);
                    y = row(g, "To", s.maxX() + ", " + s.maxY() + ", " + s.maxZ(), tx, y, tw, C_DIM);
                } else {
                    y = row(g, "Height", "y " + s.minY() + " to " + s.maxY() + (s.isUneven() ? ", uneven" : ""), tx, y, tw, C_DIM);
                    if (PolygonMath.edgesCross(s.points())) y = wrapped(g, "Some edges cross. WorldGuard may not cover what you expect.", tx, y, tw, C_YELLOW);
                }
                List<Messages.Clash> clashes = tool.clashes();
                if (clashes.isEmpty()) {
                    y = dotLine(g, C_GREEN, "No overlap with neighbours", tx, y, tw);
                } else {
                    StringBuilder sb = new StringBuilder("Shares blocks with ");
                    for (int i = 0; i < clashes.size() && i < 2; i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(clashes.get(i).regionId()).append(" (").append(clashes.get(i).columns()).append(")");
                    }
                    if (clashes.size() > 2) sb.append(" +").append(clashes.size() - 2);
                    y = wrapped(g, sb.toString(), tx, y, tw, C_RED);
                }
                y = dotLine(g, tool.synced() ? C_GREEN : C_DIM, tool.synced() ? "In your WorldEdit selection"
                        : tool.shaped() ? "Press Define to save it" : "Not sent to WorldEdit yet", tx, y, tw);
                int skipped = tool.chunkMisses().size();
                if (skipped > 0) {
                    y = wrapped(g, skipped + (skipped == 1 ? " block (orange) sits" : " blocks (orange) sit")
                            + " on a chunk line WorldGuard skips, so " + (skipped == 1 ? "it wouldn't" : "they wouldn't") + " be protected.", tx, y + 1, tw, C_ORANGE);
                    textButton(g, "fixchunks", "Fix: move the edge one block in", tx, y + 1, tw, true, mx, my, tool::fixChunkLines,
                            "WorldGuard 7 leaves a polygon off a chunk's region list when its edge lies exactly on that chunk's first row "
                                    + "(x or z a multiple of 16). This pulls those corners back one block. Undo brings them back.");
                    y += 17;
                }
            }
            y += 2;
            int bw = (tw - 4) / 3;
            boolean has = s != null && tool.draft() == null;
            textButton(g, "send", "Send", tx, y, bw, has, mx, my, tool::send, "Make this your WorldEdit selection (" + key(Keys.SEND) + ").");
            textButton(g, "loadwe", "Load", tx + bw + 2, y, bw, tool.worldEditSelection() != null, mx, my, tool::loadFromWorldEdit,
                    "Bring your WorldEdit selection into the tool.");
            textButton(g, "clear", "Clear", tx + (bw + 2) * 2, y, bw, s != null || tool.draft() != null || !tool.others().isEmpty(), mx, my, tool::clear, "Clear the selection.");
            y += 18;
        }

        // Heights: typed, for the whole shape or one corner
        y = header(g, "heights", tool.shape() == null ? "Heights for the next polygon" : "Heights", x0 + 1, y, x1, mx, my);
        if (!collapsed.contains("heights")) {
            y += 3;
            Shape s = tool.shape();
            int bw = (tw - 2) / 2;
            if (s != null) {
                toggleButton(g, "allcorners", "All corners", tx, y, bw, tool.allCorners(), mx, my, () -> tool.setAllCorners(true),
                        "Change the whole top or bottom at once.");
                toggleButton(g, "onecorner", "One corner", tx + bw + 2, y, bw, !tool.allCorners(), mx, my, () -> {
                    tool.setAllCorners(false);
                    if (tool.tool() != SelectionTool.Tool.HEIGHT) tool.setTool(SelectionTool.Tool.HEIGHT);
                }, "Give each corner its own height: click a corner, then set it. The floor and ceiling slope between corners.");
                y += 17;
                if (!tool.allCorners()) {
                    y = tool.corner() < 0 ? wrapped(g, "Click a corner in the world.", tx, y, tw, C_YELLOW)
                            : wrapped(g, "Corner " + (tool.corner() + 1) + " of " + s.toPolygon().points().size(), tx, y, tw, C_YELLOW);
                    y += 1;
                }
            }
            y = heightRow(g, "Top", topBox, true, tx, y, tw, mx, my);
            y = heightRow(g, "Bottom", bottomBox, false, tx, y, tw, mx, my);
            boolean uneven = s != null && s.isUneven();
            textButton(g, "fullheight", "Full height", tx, y, uneven ? bw : tw, true, mx, my, tool::fullHeight,
                    "From the bottom of the world (y " + tool.drawMinY() + ") to the top (y " + tool.drawMaxY() + ").");
            if (uneven) {
                textButton(g, "level", "Make level", tx + bw + 2, y, bw, true, mx, my, tool::level, "Flat again, from the lowest bottom to the highest top.");
            }
            y += 18;
        }

        // Parts: one town made of several outlines
        List<Shape> parts = tool.parts();
        y = header(g, "parts", "Parts" + (parts.size() > 1 ? " (" + parts.size() + ")" : ""), x0 + 1, y, x1, mx, my);
        if (!collapsed.contains("parts")) {
            y += 3;
            if (parts.size() < 2 && tool.others().isEmpty()) {
                y = wrapped(g, arena ? "A play area can be several shapes together, like a street and the cellar under it."
                        : "A town can be several shapes in one region, like its streets and a different-shaped underground.", tx, y, tw, C_DIM) + 2;
            }
            for (int i = 0; i < parts.size() && !tool.others().isEmpty(); i++) {
                boolean on = tool.shape() != null && i == tool.part();
                Shape part = parts.get(i);
                if (shown(y, ROW)) {
                    boolean hover = tool.hoverPart() == i || mx >= tx && mx < tx + tw && my >= y && my < y + ROW;
                    if (on || hover) g.fill(tx - 3, y, tx + tw, y + ROW, on ? C_ROW_ON : C_ROW_HOVER);
                    g.drawString(font, "Part " + (i + 1), tx, y + 2, on ? C_YELLOW : C_TEXT, false);
                    String h = "y " + part.minY() + " to " + part.maxY();
                    g.drawString(font, h, tx + tw - font.width(h) - 2, y + 2, C_DIM, false);
                }
                int at = i;
                hot("part:" + i, tx - 3, y, tx + tw, y + ROW, () -> tool.selectPart(at), on ? null : "Edit this part (or click one of its corners in the world).");
                y += ROW + 1;
            }
            int bw = (tw - 2) / 2;
            textButton(g, "addpart", "Add a part", tx, y + 1, bw, tool.shape() != null && tool.draft() == null, mx, my, tool::addPart,
                    "Draw another outline for the same " + (arena ? "play area" : "town") + ", with its own heights. Parts may overlap each other.");
            textButton(g, "delpart", tool.shape() == null && !tool.others().isEmpty() ? "Cancel" : "Remove part", tx + bw + 2, y + 1, bw,
                    !tool.others().isEmpty(), mx, my, tool::deletePart, "Take the part being edited out of the " + (arena ? "play area." : "town."));
            y += 19;
        }

        // Region: id, priority, define
        if (!arena) y = header(g, "region", "Region", x0 + 1, y, x1, mx, my);
        if (!arena && !collapsed.contains("region")) {
            y += 3;
            if (shown(y, 12)) g.drawString(font, "Id", tx, y + 2, C_DIM, false);
            field(g, idBox, tx + 42, y, tw - 42);
            y += 15;
            if (shown(y, 12)) g.drawString(font, "Priority", tx, y + 2, C_DIM, false);
            field(g, priorityBox, tx + 42, y, 34);
            if (priority() != null && !priorityBox.isFocused() && priority() != tool.myPriority()) syncPriority();
            if (shown(y, 12)) g.drawString(font, "higher wins", tx + 82, y + 2, C_DIM, false);
            y += 16;
            String id = idBox.getValue().trim();
            boolean ready = !id.isEmpty() && tool.shape() != null && tool.draft() == null;
            boolean exists = exists(id);
            int bw = (tw - 2) / 2;
            textButton(g, "define", "Define", tx, y, bw, ready && !exists, mx, my, () -> define(false),
                    exists ? "A region called " + id + " already exists. Use Redefine to change its shape." : "Make a new region from this shape.");
            textButton(g, "redefine", "Redefine", tx + bw + 2, y, bw, ready, mx, my, () -> define(true),
                    "Give an existing region this shape.");
            y += 17;
            if (tool.shape() != null && tool.draft() == null) {
                List<Messages.Clash> clashes = tool.clashes();
                if (clashes.isEmpty()) {
                    y = wrapped(g, "Fine at priority " + tool.myPriority() + ": no shared blocks with regions of the same priority.", tx, y, tw, C_DIM);
                } else {
                    // the two towns would both own these blocks: ask, right here, who keeps them
                    for (int i = 0; i < clashes.size() && i < 4; i++) {
                        Messages.Clash c = clashes.get(i);
                        y = wrapped(g, "Runs into " + c.regionId() + " (" + c.columns() + (c.columns() == 1 ? " column" : " columns") + ", y " + c.minY()
                                + " to " + c.maxY() + "). Who keeps the shared blocks?", tx, y, tw, C_RED) + 1;
                        textButton(g, "mine:" + c.regionId(), id.isEmpty() ? "This town" : id, tx, y, bw, ToolClient.get().towns(), mx, my,
                                () -> tool.settle(c.regionId(), true), c.regionId() + " makes room: it is carved exactly around this town when you save.");
                        textButton(g, "theirs:" + c.regionId(), c.regionId(), tx + bw + 2, y, bw, ToolClient.get().towns(), mx, my,
                                () -> tool.settle(c.regionId(), false), "This town makes room: it is carved exactly around " + c.regionId() + ", which doesn't change.");
                        y += 17;
                    }
                    y = wrapped(g, "Or move the red parts, or pick a different priority to nest one inside the other.", tx, y, tw, C_DIM) + 1;
                }
                y = sharedRows(g, tx, y, tw, mx, my);
            }
            Messages.Result r = ToolClient.get().lastResult();
            if (r != null && System.currentTimeMillis() - ToolClient.get().lastResultAt() < 30_000) {
                int col = "ok".equals(r.status()) ? C_GREEN : "overlap".equals(r.status()) ? C_RED : C_YELLOW;
                y = wrapped(g, r.message(), tx, y + 2, tw, col);
            }
            y += 4;
        }

        // Regions nearby
        List<Messages.Region> regions = ToolClient.get().regions();
        if (!arena) y = header(g, "regions", "Regions nearby (" + regions.size() + ")", x0 + 1, y, x1, mx, my);
        if (!arena && !collapsed.contains("regions")) {
            y += 2;
            if (regions.isEmpty()) y = wrapped(g, "No regions within " + ToolClient.REGION_RADIUS + " blocks.", tx, y + 1, tw, C_DIM);
            for (Messages.Region reg : regions) {
                regionRow(g, reg, x0 + 2, y, x1 - 4, mx, my);
                y += ROW + 1;
            }
            y += 3;
        }

        if (arena) y = deletedSection(g, x0, y, x1, tx, tw, mx, my);

        // History
        y = header(g, "history", "History", x0 + 1, y, x1, mx, my);
        if (!collapsed.contains("history")) {
            int bw = (tw - 2) / 2;
            textButton(g, "undo", "Undo", tx, y + 3, bw, tool.canUndo(), mx, my, tool::undo, "Undo (Ctrl+" + key(Keys.UNDO) + ")");
            textButton(g, "redo", "Redo", tx + bw + 2, y + 3, bw, tool.canRedo(), mx, my, tool::redo, "Redo (Ctrl+" + key(Keys.REDO) + ")");
            y += 22;
        }
        rightScroll = clampScroll(rightScroll, y - top);
        scrollBar(g, x1 - 3, rightScroll, y - top);
        noClip();
    }

    // ---- right, in Play areas mode ------------------------------------------------------------------

    /** Everything about the play area on screen: name, town, games, on or off, size, Save. */
    private int arenaSection(GuiGraphics g, int x0, int y, int x1, int tx, int tw, int mx, int my) {
        ArenaForm f = tool.form();
        String id = tool.arenaId(), picked = tool.pickedRegion();
        boolean drawn = !tool.parts().isEmpty() && tool.draft() == null;
        int bw = (tw - 2) / 2;
        y = header(g, "arena", id == null ? "New play area" : "Play area", x0 + 1, y, x1, mx, my);
        if (collapsed.contains("arena") && picked == null) return y;
        y += 3;

        if (picked != null) { // a real region was clicked: this is what it was clicked for
            y = wrapped(g, "Real region " + picked, tx, y, tw, C_YELLOW) + 1;
            textButton(g, "useregion", "Use as play area", tx, y, tw, true, mx, my, () -> tool.useRegion(false),
                    "Makes a play area with exactly the blocks of " + picked + ", as that town's full area. It is a copy: changing the region later won't change it.");
            y += 16;
            if (id != null) {
                textButton(g, "useshape", "Give its shape to " + f.name(), tx, y, tw, true, mx, my, () -> tool.useRegion(true),
                        "Replaces the shape of the play area you are editing with the region's. Name, town and games stay.");
                y += 16;
            }
            y += 4;
            if (collapsed.contains("arena")) return y;
        }

        if (tool.draft() != null) {
            y = row(g, "Drawing", tool.draft().size() + " corner" + (tool.draft().size() == 1 ? "" : "s"), tx, y, tw, C_ORANGE);
            y = wrapped(g, "Click the first corner, or right-click, to close it.", tx, y, tw, C_DIM) + 2;
        } else if (!drawn) {
            y = wrapped(g, "Pick Polygon or Box on the left and draw it in the world, or copy a real region below.", tx, y, tw, C_DIM) + 2;
        }

        if (shown(y, 12)) g.drawString(font, "Name", tx, y + 2, C_DIM, false);
        field(g, nameBox, tx + 42, y, tw - 42);
        y += 15;
        if (shown(y, 12)) g.drawString(font, "Town", tx, y + 2, C_DIM, false);
        List<String> towns = ToolClient.get().arenaTowns();
        field(g, townBox, tx + 42, y, tw - 42 - (towns.isEmpty() ? 0 : 32));
        if (!towns.isEmpty()) {
            textButton(g, "towns", townList ? "Close" : "List", tx + tw - 30, y - 1, 30, true, mx, my, () -> townList = !townList, "Pick one of your towns.");
        }
        y += 15;
        if (townList) {
            y = townRow(g, "", "(no town)", tx, y, tw, mx, my);
            for (String t : towns) y = townRow(g, t, t, tx, y, tw, mx, my);
            y += 2;
        }
        y = checkbox(g, "full", "This is the whole town", f.full(), tx, y, x1 - 1, mx, my, () -> tool.arenaFull(!f.full()),
                "Tick it for the one play area that covers the full town. Smaller ones are listed under it.");
        y = checkbox(g, "enabled", "Switched on", f.enabled(), tx, y, x1 - 1, mx, my, () -> tool.arenaEnabled(!f.enabled()),
                "Games only use play areas that are switched on.");

        y += 2;
        if (shown(y, 9)) g.drawString(font, "Games that may use it", tx, y, C_TEXT, false);
        y += ROW;
        y = checkbox(g, "allgames", "All games", f.games() == null, tx, y, x1 - 1, mx, my, () -> tool.arenaAllGames(f.games() != null),
                "Every minigame, also ones you add later. Untick it to choose.");
        List<Messages.Game> games = ToolClient.get().games();
        if (f.games() != null) {
            Set<String> listed = new HashSet<>();
            for (Messages.Game game : games == null ? List.<Messages.Game>of() : games) {
                listed.add(game.id());
                y = gameRow(g, game.id(), game.name(), f, tx, y, x1, mx, my);
            }
            for (String gone : f.games()) {
                // ticked, but its plugin isn't running right now: it stays ticked
                if (!listed.contains(gone)) y = gameRow(g, gone, ArenaRules.nameFromRegion(gone) + " (not here now)", f, tx, y, x1, mx, my);
            }
            if (f.games().isEmpty()) y = wrapped(g, "Nothing is ticked, so no game will use it.", tx, y, tw, C_YELLOW);
        }
        if (games == null || games.isEmpty()) y = wrapped(g, "No minigames are installed right now.", tx, y, tw, C_DIM);

        if (drawn) {
            List<Shape> parts = tool.parts();
            int top = parts.stream().mapToInt(Shape::maxY).max().orElse(0), bottom = parts.stream().mapToInt(Shape::minY).min().orElse(0);
            y += 2;
            y = row(g, "Size", ArenaRules.across(parts, true) + " x " + ArenaRules.across(parts, false) + ", " + (top - bottom + 1) + " high", tx, y, tw, C_TEXT);
            y = row(g, "Shape", parts.size() > 1 ? parts.size() + " parts" : parts.get(0).isPolygon() ? parts.get(0).points().size() + " corners" : "Box", tx, y, tw, C_TEXT);
            y = row(g, "Height", "y " + bottom + " to " + top, tx, y, tw, C_DIM);
            if (!f.cuts().isEmpty()) {
                y = wrapped(g, "Room is cut out of it where other towns are.", tx, y, tw, C_DIM);
                textButton(g, "fillcuts", "Fill that in", tx, y, tw, true, mx, my, tool::fillCuts, "The whole outline counts then, also where the other towns are. Undo takes it back.");
                y += 17;
            }
            for (String w : tool.arenaWarnings()) y = wrapped(g, w, tx, y, tw, C_YELLOW);
            y = tool.arenaSaved() ? dotLine(g, C_GREEN, "Saved", tx, y, tw) : dotLine(g, C_ORANGE, id == null ? "Not saved yet" : "Changed, not saved yet", tx, y, tw);
        }
        y += 1;
        textButton(g, "save", "Save", tx, y, tw, drawn && !tool.arenaSaved(), mx, my, this::saveArena, "Save this play area (" + key(Keys.SEND) + ").");
        y += 16;
        textButton(g, "newarena", "New", tx, y, bw, drawn || tool.draft() != null || !f.name().isBlank(), mx, my, tool::clear,
                "Put this one away and start another. Undo brings it back.");
        textButton(g, "redraw", "Draw again", tx + bw + 2, y, bw, drawn, mx, my, tool::redrawArena, "Draw a new outline for it. Name, town and games stay.");
        y += 16;
        textButton(g, "copyarena", "Copy", tx, y, bw, id != null, mx, my, () -> ToolClient.get().sendArenaDo(id, "copy"),
                "Make a second one like it, as it was last saved.");
        textButton(g, "deletearena", "Delete", tx + bw + 2, y, bw, id != null, mx, my, () -> deleting = id, "Asks you first.");
        y += 17;
        if (id != null && id.equals(deleting)) {
            y = wrapped(g, "Delete " + f.name() + "? You can bring it back under Recently deleted.", tx, y, tw, C_RED) + 1;
            textButton(g, "deleteyes", "Yes, delete", tx, y, bw, true, mx, my, () -> {
                deleting = null;
                ToolClient.get().sendArenaDo(id, "delete");
            }, null);
            textButton(g, "deleteno", "Keep it", tx + bw + 2, y, bw, true, mx, my, () -> deleting = null, null);
            y += 17;
        }
        Messages.ArenaResult r = ToolClient.get().lastArenaResult();
        if (r != null && System.currentTimeMillis() - ToolClient.get().lastArenaResultAt() < 15_000) {
            y = wrapped(g, r.message(), tx, y, tw, "ok".equals(r.status()) ? C_GREEN : C_RED);
        }
        return y + 4;
    }

    private void saveArena() {
        setFocused(null);
        if (tool.form().name().isBlank()) {
            collapsed.remove("arena");
            setFocused(nameBox);
            nameBox.setFocused(true);
        }
        tool.saveArena();
    }

    private int townRow(GuiGraphics g, String town, String label, int x, int y, int w, int mx, int my) {
        if (shown(y, ROW)) {
            boolean on = town.equalsIgnoreCase(tool.form().town()), hover = mx >= x && mx < x + w && my >= y && my < y + ROW;
            g.fill(x, y, x + w, y + ROW, on ? C_ROW_ON : hover ? C_ROW_HOVER : C_FIELD);
            g.drawString(font, fit(label, w - 8), x + 4, y + 2, on ? C_YELLOW : C_TEXT, false);
        }
        hot("town:" + town, x, y, x + w, y + ROW, () -> {
            tool.arenaTown(town);
            townList = false;
        }, null);
        return y + ROW;
    }

    private int gameRow(GuiGraphics g, String id, String label, ArenaForm f, int x, int y, int x1, int mx, int my) {
        boolean on = f.games().contains(id);
        return checkbox(g, "game:" + id, label, on, x + 8, y, x1 - 1, mx, my, () -> tool.arenaGame(id, !on), null);
    }

    /** Play areas nearby, by town: the full one first, the smaller ones under it. */
    private int arenaList(GuiGraphics g, int x0, int y, int x1, int tx, int tw, int mx, int my) {
        List<Messages.Arena> all = ToolClient.get().arenaList();
        y = header(g, "arenas", "Play areas nearby (" + all.size() + ")", x0 + 1, y, x1, mx, my);
        if (collapsed.contains("arenas")) return y;
        y += 2;
        if (all.isEmpty()) y = wrapped(g, "None within " + ToolClient.REGION_RADIUS + " blocks yet.", tx, y + 1, tw, C_DIM);
        String group = null;
        for (Messages.Arena a : all) {
            String town = a.town() == null ? "No town" : a.town();
            if (!town.equals(group)) {
                group = town;
                if (shown(y, ROW)) g.drawString(font, fit(town, tw), tx, y + 2, C_VIOLET, false);
                y += ROW + 1;
            }
            arenaRow(g, a, x0 + (a.full() || a.town() == null ? 6 : 14), y, x1 - 4, mx, my);
            y += ROW + 1;
        }
        return y + 3;
    }

    private void arenaRow(GuiGraphics g, Messages.Arena a, int x0, int y, int x1, int mx, int my) {
        int tx0 = x1 - 26;
        if (shown(y, ROW)) {
            boolean hover = mx >= x0 && mx < tx0 && my >= y && my < y + ROW, editing = a.id().equals(tool.arenaId());
            if (hover || editing) g.fill(x0, y, x1, y + ROW, editing ? C_ROW_ON : C_ROW_HOVER);
            g.fill(x0 + 2, y + 2, x0 + 9, y + 9, tool.highlightAll() ? RegionColours.ofArena(a.id()) : a.enabled() ? 0xFFB57BFF : 0xFF5C6673);
            g.drawString(font, fit(a.name() + (a.full() ? " (whole town)" : ""), tx0 - x0 - 16), x0 + 12, y + 2, a.enabled() ? C_TEXT : C_DIM, false);
            boolean tagHover = mx >= tx0 && mx < x1 && my >= y && my < y + ROW;
            g.fill(tx0, y + 1, x1, y + ROW - 1, tagHover ? C_BUTTON_HOVER : 0xFF241D33);
            g.drawCenteredString(font, a.enabled() ? "on" : "off", (tx0 + x1) / 2, y + 2, a.enabled() ? C_GREEN : C_DIM);
        }
        hot("arena:" + a.id(), x0, y, tx0 - 1, y + ROW, () -> tool.loadArena(a), a.name() + "\n" + about(a) + "\nClick to load it.");
        hot("switch:" + a.id(), tx0, y, x1, y + ROW, () -> ToolClient.get().sendArenaDo(a.id(), a.enabled() ? "off" : "on"),
                a.enabled() ? "Switch " + a.name() + " off, so no game uses it." : "Switch " + a.name() + " on.");
    }

    /** One line about a play area: where it belongs and who may use it. */
    public static String about(Messages.Arena a) {
        String where = a.town() == null ? "Not in a town" : a.full() ? "The whole of " + a.town() : "In " + a.town();
        String who;
        if (a.games() == null) who = "all games";
        else if (a.games().isEmpty()) who = "no games";
        else {
            List<Messages.Game> games = ToolClient.get().games();
            List<String> names = new ArrayList<>();
            for (String id : a.games()) {
                names.add((games == null ? List.<Messages.Game>of() : games).stream().filter(x -> x.id().equals(id)).map(Messages.Game::name).findFirst()
                        .orElse(ArenaRules.nameFromRegion(id)));
            }
            who = String.join(", ", names);
        }
        return where + ". For " + who + "." + (a.enabled() ? "" : " Switched off.");
    }

    /** The real regions, only to be copied from. */
    private int copySection(GuiGraphics g, int x0, int y, int x1, int tx, int tw, int mx, int my) {
        List<Messages.Region> regions = ToolClient.get().regions();
        y = header(g, "copyregion", "Copy a real region", x0 + 1, y, x1, mx, my);
        if (collapsed.contains("copyregion")) return y;
        y = wrapped(g, tool.overlay() ? "Click a region's name in the world, or pick it here." : "Switch on Show real regions and click a name, or pick it here.", tx, y + 3, tw, C_DIM) + 1;
        textButton(g, "regionlist", (regionList ? "Hide the list" : "Regions nearby") + " (" + regions.size() + ")", tx, y, tw, true, mx, my, () -> regionList = !regionList, null);
        y += 17;
        for (Messages.Region r : regionList ? regions : List.<Messages.Region>of()) {
            if (shown(y, ROW)) {
                boolean on = r.id().equals(tool.pickedRegion()), hover = mx >= tx && mx < tx + tw && my >= y && my < y + ROW;
                if (on || hover) g.fill(tx, y, tx + tw, y + ROW, on ? C_ROW_ON : C_ROW_HOVER);
                g.fill(tx + 2, y + 3, tx + 7, y + 8, C_BLUEGREY);
                g.drawString(font, fit(r.id(), tw - 14), tx + 11, y + 2, on ? C_YELLOW : C_TEXT, false);
            }
            hot("pick:" + r.id(), tx, y, tx + tw, y + ROW, () -> {
                tool.pickRegion(r.id());
                rightScroll = 0; // the button is at the top
            }, null);
            y += ROW + 1;
        }
        return y + 3;
    }

    private int deletedSection(GuiGraphics g, int x0, int y, int x1, int tx, int tw, int mx, int my) {
        List<Messages.Arena> gone = ToolClient.get().deletedArenas();
        if (gone.isEmpty()) return y;
        y = header(g, "deleted", "Recently deleted (" + gone.size() + ")", x0 + 1, y, x1, mx, my);
        if (collapsed.contains("deleted")) return y;
        y += 3;
        for (Messages.Arena a : gone) {
            if (shown(y, 14)) g.drawString(font, fit(a.name(), tw - 52), tx, y + 3, C_DIM, false);
            textButton(g, "restore:" + a.id(), "Restore", tx + tw - 46, y, 46, true, mx, my, () -> ToolClient.get().sendArenaDo(a.id(), "restore"),
                    "Bring " + a.name() + " back as it was.\n" + about(a));
            y += 16;
        }
        return y + 3;
    }

    /** Neighbours it is already settled with: who keeps the shared blocks, and a button to swap. */
    private int sharedRows(GuiGraphics g, int x, int y, int w, int mx, int my) {
        for (Messages.Region r : ToolClient.get().regions()) {
            Boolean mine = tool.settled().get(r.id());
            if (mine == null && r.makesRoomFor(tool.editingId())) mine = true;
            if (mine == null) continue;
            if (shown(y, 14)) {
                g.fill(x, y + 4, x + 5, y + 9, mine ? C_GREEN : C_ORANGE);
                g.drawString(font, fit(mine ? r.id() + " makes room" : r.id() + " keeps its blocks", w - 50), x + 9, y + 3, C_TEXT, false);
            }
            boolean now = mine;
            textButton(g, "swap:" + r.id(), "Swap", x + w - 36, y, 36, true, mx, my, () -> tool.settle(r.id(), !now),
                    now ? "Let " + r.id() + " keep the shared blocks instead." : "Keep the shared blocks for this town instead.");
            y += 16;
        }
        return y;
    }

    private int heightRow(GuiGraphics g, String label, EditBox box, boolean high, int x, int y, int w, int mx, int my) {
        if (shown(y, 12)) g.drawString(font, label, x, y + 3, C_DIM, false);
        field(g, box, x + 42, y + 1, 44);
        String now = Integer.toString(tool.height(high));
        if (!box.isFocused() && !box.getValue().equals(now)) box.setValue(now);
        textButton(g, high ? "tophere" : "bottomhere", "To me", x + 90, y, w - 90, true, mx, my, () -> tool.heightToMe(high),
                high ? "Set it two blocks above your head." : "Set it to the block under your feet.");
        return y + 16;
    }

    private void toggleButton(GuiGraphics g, String id, String label, int x, int y, int w, boolean on, int mx, int my, Runnable action, String tip) {
        textButton(g, id, label, x, y, w, true, mx, my, action, tip);
        if (on && shown(y, 14)) {
            g.fill(x, y, x + w, y + 14, C_BUTTON_ON);
            g.renderOutline(x, y, w, 14, C_ON_EDGE);
            g.drawCenteredString(font, label, x + w / 2, y + 3, C_TEXT);
        }
    }

    private void regionRow(GuiGraphics g, Messages.Region r, int x0, int y, int x1, int mx, int my) {
        int tagW = 36, tx0 = x1 - tagW, tx1 = x1;
        if (shown(y, ROW)) {
            boolean hover = mx >= x0 && mx < tx0 && my >= y && my < y + ROW;
            boolean neighbour = tool.isNeighbour(r);
            boolean editing = r.id().equalsIgnoreCase(String.valueOf(tool.editingId()));
            if (hover || editing) g.fill(x0, y, x1, y + ROW, editing ? 0xFF223A58 : C_ROW_HOVER);
            if (tool.highlightAll()) {
                // the colour key: the swatch matches the region's walls in the world
                g.fill(x0 + 2, y + 2, x0 + 9, y + 9, RegionColours.of(r.id()));
                g.renderOutline(x0 + 2, y + 2, 7, 7, 0x80000000);
            } else {
                g.fill(x0 + 3, y + 3, x0 + 8, y + 8, neighbour ? C_ORANGE : C_BLUEGREY);
            }
            String p = "p" + r.priority();
            int pw = font.width(p);
            g.drawString(font, fit(r.id(), tx0 - x0 - 18 - pw), x0 + 11, y + 2, C_TEXT, false);
            // with colours taken by the key, neighbours show by an orange priority instead
            g.drawString(font, p, tx0 - 4 - pw, y + 2, tool.highlightAll() && neighbour ? C_ORANGE : C_DIM, false);
            String border = Neighbours.normalise(r.border());
            String tag = switch (border) { case Neighbours.ON -> "always"; case Neighbours.OFF -> "never"; default -> "auto"; };
            boolean tagHover = mx >= tx0 && mx < tx1 && my >= y && my < y + ROW;
            g.fill(tx0, y + 1, tx1, y + ROW - 1, tagHover ? C_BUTTON_HOVER : 0xFF1F2B3A);
            g.drawCenteredString(font, tag, (tx0 + tx1) / 2, y + 2, border.equals(Neighbours.AUTO) ? C_DIM : C_YELLOW);
        }
        hot("region:" + r.id(), x0, y, tx0 - 1, y + ROW, () -> tool.loadRegion(r), explain(r));
        hot("border:" + r.id(), tx0, y, tx1, y + ROW, () -> tool.cycleBorder(r),
                "Neighbour setting for " + r.id() + "\nauto: a neighbour when its priority matches yours. always, or never. Click to change.");
    }

    /** The priority explainer, shown when you hover a region in the list. */
    private String explain(Messages.Region r) {
        String kind = r.shape().isCuboid() ? "Box" : "Polygon, " + r.shape().points().size() + " corners";
        if (r.parts().size() > 1) kind = r.parts().size() + " parts";
        else if (r.shape().isUneven()) kind += ", uneven heights";
        if (r.around() != null) kind += ", makes room for " + String.join(" and ", r.around());
        String head = r.id() + "\n" + kind + ", priority " + r.priority() + (r.parent() == null ? "" : ", inside " + r.parent()) + "\n";
        String border = Neighbours.normalise(r.border());
        String why = switch (border) {
            case Neighbours.ON -> "Neighbour: always (set by hand). Your region can't share any blocks with it.";
            case Neighbours.OFF -> "Neighbour: never (set by hand). Your region may overlap it.";
            default -> tool.isNeighbour(r)
                    ? "Neighbour: yes. Same priority as yours (" + tool.myPriority() + "), so your region can't share any blocks with it."
                    : "Neighbour: no. Its priority (" + r.priority() + ") differs from yours (" + tool.myPriority() + "), so your region may sit inside it or around it.";
        };
        return head + why + "\nWhere two regions overlap, the higher priority wins. Same priority means neighbours, like towns side by side. "
                + "To put a region inside another, like a tavern in a town, give it a different priority.\nClick to load it.";
    }

    // ---- menu bar, dropdowns, status bar --------------------------------------------------------

    private static final String[] MENUS = {"Selection", "Region", "View", "Help"}, ARENA_MENUS = {"Play area", "View", "Help"};

    private void menuBar(GuiGraphics g, int mx, int my) {
        g.fill(0, 0, vw, MENU_H, C_MENU);
        g.fill(0, MENU_H - 1, vw, MENU_H, C_EDGE);
        int x = 4;
        for (String m : tool.arenaMode() ? ARENA_MENUS : MENUS) {
            int w = font.width(m) + 10;
            boolean hover = mx >= x && mx < x + w && my < MENU_H;
            if (m.equals(openMenu) || hover) g.fill(x, 1, x + w, MENU_H - 1, m.equals(openMenu) ? C_BUTTON_ON : C_BUTTON_HOVER);
            g.drawString(font, m, x + 5, 3, C_TEXT, false);
            int fx = x;
            hot("menu:" + m, x, 0, x + w, MENU_H, () -> {
                openMenu = m.equals(openMenu) ? null : m;
                menuX = fx;
            }, null);
            x += w;
        }
        String title = "Pintland Region Tool";
        g.drawString(font, title, vw - font.width(title) - 6, 3, C_DIM, false);
    }

    private List<MenuItem> items(String menu) {
        Shape s = tool.shape();
        boolean has = s != null && tool.draft() == null;
        return switch (menu) {
            case "Selection" -> List.of(
                    new MenuItem("Send to WorldEdit", key(Keys.SEND), tool::send, has),
                    new MenuItem("Load my WorldEdit selection", "", tool::loadFromWorldEdit, tool.worldEditSelection() != null),
                    new MenuItem("Undo", "Ctrl+" + key(Keys.UNDO), tool::undo, tool.canUndo()),
                    new MenuItem("Redo", "Ctrl+" + key(Keys.REDO), tool::redo, tool.canRedo()),
                    new MenuItem(tool.mode() == SelectionTool.Mode.POLYGON ? "Switch to box" : "Switch to polygon", key(Keys.MODE), tool::switchMode, true),
                    new MenuItem("Clear selection", "", tool::clear, s != null || tool.draft() != null));
            case "Region" -> List.of(
                    new MenuItem("Define or redefine...", key(Keys.DEFINE), this::focusDefine, has),
                    new MenuItem("Pick a region to edit", "", () -> tool.setTool(SelectionTool.Tool.PICK), true),
                    new MenuItem((tool.overlay() ? "Hide" : "Show") + " regions", key(Keys.OVERLAY), tool::toggleOverlay, true),
                    new MenuItem((tool.highlightAll() ? "Stop highlighting" : "Highlight all") + " regions", key(Keys.HIGHLIGHT), tool::toggleHighlightAll, true));
            case "Play area" -> List.of(
                    new MenuItem("Save", key(Keys.SEND), this::saveArena, !tool.parts().isEmpty() && tool.draft() == null && !tool.arenaSaved()),
                    new MenuItem("New", "", tool::clear, true),
                    new MenuItem("Draw again", "", tool::redrawArena, !tool.parts().isEmpty()),
                    new MenuItem("Pick a play area to edit", "", () -> tool.setTool(SelectionTool.Tool.PICK), true),
                    new MenuItem("Undo", "Ctrl+" + key(Keys.UNDO), tool::undo, tool.canUndo()),
                    new MenuItem("Redo", "Ctrl+" + key(Keys.REDO), tool::redo, tool.canRedo()),
                    new MenuItem(tool.mode() == SelectionTool.Mode.POLYGON ? "Switch to box" : "Switch to polygon", key(Keys.MODE), tool::switchMode, true));
            case "View" -> List.of(
                    new MenuItem(tool.arenaMode() ? "Go to Regions" : "Go to Play areas", key(Keys.ARENAS), tool::switchArenas, ToolClient.get().arenas()),
                    new MenuItem((tool.overlay() ? "[x] " : "[ ] ") + (tool.arenaMode() ? "Show real regions" : "Show regions"), key(Keys.OVERLAY), tool::toggleOverlay, true),
                    new MenuItem((tool.highlightAll() ? "[x] " : "[ ] ") + (tool.arenaMode() ? "Highlight all play areas" : "Highlight all regions"), key(Keys.HIGHLIGHT), tool::toggleHighlightAll, true),
                    new MenuItem((tool.seeThrough() ? "[x] " : "[ ] ") + "X-ray lines", "", tool::toggleSeeThrough, true),
                    new MenuItem("Bigger interface", "+", () -> uiSize = Math.min(4, uiSize + 1), uiSize < 4),
                    new MenuItem("Smaller interface", "-", () -> uiSize = Math.max(1, uiSize - 1), uiSize > 1),
                    new MenuItem((hidePanels ? "Show" : "Hide") + " panels", "H", () -> hidePanels = !hidePanels, true),
                    new MenuItem("Crosshair mode", "", tool::crosshairMode, true),
                    new MenuItem("Close editor", "Esc", tool::turnOff, true));
            default -> List.of(new MenuItem("Controls", "F1", () -> help = !help, true));
        };
    }

    private void dropdown(GuiGraphics g, int mx, int my) {
        List<MenuItem> list = new ArrayList<>(items(openMenu));
        if (!ToolClient.get().arenas()) list.removeIf(it -> it.label().startsWith("Go to ")); // nothing to go to here
        int w = 0;
        for (MenuItem it : list) w = Math.max(w, font.width(it.label()) + font.width(it.shortcut()) + 28);
        int x0 = menuX, y0 = MENU_H, h = list.size() * 13 + 4;
        hot("menu:outside", 0, MENU_H, vw, vh, () -> openMenu = null, null); // a click anywhere else closes it
        g.fill(x0 + 2, y0 + 2, x0 + w + 2, y0 + h + 2, 0x60000000); // shadow
        g.fill(x0, y0, x0 + w, y0 + h, 0xFF181B20);
        g.renderOutline(x0, y0, w, h, C_EDGE);
        int y = y0 + 2;
        for (MenuItem it : list) {
            boolean hover = it.on() && mx >= x0 && mx < x0 + w && my >= y && my < y + 13;
            if (hover) g.fill(x0 + 1, y, x0 + w - 1, y + 13, C_BUTTON_HOVER);
            g.drawString(font, it.label(), x0 + 7, y + 3, it.on() ? C_TEXT : C_DISABLED_TEXT, false);
            g.drawString(font, it.shortcut(), x0 + w - 6 - font.width(it.shortcut()), y + 3, C_DIM, false);
            Runnable run = it.action();
            hot("item:" + it.label(), x0, y, x0 + w, y + 13, () -> {
                openMenu = null;
                if (it.on()) run.run();
            }, null);
            y += 13;
        }
    }

    private void statusBar(GuiGraphics g) {
        int y = vh - STATUS_H;
        g.fill(0, y, vw, vh, C_MENU);
        g.fill(0, y, vw, y + 1, C_EDGE);
        // on the right: a message from the tool, else the block under the cursor
        String note = tool.note();
        BlockPos b = tool.hoverBlock();
        String right = note != null ? note : b == null ? "" : "Block " + b.getX() + ", " + b.getY() + ", " + b.getZ();
        int maxRight = vw / 2 - 10;
        right = fit(right, maxRight);
        int rx = vw - font.width(right) - 6;
        g.drawString(font, right, rx, y + 3, note != null ? C_YELLOW : C_DIM, false);
        String[] hints = {"LMB - Use tool", "RMB drag - Look around", "WASD - Fly", "Scroll - Push a wall",
                key(Keys.MOVE) + " - Move shape", "F1 - Controls"};
        int x = 6;
        for (int i = 0; i < hints.length; i++) {
            int w = font.width(hints[i]);
            if (x + w > rx - 14) break;
            if (i > 0) g.fill(x - 6, y + 3, x - 5, y + STATUS_H - 2, C_EDGE);
            g.drawString(font, hints[i], x, y + 3, C_DIM, false);
            x += w + 12;
        }
    }

    /** Recent chat (WorldGuard's replies and so on), shown in the bottom corner of the world view. */
    private void messages(GuiGraphics g) {
        List<ChatLog.Line> lines = ChatLog.recent(15_000);
        if (lines.isEmpty()) return;
        int x0 = (hidePanels ? 0 : lw) + 6, maxW = Math.min(300, (hidePanels ? vw : vw - rw) - x0 - 6);
        List<FormattedCharSequence> rows = new ArrayList<>();
        for (ChatLog.Line l : lines) rows.addAll(font.split(l.text(), maxW));
        while (rows.size() > 6) rows.remove(0);
        int h = rows.size() * 10 + 4, y0 = vh - STATUS_H - h - 4, w = 0;
        for (FormattedCharSequence r : rows) w = Math.max(w, font.width(r));
        g.fill(x0, y0, x0 + w + 8, y0 + h, 0xB0101318);
        int y = y0 + 3;
        for (FormattedCharSequence r : rows) {
            g.drawString(font, r, x0 + 4, y, C_TEXT, false);
            y += 10;
        }
    }

    private void helpPanel(GuiGraphics g) {
        boolean arena = tool.arenaMode();
        List<String[]> lines = new ArrayList<>(List.of(new String[][] {
                {"Left click", "Use the tool: place a corner, drag a box, drag a handle"},
                {"Right click", "Close the polygon you are drawing"},
                {"Hold right button", "Drag to look around"},
                {"W A S D, Space, Shift", "Fly about"},
                {key(Keys.MOVE) + " + drag", "Move the whole shape"},
                {"Click a border line", "Add a corner there (a box becomes a polygon)"},
                {"Drag or scroll a wall", "Push it out or pull it in (Ctrl + scroll: 10 blocks)"},
                {"Height tool", "Drag or scroll the handles to set top and bottom"},
                {"Arrow keys, Page Up/Down", "Nudge one block"},
                {key(Keys.MODE), "Switch between polygon and box"},
                {"Ctrl+" + key(Keys.UNDO) + " / Ctrl+" + key(Keys.REDO), "Undo / redo"},
                {key(Keys.DELETE), "Remove the corner you point at"},
                {arena ? key(Keys.SEND) + " or " + key(Keys.DEFINE) : key(Keys.SEND), arena ? "Save the play area" : "Send to WorldEdit"},
                {key(Keys.DEFINE), "Type a region id to define it"},
                {arena ? key(Keys.OVERLAY) : key(Keys.OVERLAY) + " / " + key(Keys.NEIGHBOUR),
                        arena ? "Show the real regions, as a guide" : "Show regions / change a region's neighbour setting"},
                {key(Keys.HIGHLIGHT), "Highlight every " + (arena ? "play area" : "region") + " nearby, each in its own colour"},
                {key(Keys.ARENAS), "Switch between Regions and Play areas"},
                {"H", "Hide or show the panels"},
                {"Esc or " + key(Keys.TOGGLE), "Close the editor"}}));
        if (arena) lines.removeIf(l -> l[1].startsWith("Type a region id"));
        if (!ToolClient.get().arenas()) lines.removeIf(l -> l[1].startsWith("Switch between Regions and"));
        int w = Math.min(vw - 40, 340), h = lines.size() * 11 + 34;
        int x0 = (vw - w) / 2, y0 = (vh - h) / 2;
        hot("help:outside", 0, 0, vw, vh, () -> help = false, null);
        g.fill(x0 + 3, y0 + 3, x0 + w + 3, y0 + h + 3, 0x60000000);
        g.fill(x0, y0, x0 + w, y0 + h, 0xFF181B20);
        g.renderOutline(x0, y0, w, h, C_EDGE);
        g.fill(x0, y0, x0 + w, y0 + 13, C_HEADER);
        g.drawString(font, "Controls", x0 + 6, y0 + 3, C_TEXT, false);
        int y = y0 + 18;
        for (String[] l : lines) {
            g.drawString(font, l[0], x0 + 8, y, C_YELLOW, false);
            g.drawString(font, fit(l[1], w - 140), x0 + 132, y, C_TEXT, false);
            y += 11;
        }
        g.drawString(font, "Every key can be changed in Options, Controls, Key Binds.", x0 + 8, y + 4, C_DIM, false);
    }

    // ---- widgets ----------------------------------------------------------------------------------

    private int header(GuiGraphics g, String id, String title, int x0, int y, int x1, int mx, int my) {
        if (shown(y, 12)) {
            boolean hover = mx >= x0 && mx < x1 && my >= y && my < y + 12;
            g.fill(x0, y, x1, y + 12, hover ? C_HEADER_HOVER : C_HEADER);
            g.fill(x0, y, x1, y + 1, 0x30FFFFFF);
            int tx = x0 + 4, ty = y + 4;
            if (!collapsed.contains(id)) {
                for (int i = 0; i < 4; i++) g.fill(tx + i, ty + i, tx + 7 - i, ty + i + 1, C_TEXT);
            } else {
                for (int i = 0; i < 4; i++) g.fill(tx + i, ty - 1 + i, tx + i + 1, ty + 6 - i, C_TEXT);
            }
            g.drawString(font, title, x0 + 15, y + 2, C_TEXT, false);
        }
        hot("section:" + id, x0, y, x1, y + 12, () -> {
            if (!collapsed.remove(id)) collapsed.add(id);
        }, null);
        return y + 12;
    }

    private void textButton(GuiGraphics g, String id, String label, int x, int y, int w, boolean enabled, int mx, int my, Runnable action, String tip) {
        if (shown(y, 14)) {
            boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + 14;
            g.fill(x, y, x + w, y + 14, !enabled ? C_BUTTON_OFF : hover ? C_BUTTON_HOVER : C_BUTTON);
            if (enabled) g.fill(x, y, x + w, y + 1, 0x30FFFFFF);
            g.drawCenteredString(font, fit(label, w - 4), x + w / 2, y + 3, enabled ? C_TEXT : C_DISABLED_TEXT);
        }
        hot(id, x, y, x + w, y + 14, enabled ? action : () -> { }, tip);
    }

    private int checkbox(GuiGraphics g, String id, String label, boolean on, int x, int y, int x1, int mx, int my, Runnable action, String tip) {
        if (shown(y, 11)) {
            boolean hover = mx >= x && mx < x1 - PAD && my >= y && my < y + 11;
            g.fill(x, y + 1, x + 9, y + 10, hover ? C_BUTTON_HOVER : C_FIELD);
            g.renderOutline(x, y + 1, 9, 9, C_EDGE);
            if (on) {
                g.fill(x + 2, y + 5, x + 4, y + 7, C_GREEN);
                g.fill(x + 3, y + 6, x + 5, y + 8, C_GREEN);
                g.fill(x + 5, y + 3, x + 7, y + 7, C_GREEN);
            }
            g.drawString(font, fit(label, x1 - x - 18), x + 13, y + 2, C_TEXT, false);
        }
        hot(id, x, y, x1 - PAD, y + 11, action, tip);
        return y + 13;
    }

    private void field(GuiGraphics g, EditBox box, int x, int y, int w) {
        box.setX(x + 3);
        box.setY(y + 2);
        box.setWidth(Math.max(10, w - 5));
        if (!shown(y, 12)) return;
        g.fill(x, y, x + w, y + 12, C_FIELD);
        g.renderOutline(x, y, w, 12, box.isFocused() ? C_BUTTON_ON : C_EDGE);
        box.visible = true;
    }

    private int row(GuiGraphics g, String label, String value, int x, int y, int w, int colour) {
        if (shown(y, 9)) {
            g.drawString(font, label, x, y, C_DIM, false);
            g.drawString(font, fit(value, w - 38), x + 38, y, colour, false);
        }
        return y + ROW;
    }

    private int dotLine(GuiGraphics g, int colour, String text, int x, int y, int w) {
        if (shown(y, 9)) {
            g.fill(x, y + 2, x + 5, y + 7, colour);
            g.drawString(font, fit(text, w - 10), x + 9, y, colour == C_DIM ? C_DIM : C_TEXT, false);
        }
        return y + ROW;
    }

    private int wrapped(GuiGraphics g, String text, int x, int y, int w, int colour) {
        for (FormattedCharSequence line : font.split(Component.literal(text), Math.max(20, w))) {
            if (shown(y, 9)) g.drawString(font, line, x, y, colour, false);
            y += 10;
        }
        return y;
    }

    /** Text cut to fit a width, with ".." when it is too long. */
    private String fit(String s, int w) {
        if (w <= 6 || font.width(s) <= w) return s;
        return font.plainSubstrByWidth(s, w - font.width("..")) + "..";
    }

    private int clampScroll(int scroll, int content) {
        int view = vh - STATUS_H - MENU_H;
        return Math.max(0, Math.min(scroll, Math.max(0, content - view)));
    }

    private void scrollBar(GuiGraphics g, int x, int scroll, int content) {
        int view = vh - STATUS_H - MENU_H;
        if (content <= view) return;
        int thumb = Math.max(12, view * view / content);
        int ty = MENU_H + (view - thumb) * scroll / Math.max(1, content - view);
        g.fill(x, ty, x + 2, ty + thumb, 0xFF4A5868);
    }

    private void tooltip(GuiGraphics g, int mx, int my, String text) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        String[] paras = text.split("\n");
        for (int i = 0; i < paras.length; i++) lines.addAll(font.split(Component.literal(paras[i]), 220));
        int w = 0;
        for (FormattedCharSequence l : lines) w = Math.max(w, font.width(l));
        int h = lines.size() * 10 + 6;
        int x = mx + 12, y = my + 10;
        if (x + w + 8 > vw) x = mx - w - 14;
        if (y + h > vh - STATUS_H) y = vh - STATUS_H - h - 2;
        g.fill(x + 2, y + 2, x + w + 10, y + h + 2, 0x60000000);
        g.fill(x, y, x + w + 8, y + h, 0xFF101318);
        g.renderOutline(x, y, w + 8, h, 0xFF3A4A60);
        int ly = y + 4;
        boolean first = true;
        for (FormattedCharSequence l : lines) {
            g.drawString(font, l, x + 4, ly, first && paras.length > 1 ? C_YELLOW : C_TEXT, false);
            ly += 10;
            first = false;
        }
    }

    // ---- actions ----------------------------------------------------------------------------------

    private Integer priority() {
        String v = priorityBox.getValue();
        if (v.isEmpty() || v.equals("-")) return null;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Keeps the fields in step when the tool changes priority itself (loading a region, a define result). */
    private void syncPriority() {
        suppressPriority = true;
        priorityBox.setValue(Integer.toString(tool.myPriority()));
        suppressPriority = false;
        if (tool.editingId() != null && !idBox.isFocused()) idBox.setValue(tool.editingId());
    }

    private boolean exists(String id) {
        for (Messages.Region r : ToolClient.get().regions()) {
            if (r.id().equalsIgnoreCase(id)) return true;
        }
        return false;
    }

    private void focusDefine() {
        if (tool.arenaMode()) return;
        collapsed.remove("region");
        setFocused(idBox);
        idBox.setFocused(true);
    }

    private void define(boolean redefine) {
        String id = idBox.getValue().trim();
        if (id.isEmpty()) return;
        tool.define(id, redefine, priority());
        setFocused(null);
    }

    // ---- input ------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        layout();
        double gx = cursorOverride != null ? cursorOverride[0] : e.x(), gy = cursorOverride != null ? cursorOverride[1] : e.y();
        double x = gx / ui, y = gy / ui;
        Hot h = hotAt(x, y);
        if (e.button() == 0 && h != null) {
            setFocused(null);
            h.action().run();
            return true;
        }
        MouseButtonEvent scaled = new MouseButtonEvent(x, y, e.buttonInfo());
        if (java.util.stream.Stream.of(idBox, priorityBox, topBox, bottomBox, nameBox, townBox).anyMatch(b -> b.visible && b.isMouseOver(x, y))) {
            return super.mouseClicked(scaled, doubleClick);
        }
        if (inViewport(x, y)) {
            setFocused(null);
            if (e.button() == 0) tool.setEditorLeft(true);
            if (e.button() == 1) {
                looking = true;
                lookMoved = 0;
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (e.button() == 0) tool.setEditorLeft(false);
        if (e.button() == 1 && looking) {
            looking = false;
            if (lookMoved < 4) tool.rightClick();
        }
        return super.mouseReleased(new MouseButtonEvent(e.x() / ui, e.y() / ui, e.buttonInfo()));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        Minecraft mc = Minecraft.getInstance();
        if (looking && e.button() == 1 && mc.player != null) {
            double scale = mc.getWindow().getGuiScale();
            double s = mc.options.sensitivity().get() * 0.6 + 0.2;
            double f = s * s * s * 8.0;
            lookMoved += Math.abs(dx) + Math.abs(dy);
            mc.player.turn(dx * scale * f, dy * scale * f * (mc.options.invertMouseY().get() ? -1 : 1));
            return true;
        }
        return super.mouseDragged(new MouseButtonEvent(e.x() / ui, e.y() / ui, e.buttonInfo()), dx / ui, dy / ui);
    }

    @Override
    public boolean mouseScrolled(double gx, double gy, double sx, double sy) {
        layout();
        double x = gx / ui, y = gy / ui;
        int step = (int) Math.signum(sy) * 24;
        if (!hidePanels && x < lw && y > MENU_H) {
            leftScroll = Math.max(0, leftScroll - step);
            return true;
        }
        if (!hidePanels && x >= vw - rw && y > MENU_H) {
            rightScroll = Math.max(0, rightScroll - step);
            return true;
        }
        if (inViewport(x, y)) {
            tool.onScroll(sy);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (getFocused() instanceof EditBox) {
            if (e.key() == GLFW.GLFW_KEY_ESCAPE || e.key() == GLFW.GLFW_KEY_ENTER || e.key() == GLFW.GLFW_KEY_KP_ENTER) {
                setFocused(null);
                return true;
            }
            return super.keyPressed(e);
        }
        if (e.key() == GLFW.GLFW_KEY_ESCAPE) {
            if (help || openMenu != null) {
                help = false;
                openMenu = null;
            } else {
                tool.turnOff();
            }
            return true;
        }
        if (Keys.TOGGLE.matches(e)) {
            tool.turnOff();
            return true;
        }
        switch (e.key()) {
            case GLFW.GLFW_KEY_F1 -> {
                help = !help;
                return true;
            }
            case GLFW.GLFW_KEY_H -> {
                hidePanels = !hidePanels;
                return true;
            }
            case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> {
                uiSize = Math.max(1, uiSize - 1);
                return true;
            }
            case GLFW.GLFW_KEY_KP_ADD -> {
                uiSize = Math.min(4, uiSize + 1);
                return true;
            }
            default -> { }
        }
        if (Keys.DEFINE.matches(e)) {
            if (tool.arenaMode()) saveArena();
            else if (tool.shape() != null) focusDefine();
            return true;
        }
        if (tool.arenaMode() && Keys.SEND.matches(e)) {
            saveArena();
            return true;
        }
        if (tool.editorKey(e)) return true;
        if (passThrough(e, true)) return true;
        return super.keyPressed(e);
    }

    @Override
    public boolean keyReleased(KeyEvent e) {
        if (passThrough(e, false)) return true;
        return super.keyReleased(e);
    }

    /** Movement keys (and the move modifier) keep working while the editor is open. */
    private boolean passThrough(KeyEvent e, boolean down) {
        var o = Minecraft.getInstance().options;
        for (KeyMapping k : new KeyMapping[] {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, Keys.MOVE}) {
            if (k.matches(e)) {
                KeyMapping.set(InputConstants.getKey(e), down);
                return true;
            }
        }
        return false;
    }

    private static String key(KeyMapping k) {
        return k.getTranslatedKeyMessage().getString();
    }

    // ---- autopilot (dev test run only) -------------------------------------------------------------

    /** Runs the button or menu item with this id, as if clicked (even if scrolled out of view). */
    boolean clickHot(String id) {
        for (Hot h : hots) {
            if (h.id().equals(id)) {
                h.action().run();
                return true;
            }
        }
        return false;
    }

    void typeRegion(String id, String priority) {
        collapsed.remove("region");
        idBox.setValue(id);
        priorityBox.setValue(priority);
    }

    /** Types a height and clicks away, like a person. */
    void typeHeight(boolean high, int y) {
        EditBox b = high ? topBox : bottomBox;
        setFocused(b);
        b.setValue(Integer.toString(y));
        setFocused(null);
    }

    /** Types the name or town of a play area and clicks away, like a person. */
    void typeArena(boolean town, String text) {
        syncForm();
        EditBox b = town ? townBox : nameBox;
        setFocused(b);
        b.setFocused(true);
        b.setValue(text);
        setFocused(null);
        b.setFocused(false);
    }

    boolean hasHot(String id) {
        return hots.stream().anyMatch(h -> h.id().equals(id));
    }

    String typedId() {
        return idBox.getValue();
    }

    void autoScroll(double amount) {
        double[] c = cursor();
        mouseScrolled(c[0], c[1], 0, amount);
    }

    void autoMouse(int button, boolean down) {
        double[] c = cursor();
        var ev = new MouseButtonEvent(c[0], c[1], new net.minecraft.client.input.MouseButtonInfo(button, 0));
        if (down) mouseClicked(ev, false);
        else mouseReleased(ev);
    }
}
