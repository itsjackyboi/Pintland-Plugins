package com.pintland.regiontool.client;

import com.pintland.regiontool.client.screen.DefineScreen;
import com.pintland.regiontool.client.screen.EditorScreen;
import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Edits;
import com.pintland.regiontool.common.geom.Face;
import com.pintland.regiontool.common.geom.Footprint;
import com.pintland.regiontool.common.geom.History;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Picking;
import com.pintland.regiontool.common.geom.Ray;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Snapper;
import com.pintland.regiontool.common.geom.V3;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The selection you are drawing and everything you can do to it. It only ever selects: nothing here
 * places or breaks a block.
 *
 * <p>Pointing and dragging run every frame ({@link #frame}); keys run every tick ({@link #tick}).
 * All the maths lives in the common module's geometry classes, which have unit tests.
 */
public final class SelectionTool {

    private static final SelectionTool INSTANCE = new SelectionTool();

    public static SelectionTool get() {
        return INSTANCE;
    }

    /** What a click on empty ground starts drawing. */
    public enum Mode { POLYGON, BOX }

    /**
     * The tool picked in the editor's tool panel. Polygon and Box draw (and edit any shape by its
     * handles); Move drags the whole shape wherever you grab it; Pick loads an existing region.
     */
    public enum Tool { POLYGON, BOX, MOVE, PICK }

    enum Drag { NONE, BOX_DRAW, FACE, VERTEX, MOVE }

    /** Everything undo and redo bring back. */
    record State(Mode mode, Shape shape, List<Col> draft) {}

    /** How far the crosshair reaches, in blocks. Long, like Axiom, so far corners can be clicked. */
    public static final double REACH = 384;

    private boolean active;
    private Mode mode = Mode.POLYGON;
    private Tool tool = Tool.POLYGON;
    private boolean seeThrough = true;
    private boolean highlightAll;
    private Shape shape;
    private List<Col> draft; // a polygon still being drawn, null when not drawing
    private int draftY; // height the unfinished outline is drawn at: the top of the first block clicked
    private final History<State> history = new History<>(200);

    // pointing
    private Picking.Handle hover;
    private Messages.Region hoverRegion;
    private String labelHover; // region id whose overlay label is under the crosshair (set by the HUD)
    private BlockPos hoverBlock;

    // dragging
    private Drag drag = Drag.NONE;
    private Picking.Handle dragHandle;
    private Face dragFace;
    private V3 grab;
    private Shape dragStart;
    private State dragBefore;
    private BlockPos boxAnchor;
    private int dragVertex;
    private boolean leftWas = true, rightWas = true;
    /** The autopilot presses the mouse through these; null means "use the real mouse". */
    Boolean autoLeft, autoRight;
    /** The editor screen's left button over the world (the real mouse is free while it is open). */
    private boolean editorLeft;

    // regions and neighbours
    private boolean overlay;
    private String editingId;
    private int myPriority;
    private List<Messages.Region> neighbours = List.of();
    private List<Footprint> neighbourPrints = List.of();
    private volatile List<Messages.Clash> liveClashes = List.of();
    /** Blocks of the shape WorldGuard's chunk lists would miss (see WgChunkCache). */
    private volatile List<Col> chunkMisses = List.of();
    private List<Messages.Clash> serverClashes = List.of();
    private final ExecutorService overlapWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RegionTool overlap");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger overlapGen = new AtomicInteger();
    private long overlapAt;

    // what the server has
    private Shape confirmed; // the last shape the server said is now the WorldEdit selection
    private String note;
    private long noteAt;

    // ---- read by the renderer and the HUD ---------------------------------------------------

    public boolean active() { return active; }
    public Mode mode() { return mode; }
    public Tool tool() { return tool; }
    public boolean seeThrough() { return seeThrough; }
    /** Every region nearby drawn at once, each in its own colour. */
    public boolean highlightAll() { return highlightAll; }
    public boolean canUndo() { return history.canUndo(); }
    public boolean canRedo() { return history.canRedo(); }
    public Shape worldEditSelection() { return confirmed; }
    public Shape shape() { return shape; }
    public List<Col> draft() { return draft; }
    public int draftY() { return draftY; }
    public Picking.Handle hover() { return hover; }
    public Messages.Region hoverRegion() { return hoverRegion; }
    public boolean overlay() { return overlay; }
    public String editingId() { return editingId; }
    public int myPriority() { return myPriority; }
    public boolean dragging() { return drag != Drag.NONE; }
    public BlockPos hoverBlock() { return hoverBlock; }

    public List<Col> chunkMisses() {
        return chunkMisses;
    }

    /** Pulls edges off the chunk lines WorldGuard skips. Undo brings the old shape back. */
    public void fixChunkLines() {
        if (shape == null) return;
        Shape fixed = WgChunkCache.fix(shape);
        if (fixed == null) {
            say("Couldn't fix that automatically. Nudge the orange edge one block inwards.");
            return;
        }
        if (fixed == shape) return;
        int moved = 0;
        for (int i = 0; i < shape.points().size(); i++) if (!shape.points().get(i).equals(fixed.points().get(i))) moved++;
        record();
        shape = fixed;
        edited(true);
        say("Moved " + moved + (moved == 1 ? " corner" : " corners") + " one block off a chunk line. Every block is protected now.");
    }

    public List<Messages.Clash> clashes() {
        return serverClashes.isEmpty() ? liveClashes : serverClashes;
    }

    public boolean synced() {
        return shape != null && shape.equals(confirmed);
    }

    public String note() {
        return note != null && System.currentTimeMillis() - noteAt < 8000 ? note : null;
    }

    public boolean isNeighbour(Messages.Region r) {
        return (editingId == null || !editingId.equalsIgnoreCase(r.id())) && Neighbours.isNeighbour(myPriority, r.priority(), r.border());
    }

    /** Set by the HUD each frame: the region whose overlay label is under the crosshair, or null. */
    public void setLabelHover(String id) {
        labelHover = id;
    }

    public int drawMinY() { return ToolClient.get().worldMinY(); }
    public int drawMaxY() { return ToolClient.get().worldMaxY(); }

    /** True while the tool should keep clicks from breaking or using blocks. */
    public boolean consumesInput() {
        return active && ToolClient.get().allowed() && Minecraft.getInstance().screen == null;
    }

    // ---- turning on and off -------------------------------------------------------------------

    public void toggle() {
        ToolClient c = ToolClient.get();
        if (!c.welcomed()) {
            say("This server doesn't have the Pintland Region Tool plugin.");
            return;
        }
        if (!c.allowed()) {
            say("You don't have permission to use the region tool here.");
            return;
        }
        active = !active;
        leftWas = rightWas = true; // a click already held down doesn't count
        if (active) {
            c.requestRegions(true);
            refreshNeighbours();
        } else {
            drag = Drag.NONE;
            hover = null;
            hoverRegion = null;
        }
    }

    void reset() {
        active = false;
        shape = null;
        draft = null;
        drag = Drag.NONE;
        hover = null;
        hoverRegion = null;
        editingId = null;
        myPriority = 0;
        confirmed = null;
        serverClashes = List.of();
        liveClashes = List.of();
        history.clear();
        note = null;
    }

    void onWorldChanged() {
        boolean was = active;
        reset();
        active = was;
    }

    // ---- every frame: pointing and dragging ---------------------------------------------------

    void frame(Minecraft mc, float partial) {
        if (!active || mc.player == null || mc.level == null || !ToolClient.get().allowed()) {
            hover = null;
            hoverRegion = null;
            return;
        }
        EditorScreen editor = mc.screen instanceof EditorScreen e ? e : null;
        Vec3 eye = mc.player.getEyePosition(partial), look = mc.player.getViewVector(partial);
        Ray ray = new Ray(new V3(eye.x, eye.y, eye.z), new V3(look.x, look.y, look.z));
        boolean overPanel = false;
        if (editor != null) {
            Ray cursor = editor.cursorRay(); // null while the cursor is over a panel
            if (cursor != null) ray = cursor;
            else overPanel = true;
        }
        Vec3 from = new Vec3(ray.origin().x(), ray.origin().y(), ray.origin().z());
        Vec3 dir = new Vec3(ray.dir().x(), ray.dir().y(), ray.dir().z());
        BlockHitResult bh = mc.level.clip(new ClipContext(from, from.add(dir.scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        hoverBlock = bh.getType() == HitResult.Type.BLOCK && !overPanel ? bh.getBlockPos() : null;

        if (mc.screen != null && editor == null && autoLeft == null) {
            leftWas = rightWas = true; // a click that closes a screen must not land in the world
            return;
        }
        if (overPanel && drag == Drag.NONE) {
            hover = null;
            hoverRegion = null;
            leftWas = editorLeft;
            return;
        }
        boolean left = autoLeft != null ? autoLeft : editor != null ? editorLeft : mc.mouseHandler.isLeftPressed();
        boolean right = autoRight != null ? autoRight : editor == null && mc.mouseHandler.isRightPressed();

        if (drag != Drag.NONE) {
            updateDrag(ray);
        } else {
            updateHover(ray);
        }
        if (left && !leftWas) onLeftDown(ray);
        if (!left && leftWas) onLeftUp();
        if (right && !rightWas) onRightDown();
        leftWas = left;
        rightWas = right;
    }

    private void updateHover(Ray ray) {
        hover = null;
        hoverRegion = null;
        if (draft != null) {
            hover = Picking.pickVertices(draft, drawMinY(), drawMaxY(), ray, REACH);
        } else if (shape != null) {
            hover = tool == Tool.PICK ? null : Picking.pick(shape, ray, REACH);
            if (hover == null && moving() && tool != Tool.PICK) hover = Picking.pickBody(shape, ray, REACH);
        }
        if (hover == null && (overlay || highlightAll || tool == Tool.PICK)) {
            double best = Double.MAX_VALUE;
            for (Messages.Region r : ToolClient.get().regions()) {
                if (labelHover != null && labelHover.equalsIgnoreCase(r.id())) {
                    hoverRegion = r;
                    break;
                }
                Shape outline = r.shape().toPolygon(); // a box is grabbed by its corner pillars too
                Picking.Handle h = Picking.pickVertices(outline.points(), r.shape().minY(), r.shape().maxY(), ray, REACH);
                if (h != null && h.t() < best) {
                    best = h.t();
                    hoverRegion = r;
                }
            }
        }
    }

    /** Alt held, or the Move tool picked. */
    private boolean moving() {
        return tool == Tool.MOVE || Keys.MOVE.isDown();
    }

    private void onLeftDown(Ray ray) {
        if (tool == Tool.PICK) {
            if (hoverRegion != null) loadRegion(hoverRegion);
            else say("Point at a region's corner or label to load it.");
            return;
        }
        if (moving() && shape != null && draft == null) {
            Picking.Handle h = hover != null ? hover : Picking.pickBody(shape, ray, REACH);
            if (h != null) {
                startDrag(Drag.MOVE, h, h.face());
                return;
            }
        }
        if (draft != null) {
            if (hover != null && hover.kind() == Picking.Kind.VERTEX && hover.index() == 0 && draft.size() >= 3) {
                closeDraft();
            } else if (hoverBlock != null) {
                Col c = snap(new Col(hoverBlock.getX(), hoverBlock.getZ()));
                if (!draft.isEmpty() && draft.get(draft.size() - 1).equals(c)) return;
                record();
                List<Col> next = new ArrayList<>(draft);
                next.add(c);
                draft = next;
            }
            return;
        }
        if (shape != null && hover != null) {
            switch (hover.kind()) {
                case FACE -> startDrag(Drag.FACE, hover, hover.face());
                case TOP -> startDrag(Drag.FACE, hover, Face.UP);
                case BOTTOM -> startDrag(Drag.FACE, hover, Face.DOWN);
                case VERTEX -> {
                    dragVertex = hover.index();
                    startDrag(Drag.VERTEX, hover, null);
                }
                case EDGE -> {
                    // a new corner halfway along the edge, picked up straight away
                    State before = state();
                    V3 mid = Picking.edgeMid(shape.points(), hover.index());
                    Col c = snap(new Col((int) Math.floor(mid.x()), (int) Math.floor(mid.z())));
                    shape = shape.withPoints(Edits.insertAfter(shape.points(), hover.index(), c));
                    dragVertex = hover.index() + 1;
                    startDrag(Drag.VERTEX, hover, null);
                    dragBefore = before;
                    edited(false);
                }
                default -> { }
            }
            return;
        }
        if (hoverRegion != null) {
            loadRegion(hoverRegion);
            return;
        }
        if (hoverBlock == null || tool == Tool.MOVE) return;
        if (mode == Mode.POLYGON) {
            record();
            shape = null;
            draft = new ArrayList<>(List.of(snap(new Col(hoverBlock.getX(), hoverBlock.getZ()))));
            draftY = hoverBlock.getY() + 1;
            serverClashes = List.of();
            liveClashes = List.of();
        } else {
            State before = state();
            boxAnchor = hoverBlock;
            shape = Shape.cuboid(boxAnchor.getX(), boxAnchor.getY(), boxAnchor.getZ(), boxAnchor.getX(), boxAnchor.getY(), boxAnchor.getZ());
            startDrag(Drag.BOX_DRAW, null, null);
            dragBefore = before;
        }
    }

    private void startDrag(Drag kind, Picking.Handle h, Face face) {
        drag = kind;
        dragHandle = h;
        dragFace = face;
        grab = h == null ? null : h.point();
        dragStart = shape;
        dragBefore = state();
    }

    private void updateDrag(Ray ray) {
        Shape before = shape;
        int lo = drawMinY(), hi = drawMaxY();
        switch (drag) {
            case BOX_DRAW -> {
                if (hoverBlock != null) {
                    shape = Shape.cuboid(boxAnchor.getX(), boxAnchor.getY(), boxAnchor.getZ(), hoverBlock.getX(), hoverBlock.getY(), hoverBlock.getZ());
                }
            }
            case FACE -> {
                double along = ray.closestOnLine(grab, dragFace.normal());
                if (!Double.isNaN(along)) {
                    int edge = (int) Math.round(grab.get(dragFace.axis) + (dragFace.max ? along : -along));
                    shape = Snapper.snapBoxFace(dragStart, dragFace, edge, neighbourPrints, Snapper.DEFAULT_RADIUS, lo, hi);
                }
            }
            case VERTEX -> {
                Col c = Edits.columnAt(ray, grab.y(), REACH);
                if (c != null) shape = dragStart.withPoints(Edits.setPoint(dragStart.points(), dragVertex, snap(c)));
            }
            case MOVE -> shape = Edits.dragMove(dragStart, dragFace, grab, ray, REACH, lo, hi);
            default -> { }
        }
        hover = dragHandle;
        if (!Objects.equals(before, shape)) edited(false);
    }

    private void onLeftUp() {
        if (drag == Drag.NONE) return;
        drag = Drag.NONE;
        if (!state().equals(dragBefore)) history.record(dragBefore);
        edited(true);
    }

    /** A right click that wasn't a drag to look around (the editor sends these). */
    public void rightClick() {
        onRightDown();
    }

    private void onRightDown() {
        if (draft == null) return;
        if (draft.size() >= 3) {
            closeDraft();
        } else {
            record();
            draft = null;
            say("Polygon cancelled. A polygon needs at least 3 corners.");
        }
    }

    private void closeDraft() {
        record();
        shape = Shape.polygon(draft, drawMinY(), drawMaxY());
        draft = null;
        edited(true);
        say("Polygon closed: " + shape.points().size() + " corners, bottom to top of the world. Drag the top or bottom to change the height.");
    }

    private Col snap(Col c) {
        return Snapper.snap(c, neighbourPrints, Snapper.DEFAULT_RADIUS);
    }

    // ---- every tick: keys ---------------------------------------------------------------------

    void tick(Minecraft mc) {
        while (Keys.TOGGLE.consumeClick()) {
            if (mc.screen == null) openEditor();
        }
        if (!active || !ToolClient.get().allowed()) {
            Keys.drain();
            if (active && ToolClient.get().welcomed()) active = false; // permission taken away
            return;
        }
        if (mc.screen != null || mc.player == null) return;
        ToolClient.get().requestRegions(false);
        while (Keys.MODE.consumeClick()) switchMode();
        while (Keys.UNDO.consumeClick()) if (Keys.ctrlDown()) undo();
        while (Keys.REDO.consumeClick()) if (Keys.ctrlDown()) redo();
        while (Keys.SEND.consumeClick()) send();
        while (Keys.DEFINE.consumeClick()) openDefine();
        while (Keys.DELETE.consumeClick()) deletePoint();
        while (Keys.OVERLAY.consumeClick()) {
            overlay = !overlay;
            if (overlay) ToolClient.get().requestRegions(true);
            say(overlay ? "Showing regions near you. Orange ones are neighbours your region must not touch." : "Region overlay off.");
        }
        while (Keys.NEIGHBOUR.consumeClick()) cycleNeighbour();
        while (Keys.HIGHLIGHT.consumeClick()) toggleHighlightAll();
        Direction facing = mc.player.getDirection();
        while (Keys.FORWARD.consumeClick()) nudge(facing.getStepX(), 0, facing.getStepZ());
        while (Keys.BACK.consumeClick()) nudge(-facing.getStepX(), 0, -facing.getStepZ());
        while (Keys.LEFT.consumeClick()) nudge(facing.getCounterClockWise().getStepX(), 0, facing.getCounterClockWise().getStepZ());
        while (Keys.RIGHT.consumeClick()) nudge(facing.getClockWise().getStepX(), 0, facing.getClockWise().getStepZ());
        while (Keys.UP.consumeClick()) nudge(0, 1, 0);
        while (Keys.DOWN.consumeClick()) nudge(0, -1, 0);
    }

    /** Opens the editor (turning the tool on first if needed). */
    public void openEditor() {
        if (!active) toggle();
        if (active) Minecraft.getInstance().setScreen(new EditorScreen());
    }

    /** Leaves the editor and turns the tool off. */
    public void turnOff() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof EditorScreen) mc.setScreen(null);
        if (active) toggle();
    }

    /** Leaves the editor but keeps the tool on, aiming with the crosshair like the rest of the game. */
    public void crosshairMode() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof EditorScreen) mc.setScreen(null);
        say("Crosshair mode. Press " + Keys.TOGGLE.getTranslatedKeyMessage().getString() + " to bring the editor back.");
    }

    public void setTool(Tool t) {
        tool = t;
        if (t == Tool.POLYGON) setMode(Mode.POLYGON);
        if (t == Tool.BOX) setMode(Mode.BOX);
        if (t == Tool.PICK) say("Pick: click a region's corner or label to load it for editing.");
        if (t == Tool.MOVE) say("Move: drag the shape to move it. Grab the top or bottom to move it up or down.");
    }

    public void setEditorLeft(boolean down) {
        editorLeft = down;
    }

    public void toggleOverlay() {
        overlay = !overlay;
        if (overlay) ToolClient.get().requestRegions(true);
    }

    public void toggleHighlightAll() {
        highlightAll = !highlightAll;
        if (highlightAll) {
            ToolClient.get().requestRegions(true);
            int n = ToolClient.get().regions().size();
            say(n == 0 ? "Highlighting regions. None within " + ToolClient.REGION_RADIUS + " blocks yet."
                    : "Highlighting all " + n + " regions nearby, each in its own colour. The list on the right is the key.");
        } else {
            say("Region highlights off.");
        }
    }

    public void toggleSeeThrough() {
        seeThrough = !seeThrough;
    }

    /** Clears the selection (undo brings it back). */
    public void clear() {
        if (shape == null && draft == null) return;
        record();
        shape = null;
        draft = null;
        editingId = null;
        edited(true);
        say("Selection cleared.");
    }

    /** Brings your current WorldEdit selection into the tool. */
    public void loadFromWorldEdit() {
        if (confirmed == null) {
            say("You have no WorldEdit selection the tool can show.");
            return;
        }
        record();
        shape = confirmed;
        draft = null;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        edited(true);
        say("Loaded your WorldEdit selection.");
    }

    /** Removes the corner you point at, or the last one while drawing. */
    public void removeCorner() {
        deletePoint();
    }

    /** Steps a region's neighbour setting: auto, always, never. */
    public void cycleBorder(Messages.Region r) {
        Messages.Region was = hoverRegion;
        hoverRegion = r;
        cycleNeighbour();
        hoverRegion = was;
    }

    /** Handles the tool's keys while the editor is open (it gets key events, not key bindings). */
    public boolean editorKey(net.minecraft.client.input.KeyEvent e) {
        Minecraft mc = Minecraft.getInstance();
        boolean ctrl = (e.modifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL) != 0;
        if (Keys.MODE.matches(e)) switchMode();
        else if (Keys.UNDO.matches(e) && ctrl) undo();
        else if (Keys.REDO.matches(e) && ctrl) redo();
        else if (Keys.SEND.matches(e)) send();
        else if (Keys.DELETE.matches(e)) deletePoint();
        else if (Keys.OVERLAY.matches(e)) toggleOverlay();
        else if (Keys.NEIGHBOUR.matches(e)) cycleNeighbour();
        else if (Keys.HIGHLIGHT.matches(e)) toggleHighlightAll();
        else if (mc.player != null && (Keys.FORWARD.matches(e) || Keys.BACK.matches(e) || Keys.LEFT.matches(e)
                || Keys.RIGHT.matches(e) || Keys.UP.matches(e) || Keys.DOWN.matches(e))) {
            Direction f = mc.player.getDirection();
            if (Keys.FORWARD.matches(e)) nudge(f.getStepX(), 0, f.getStepZ());
            else if (Keys.BACK.matches(e)) nudge(-f.getStepX(), 0, -f.getStepZ());
            else if (Keys.LEFT.matches(e)) nudge(f.getCounterClockWise().getStepX(), 0, f.getCounterClockWise().getStepZ());
            else if (Keys.RIGHT.matches(e)) nudge(f.getClockWise().getStepX(), 0, f.getClockWise().getStepZ());
            else if (Keys.UP.matches(e)) nudge(0, 1, 0);
            else nudge(0, -1, 0);
        } else {
            return false;
        }
        return true;
    }

    public void switchMode() {
        record();
        mode = mode == Mode.POLYGON ? Mode.BOX : Mode.POLYGON;
        if (tool == Tool.POLYGON || tool == Tool.BOX) tool = mode == Mode.BOX ? Tool.BOX : Tool.POLYGON;
        if (draft != null) {
            draft = null;
        } else if (shape != null) {
            shape = mode == Mode.BOX ? shape.toCuboid() : shape.toPolygon();
            edited(true);
        }
        say(mode == Mode.BOX ? "Box mode: click a block and drag to another." : "Polygon mode: click blocks to place corners, click the first corner to close.");
    }

    public void undo() {
        State prev = history.undo(state());
        if (prev != null) apply(prev);
        else say("Nothing to undo.");
    }

    public void redo() {
        State next = history.redo(state());
        if (next != null) apply(next);
        else say("Nothing to redo.");
    }

    public void send() {
        if (draft != null) {
            say("Finish the polygon first: click the first corner, or right-click.");
        } else if (shape == null) {
            say("Nothing selected yet.");
        } else {
            ToolClient.get().sendSelection(shape);
            say("Sending to WorldEdit...");
        }
    }

    void openDefine() {
        if (draft != null) {
            say("Finish the polygon first: click the first corner, or right-click.");
        } else if (shape == null) {
            say("Select something first.");
        } else {
            Minecraft.getInstance().setScreen(new DefineScreen(this));
        }
    }

    /** Called by the Define prompt. The priority decides which regions count as neighbours. */
    public void define(String id, boolean redefine, Integer priority) {
        if (shape == null) return;
        editingId = id;
        if (priority != null) myPriority = priority;
        refreshNeighbours();
        edited(true);
        ToolClient.get().sendDefine(id, redefine, priority, shape);
        say((redefine ? "Redefining " : "Defining ") + id + "...");
    }

    /** The priority a new region would get, for the prompt. Changing it here re-checks overlaps. */
    public void previewPriority(int priority) {
        if (priority == myPriority) return;
        myPriority = priority;
        refreshNeighbours();
        edited(true);
    }

    private void deletePoint() {
        if (draft != null && !draft.isEmpty()) {
            record();
            List<Col> next = new ArrayList<>(draft);
            next.remove(next.size() - 1);
            draft = next.isEmpty() ? null : next;
        } else if (shape != null && shape.isPolygon() && hover != null && hover.kind() == Picking.Kind.VERTEX) {
            if (shape.points().size() <= 3) {
                say("A polygon needs at least 3 corners.");
                return;
            }
            record();
            shape = shape.withPoints(Edits.removePoint(shape.points(), hover.index()));
            hover = null;
            edited(true);
        }
    }

    private void nudge(int dx, int dy, int dz) {
        if (draft != null) return;
        if (shape == null) return;
        Picking.Handle h = hover;
        record();
        Face face = h == null ? null : switch (h.kind()) {
            case FACE -> h.face();
            case TOP -> Face.UP;
            case BOTTOM -> Face.DOWN;
            default -> null;
        };
        int lo = drawMinY(), hi = drawMaxY();
        if (face != null && face.normal().dot(new V3(dx, dy, dz)) != 0) {
            int blocks = (int) Math.round(face.normal().dot(new V3(dx, dy, dz)));
            shape = Edits.nudgeFace(shape, face, blocks, lo, hi);
        } else if (h != null && h.kind() == Picking.Kind.VERTEX && dy == 0 && shape.isPolygon()) {
            shape = shape.withPoints(Edits.setPoint(shape.points(), h.index(), shape.points().get(h.index()).plus(dx, dz)));
        } else {
            shape = Edits.moveClamped(shape, dx, dy, dz, lo, hi);
        }
        edited(true);
    }

    /** Scroll over a face to push it out or pull it in. Returns false to let the hotbar have the scroll. */
    public boolean onScroll(double amount) {
        if (!(consumesInput() || (active && inEditor())) || hover == null || shape == null || amount == 0) return false;
        Face face = switch (hover.kind()) {
            case FACE -> hover.face();
            case TOP -> Face.UP;
            case BOTTOM -> Face.DOWN;
            default -> null;
        };
        if (face == null) return false;
        record();
        shape = Edits.nudgeFace(shape, face, amount > 0 ? 1 : -1, drawMinY(), drawMaxY());
        edited(true);
        return true;
    }

    private void cycleNeighbour() {
        Messages.Region r = hoverRegion;
        if (r == null) {
            say("Point at a region's corner or label first (press O to show regions).");
            return;
        }
        String next = switch (Neighbours.normalise(r.border())) {
            case Neighbours.AUTO -> Neighbours.ON;
            case Neighbours.ON -> Neighbours.OFF;
            default -> Neighbours.AUTO;
        };
        ToolClient.get().sendBorder(r.id(), next);
        say(r.id() + ": " + switch (next) {
            case Neighbours.ON -> "always a neighbour now, whatever its priority.";
            case Neighbours.OFF -> "never a neighbour now. Your region may overlap it.";
            default -> "a neighbour only when its priority matches yours (" + myPriority + ").";
        });
    }

    /** Dev autopilot only: puts a ready-made shape in the tool as a new region at priority 0. */
    void testLoad(Shape s) {
        record();
        shape = s;
        draft = null;
        mode = s.isCuboid() ? Mode.BOX : Mode.POLYGON;
        editingId = null;
        myPriority = 0;
        refreshNeighbours();
        edited(true);
    }

    public void loadRegion(Messages.Region r) {
        record();
        shape = r.shape();
        draft = null;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        editingId = r.id();
        myPriority = r.priority();
        refreshNeighbours();
        edited(true);
        say("Loaded " + r.id() + ". Change it, then press B and pick Redefine.");
    }

    // ---- from the server ----------------------------------------------------------------------

    void onServerSelection(Messages.Selection sel) {
        if ("tool".equals(sel.source())) {
            confirmed = sel.shape();
            if (Objects.equals(sel.shape(), shape)) say("Done: this is now your WorldEdit selection.");
            return;
        }
        if (sel.shape() == null) {
            if (sel.note() != null) say(sel.note());
            return;
        }
        confirmed = sel.shape();
        if (sel.shape().equals(shape) || drag != Drag.NONE) return;
        record();
        shape = sel.shape();
        draft = null;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        edited(true);
        if (active) say("Picked up your WorldEdit selection.");
    }

    void onRegionsChanged() {
        recheckOverlap();
        DevAutopilot.regionsArrived();
    }

    void onResult(Messages.Result r) {
        switch (r.status()) {
            case "overlap" -> serverClashes = r.clashes() == null ? List.of() : r.clashes();
            case "ok" -> {
                serverClashes = List.of();
                editingId = r.regionId();
                myPriority = r.priority();
                confirmed = shape;
                refreshNeighbours();
            }
            default -> serverClashes = List.of();
        }
        say(r.message());
    }

    // ---- bookkeeping --------------------------------------------------------------------------

    private State state() {
        return new State(mode, shape, draft == null ? null : List.copyOf(draft));
    }

    private void record() {
        history.record(state());
    }

    private void apply(State s) {
        mode = s.mode();
        shape = s.shape();
        draft = s.draft() == null ? null : new ArrayList<>(s.draft());
        drag = Drag.NONE;
        edited(true);
    }

    private void refreshNeighbours() {
        Shape forY = shape != null ? shape : Shape.cuboid(0, drawMinY(), 0, 0, drawMaxY(), 0);
        neighbours = Neighbours.of(ToolClient.get().regions(), editingId, myPriority, forY);
        List<Footprint> prints = new ArrayList<>(neighbours.size());
        for (Messages.Region r : neighbours) prints.add(new Footprint(r.shape()));
        neighbourPrints = prints;
    }

    /**
     * After any change: the server's old overlap answer no longer applies, and the live overlap check
     * runs again in the background (throttled while dragging).
     */
    private void edited(boolean finished) {
        if (!finished) {
            long now = System.currentTimeMillis();
            if (now - overlapAt < 120) return;
            overlapAt = now;
        }
        serverClashes = List.of();
        recheckOverlap();
    }

    private void recheckOverlap() {
        refreshNeighbours();
        Shape s = shape;
        List<Messages.Region> n = neighbours;
        int gen = overlapGen.incrementAndGet();
        if (s == null) {
            liveClashes = List.of();
            chunkMisses = List.of();
            return;
        }
        overlapWorker.submit(() -> {
            List<Messages.Clash> found = n.isEmpty() ? List.of() : Neighbours.clashes(s, n, Protocol.MAX_OVERLAP_SAMPLES);
            List<Col> misses = WgChunkCache.missed(s);
            if (overlapGen.get() == gen) {
                liveClashes = found;
                chunkMisses = misses;
            }
        });
    }

    void say(String msg) {
        note = msg;
        noteAt = System.currentTimeMillis();
    }

    // ---- autopilot helpers (dev test run only) ------------------------------------------------

    void setMode(Mode m) {
        if (mode != m) switchMode();
    }

    /** True while the editor is open, so scroll and keys go to the tool there. */
    private static boolean inEditor() {
        return Minecraft.getInstance().screen instanceof EditorScreen;
    }

    void setOverlay(boolean on) {
        overlay = on;
    }

    void forceActive() {
        if (!active) toggle();
    }

    List<Messages.Clash> liveClashes() {
        return liveClashes;
    }

    /** The height a corner drag runs at (where its pillar was grabbed), or NaN when not dragging one. */
    double grabY() {
        return drag == Drag.VERTEX && grab != null ? grab.y() : Double.NaN;
    }

    void autoCycleNeighbour() {
        cycleNeighbour();
    }
}
