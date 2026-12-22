package com.pintland.regiontool.client;

import com.pintland.regiontool.client.render.Ground;
import com.pintland.regiontool.client.screen.DefineScreen;
import com.pintland.regiontool.client.screen.EditorScreen;
import com.pintland.regiontool.common.arena.ArenaRules;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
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
     * handles); Move drags the whole shape wherever you grab it; Height sets floors and ceilings; Pick
     * loads an existing region.
     */
    public enum Tool { POLYGON, BOX, MOVE, HEIGHT, PICK }

    enum Drag { NONE, BOX_DRAW, FACE, VERTEX, WALL, HEIGHT, MOVE }

    /** Everything undo and redo bring back. */
    record State(Mode mode, Shape shape, List<Col> draft, List<Shape> others, int part, Map<String, Boolean> settled,
                 String id, int priority, ArenaForm form) {}

    /** How far the crosshair reaches, in blocks. Long, like Axiom, so far corners can be clicked. */
    public static final double REACH = 384;

    private boolean active;
    private Mode mode = Mode.POLYGON;
    private Tool tool = Tool.POLYGON;
    private boolean seeThrough = true;
    private boolean highlightAll;
    private boolean snapping = true;
    private Shape shape;
    /** The town's other parts, and where the one being edited ({@code shape}) belongs among them. */
    private List<Shape> others = List.of();
    private int part;
    /** Who keeps the blocks two towns would share: region id to true (this town) or false (the other one). */
    private Map<String, Boolean> settled = Map.of();
    /** Height editing: every corner together, or only {@code corner}. */
    private boolean allCorners = true;
    private int corner = -1;
    /** Heights the next polygon gets; null means the world's limit. */
    private Integer nextBottom, nextTop;
    private List<Col> draft; // a polygon still being drawn, null when not drawing
    private int draftY; // height the unfinished outline is drawn at: the top of the first block clicked
    private History<State> history = new History<>(200);

    /**
     * Everything that belongs to one drawing. There are two, one for real regions and one for play areas. The
     * one you are working on lives in the fields of this class; the other waits here until you switch.
     */
    private static final class Sketch {
        Mode mode = Mode.POLYGON;
        Shape shape;
        List<Shape> others = List.of();
        int part;
        Map<String, Boolean> settled = Map.of();
        boolean allCorners = true;
        int corner = -1;
        Integer nextBottom, nextTop;
        List<Col> draft;
        int draftY;
        History<State> history = new History<>(200);
        String editingId;
        int myPriority;
        List<Messages.Clash> serverClashes = List.of();
        ArenaForm form;
    }

    private boolean arenaMode;
    private Sketch away = blankArena();
    /** What the panel holds about the play area being drawn. Null while drawing real regions. */
    private ArenaForm form;
    private int lastKey;
    /** The play areas loaded or saved here, as the server has them, by {@link ArenaForm#key()}. */
    private final Map<Integer, Messages.Arena> saved = new HashMap<>();
    /** Those whose town was picked by hand, so it isn't filled in any more. */
    private final Set<Integer> townPicked = new HashSet<>();
    private final StandCheck standing = new StandCheck();
    private Messages.Arena hoverArena;
    /** Play areas mode: the real region picked to be copied. */
    private String pickedRegion;

    // pointing
    private Picking.Handle hover;
    private int hoverPart = -1; // a corner of another part is under the pointer: click to edit that part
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
    private Col dragFrom; // the column pointed at when a corner was picked up
    private boolean dragByBlock;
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
    public boolean snapping() { return snapping; }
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

    public boolean allCorners() { return allCorners; }
    public int corner() { return shape != null && corner < Picking.corners(shape) ? corner : -1; }
    public int part() { return part; }
    public int hoverPart() { return hoverPart; }
    public List<Shape> others() { return others; }
    public Map<String, Boolean> settled() { return settled; }

    /** Every part of the town, in order, the one being edited included (when there is one). */
    public List<Shape> parts() {
        List<Shape> all = new ArrayList<>(others);
        if (shape != null) all.add(Math.min(part, all.size()), shape);
        return all;
    }

    /** True for a town WorldGuard can't write down by itself, so the plugin has to keep its shape. */
    public boolean shaped() {
        return !others.isEmpty() || shape != null && shape.isUneven() || settled.containsValue(false);
    }

    public int nextBottom() { return nextBottom == null ? drawMinY() : Math.max(drawMinY(), Math.min(drawMaxY(), nextBottom)); }
    public int nextTop() { return nextTop == null ? drawMaxY() : Math.max(nextBottom(), Math.min(drawMaxY(), nextTop)); }

    public List<Col> chunkMisses() {
        return arenaMode ? List.of() : chunkMisses;
    }

    /** Pulls edges off the chunk lines WorldGuard skips. Undo brings the old shape back. */
    public void fixChunkLines() {
        if (shape == null || arenaMode) return;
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
        if (arenaMode) return List.of(); // play areas may overlap anything
        return serverClashes.isEmpty() ? liveClashes : serverClashes;
    }

    public boolean synced() {
        return !arenaMode && shape != null && !shaped() && shape.equals(confirmed);
    }

    public String note() {
        return note != null && System.currentTimeMillis() - noteAt < 8000 ? note : null;
    }

    public boolean isNeighbour(Messages.Region r) {
        return !arenaMode && (editingId == null || !editingId.equalsIgnoreCase(r.id())) && Neighbours.isNeighbour(myPriority, r.priority(), r.border());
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
            if (arenaMode) c.requestArenas(true);
            refreshNeighbours();
        } else {
            drag = Drag.NONE;
            hover = null;
            hoverArena = null;
            hoverRegion = null;
        }
    }

    void reset() {
        if (arenaMode) {
            swap();
            arenaMode = false;
        }
        saved.clear();
        townPicked.clear();
        away = blankArena();
        hoverArena = null;
        pickedRegion = null;
        active = false;
        shape = null;
        draft = null;
        others = List.of();
        part = 0;
        settled = Map.of();
        corner = -1;
        nextBottom = nextTop = null;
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
        boolean was = active, arenas = arenaMode;
        reset();
        active = was;
        if (arenas) {
            swap();
            arenaMode = true;
        }
    }

    // ---- every frame: pointing and dragging ---------------------------------------------------

    void frame(Minecraft mc, float partial) {
        if (!active || mc.player == null || mc.level == null || !ToolClient.get().allowed()) {
            hoverArena = null;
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
            hoverArena = null;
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
        hoverArena = null;
        hoverPart = -1;
        if (draft != null) {
            hover = Picking.pickVertices(draft, drawMinY(), drawMaxY(), ray, REACH);
        } else if (shape != null && tool == Tool.HEIGHT) {
            hover = Picking.pickHeights(shape.toPolygon(), ray, REACH);
            if (hover == null) hover = Picking.pickCorner(shape, ray, REACH, Picking.CORNER_REACH);
        } else if (shape != null && tool != Tool.PICK) {
            hover = Picking.pick(shape, ray, REACH, ground(shape));
            // the ground in front of a wall is what is being pointed at, not the wall behind it
            if (hover != null && hover.kind() == Picking.Kind.SIDE && hoverBlock != null && !moving()
                    && new V3(hoverBlock.getX() + 0.5, hoverBlock.getY() + 0.5, hoverBlock.getZ() + 0.5).sub(ray.origin()).length() < hover.t()) {
                hover = null;
            }
            if (hover == null && moving()) hover = Picking.pickBody(shape, ray, REACH);
        }
        if (hover == null && draft == null && shape != null && tool != Tool.PICK) {
            double best = Double.MAX_VALUE;
            for (int i = 0; i < others.size(); i++) {
                Picking.Handle h = Picking.pickCorner(others.get(i), ray, REACH, Picking.CORNER_REACH);
                if (h != null && h.t() < best) {
                    best = h.t();
                    hoverPart = i < part ? i : i + 1;
                }
            }
        }
        if (arenaMode) {
            if (hover == null && hoverPart < 0 && draft == null) hoverSaved(ray);
        } else if (hover == null && hoverPart < 0 && draft == null && (overlay || highlightAll || tool == Tool.PICK)) {
            double reach = tool == Tool.PICK ? 2 * Picking.CORNER_REACH : Picking.CORNER_REACH, best = Double.MAX_VALUE;
            for (Messages.Region r : ToolClient.get().regions()) {
                if (labelHover != null && labelHover.equalsIgnoreCase(r.id())) {
                    hoverRegion = r;
                    break;
                }
                for (Shape p : r.parts()) {
                    Picking.Handle h = Picking.pickCorner(p, ray, REACH, reach);
                    if (h != null && h.t() < best) {
                        best = h.t();
                        hoverRegion = r;
                    }
                }
            }
        }
    }

    /** The ground's height at each corner, since a border line is drawn along it. */
    private static double[] ground(Shape s) {
        double[] out = new double[Picking.corners(s)];
        List<Col> pts = s.toPolygon().points();
        for (int i = 0; i < out.length; i++) out[i] = Ground.y(pts.get(i).x(), pts.get(i).z());
        return out;
    }

    /** Alt held, or the Move tool picked. */
    private boolean moving() {
        return tool == Tool.MOVE || Keys.MOVE.isDown();
    }

    private void onLeftDown(Ray ray) {
        if (tool == Tool.PICK) {
            if (!openHovered()) say(arenaMode ? "Point at a play area's corner or name to load it." : "Point at a region's corner or label to load it.");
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
        if (hoverPart >= 0) {
            selectPart(hoverPart);
            return;
        }
        if (shape != null && hover != null) {
            switch (hover.kind()) {
                case SIDE -> startDrag(Drag.WALL, hover, null);
                case HIGH, LOW -> {
                    corner = hover.index();
                    startDrag(Drag.HEIGHT, hover, null);
                }
                case FACE -> startDrag(Drag.FACE, hover, hover.face());
                case TOP -> startDrag(Drag.FACE, hover, Face.UP);
                case BOTTOM -> startDrag(Drag.FACE, hover, Face.DOWN);
                case VERTEX -> {
                    corner = hover.index();
                    if (tool == Tool.HEIGHT) {
                        allCorners = false;
                        say("Corner " + (corner + 1) + " picked. Drag its handles or type its heights on the right.");
                        return;
                    }
                    pickUpCorner(hover.index(), ray);
                }
                case EDGE -> {
                    // a new corner where the border was clicked (or halfway along, on the diamond), picked up
                    // straight away. A box becomes a polygon.
                    State before = state();
                    V3 spot = hover.face() != null ? Picking.edgeMid(shape.points(), hover.index()) : hover.point();
                    Col c = snap(Picking.borderCol(shape, spot));
                    if (shape.toPolygon().points().contains(c)) return; // right on an existing corner
                    boolean wasBox = shape.isCuboid();
                    shape = shape.insertCorner(hover.index(), c);
                    corner = hover.index() + 1;
                    pickUpCorner(corner, ray);
                    dragBefore = before;
                    edited(false);
                    if (wasBox) say("The box is a polygon now. Drag the new corner where you want it.");
                }
                default -> { }
            }
            return;
        }
        if (openHovered()) return;
        if (hoverBlock == null || tool == Tool.MOVE || tool == Tool.HEIGHT) return;
        if (mode == Mode.POLYGON) {
            record();
            nextArena();
            shape = null;
            draft = new ArrayList<>(List.of(snap(new Col(hoverBlock.getX(), hoverBlock.getZ()))));
            draftY = hoverBlock.getY() + 1;
            serverClashes = List.of();
            liveClashes = List.of();
        } else {
            State before = state();
            nextArena();
            boxAnchor = hoverBlock;
            shape = Shape.cuboid(boxAnchor.getX(), boxAnchor.getY(), boxAnchor.getZ(), boxAnchor.getX(), boxAnchor.getY(), boxAnchor.getZ());
            startDrag(Drag.BOX_DRAW, null, null);
            dragBefore = before;
        }
    }

    private void pickUpCorner(int i, Ray ray) {
        dragVertex = i;
        startDrag(Drag.VERTEX, hover, null);
        // seen almost level, a flat plane at the grabbed height would fling the corner about: follow the
        // block being pointed at instead
        dragByBlock = hoverBlock != null && Math.abs(grab.y() - ray.origin().y()) < 0.12 * hover.t();
        dragFrom = dragCol(ray);
    }

    private Col dragCol(Ray ray) {
        if (dragByBlock) return hoverBlock == null ? null : new Col(hoverBlock.getX(), hoverBlock.getZ());
        return Edits.columnAt(ray, grab.y(), REACH);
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
                Col now = dragCol(ray);
                if (dragFrom == null) dragFrom = now;
                if (now != null && !now.equals(dragFrom)) {
                    Col at = dragStart.toPolygon().points().get(dragVertex);
                    Col c = snap(at.plus(now.x() - dragFrom.x(), now.z() - dragFrom.z()));
                    shape = dragStart.isCuboid() ? Edits.moveBoxCorner(dragStart, dragVertex, c)
                            : dragStart.withPoints(Edits.setPoint(dragStart.points(), dragVertex, c));
                } else if (now != null) {
                    shape = dragStart;
                }
            }
            case WALL -> {
                double[] n = Edits.wallNormal(dragStart.points(), dragHandle.index());
                double along = ray.closestOnLine(grab, new V3(n[0], 0, n[1]));
                if (!Double.isNaN(along) && Math.abs(along) < REACH) {
                    int blocks = (int) Math.round(along * Math.max(Math.abs(n[0]), Math.abs(n[1])));
                    if (blocks != 0) blocks = Snapper.snapWall(dragStart, dragHandle.index(), blocks, neighbourPrints, Snapper.DEFAULT_RADIUS);
                    shape = Edits.pushWall(dragStart, dragHandle.index(), blocks);
                }
            }
            case HEIGHT -> {
                double up = ray.closestOnLine(new V3(grab.x(), 0, grab.z()), new V3(0, 1, 0));
                if (!Double.isNaN(up) && Math.abs(up - grab.y()) > 0.6) {
                    boolean high = dragHandle.kind() == Picking.Kind.HIGH;
                    shape = moveHeight(dragStart, dragHandle.index(), high, (int) Math.round(up) - (high ? 1 : 0));
                } else if (!Double.isNaN(up)) {
                    shape = dragStart;
                }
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

    // ---- heights ------------------------------------------------------------------------------------

    /** Puts a corner's floor or ceiling at a height; the others come along by as much in "all corners" mode. */
    private Shape moveHeight(Shape s, int i, boolean high, int y) {
        int lo = drawMinY(), hi = drawMaxY();
        y = Math.max(lo, Math.min(hi, y));
        int b = s.isCuboid() ? s.minY() : s.bottomAt(i), t = s.isCuboid() ? s.maxY() : s.topAt(i);
        if (allCorners) return high ? s.shiftY(0, y - t, lo, hi) : s.shiftY(y - b, 0, lo, hi);
        return high ? s.withCornerY(i, b, Math.max(b, y)) : s.withCornerY(i, Math.min(t, y), t);
    }

    /** The number shown for the floor or ceiling on the Heights panel. */
    public int height(boolean high) {
        if (shape == null) return high ? nextTop() : nextBottom();
        int i = allCorners ? -1 : corner();
        if (i < 0 || shape.isCuboid()) return high ? shape.maxY() : shape.minY();
        return high ? shape.topAt(i) : shape.bottomAt(i);
    }

    /**
     * A height typed on the panel. For all corners it makes that floor or ceiling level; for one corner it
     * moves only that one. With nothing drawn yet it is for the next polygon.
     */
    public void setHeight(boolean high, int want) {
        int lo = drawMinY(), hi = drawMaxY(), y = Math.max(lo, Math.min(hi, want));
        if (shape == null) {
            if (high) nextTop = Math.max(y, nextBottom());
            else nextBottom = Math.min(y, nextTop());
            return;
        }
        Shape s = shape;
        int i = allCorners ? -1 : corner();
        if (!allCorners && i < 0) {
            say("Click a corner with the Height tool first.");
            return;
        }
        if (i >= 0) {
            s = moveHeight(s, i, high, y);
        } else if (!s.isUneven()) {
            s = high ? s.withY(s.minY(), Math.max(s.minY(), y)) : s.withY(Math.min(s.maxY(), y), s.maxY());
        } else {
            List<Integer> b = new ArrayList<>(), t = new ArrayList<>();
            for (int k = 0; k < s.points().size(); k++) {
                b.add(s.bottomAt(k));
                t.add(s.topAt(k));
            }
            int to = high ? Math.max(y, Collections.max(b)) : Math.min(y, Collections.min(t));
            Collections.fill(high ? t : b, to);
            s = Shape.uneven(s.points(), b, t);
        }
        if (want != y) say("This world goes from y " + lo + " to " + hi + ".");
        if (s.equals(shape)) return;
        record();
        shape = s;
        edited(true);
    }

    /** From the bottom of the world to the top. */
    public void fullHeight() {
        if (shape == null) {
            nextBottom = nextTop = null;
            return;
        }
        record();
        shape = shape.withY(drawMinY(), drawMaxY());
        edited(true);
    }

    /** Flat again, from the lowest bottom to the highest top. */
    public void level() {
        if (shape == null || !shape.isUneven()) return;
        record();
        shape = shape.withY(shape.minY(), shape.maxY());
        edited(true);
    }

    /** Puts the bottom at the block you stand on, or the top two blocks over your head. */
    public void heightToMe(boolean high) {
        var me = Minecraft.getInstance().player;
        if (me != null) setHeight(high, high ? me.getBlockY() + 3 : me.getBlockY() - 1);
    }

    public void setAllCorners(boolean all) {
        allCorners = all;
        if (!all && corner() < 0) say("Pick the Height tool, then click a corner.");
    }

    // ---- parts --------------------------------------------------------------------------------------

    /** Puts the current part aside and gets ready to draw another one for the same town. */
    public void addPart() {
        if (draft != null) {
            say("Finish this part first: click the first corner, or right-click.");
            return;
        }
        if (shape == null) {
            say(others.isEmpty() ? "Draw the first part first." : "Draw the new part now: click blocks to place its corners.");
            return;
        }
        record();
        others = List.copyOf(parts());
        part = others.size();
        shape = null;
        corner = -1;
        if (tool != Tool.BOX) setTool(Tool.POLYGON);
        edited(true);
        say("Part " + (part + 1) + ": draw its outline. It can have any shape and its own heights, and may overlap your other parts.");
    }

    /** Edits another part. */
    public void selectPart(int i) {
        List<Shape> all = parts();
        if (i < 0 || i >= all.size() || shape != null && i == part) return;
        record();
        draft = null;
        shape = all.remove(i);
        others = List.copyOf(all);
        part = i;
        corner = -1;
        hover = null;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        if (tool == Tool.POLYGON || tool == Tool.BOX) tool = mode == Mode.BOX ? Tool.BOX : Tool.POLYGON;
        edited(true);
        say("Editing part " + (i + 1) + ".");
    }

    /** Takes the current part out of the town (or stops adding one). */
    public void deletePart() {
        if (others.isEmpty()) {
            clear();
            return;
        }
        record();
        draft = null;
        List<Shape> all = new ArrayList<>(others);
        part = Math.min(Math.max(0, part - 1), all.size() - 1);
        shape = all.remove(part);
        others = List.copyOf(all);
        corner = -1;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        edited(true);
        say("Part removed. Undo brings it back.");
    }

    // ---- play areas ---------------------------------------------------------------------------------

    /** True while drawing play areas for minigames; false while drawing real regions. */
    public boolean arenaMode() { return arenaMode; }
    public ArenaForm form() { return form; }
    public Messages.Arena hoverArena() { return hoverArena; }
    public String pickedRegion() { return pickedRegion; }
    public List<Shape> cuts() { return form == null ? List.of() : form.cuts(); }

    /** The permanent id of the play area being edited, or null for one that was never saved. */
    public String arenaId() {
        Messages.Arena a = arenaMode ? saved.get(form.key()) : null;
        return a == null ? null : a.id();
    }

    /** True when what is on screen is what the server has. */
    public boolean arenaSaved() {
        Messages.Arena a = arenaMode ? saved.get(form.key()) : null;
        return a != null && draft == null && sameShape(a) && a.name().equals(form.name()) && Objects.equals(a.town() == null ? "" : a.town(), form.town())
                && a.full() == form.full() && Objects.equals(a.games() == null ? null : new HashSet<>(a.games()), form.games() == null ? null : new HashSet<>(form.games()))
                && a.enabled() == form.enabled();
    }

    private boolean sameShape(Messages.Arena a) {
        return parts().equals(a.parts()) && cuts().equals(a.cuts() == null ? List.of() : a.cuts());
    }

    /** What is wrong with the play area being drawn, in plain words. It can be saved all the same. */
    public List<String> arenaWarnings() {
        List<Shape> all = parts();
        List<String> out = new ArrayList<>();
        if (all.isEmpty()) return out;
        if (ArenaRules.crosses(all)) out.add("Its outline crosses itself, so some of it may count as outside.");
        if (ArenaRules.tiny(all)) out.add("This is very small. Most games need far more room.");
        switch (standing.result()) {
            case NONE -> out.add("There is nowhere to stand in it. Check its top and bottom.");
            case EMPTY -> out.add("Nothing is left of it: all of it is cut out.");
            default -> { }
        }
        return out;
    }

    /** Only for the dev autopilot: whether the look for a place to stand is over. */
    boolean standChecked() {
        return standing.result() != StandCheck.Result.WAITING;
    }

    private static Sketch blankArena() {
        Sketch s = new Sketch();
        s.form = ArenaForm.blank(0);
        return s;
    }

    private ArenaForm newForm() {
        return ArenaForm.blank(++lastKey);
    }

    /** Puts the current drawing away and takes out the other one. */
    private void swap() {
        Sketch s = new Sketch();
        s.mode = mode;
        s.shape = shape;
        s.others = others;
        s.part = part;
        s.settled = settled;
        s.allCorners = allCorners;
        s.corner = corner;
        s.nextBottom = nextBottom;
        s.nextTop = nextTop;
        s.draft = draft;
        s.draftY = draftY;
        s.history = history;
        s.editingId = editingId;
        s.myPriority = myPriority;
        s.serverClashes = serverClashes;
        s.form = form;
        mode = away.mode;
        shape = away.shape;
        others = away.others;
        part = away.part;
        settled = away.settled;
        allCorners = away.allCorners;
        corner = away.corner;
        nextBottom = away.nextBottom;
        nextTop = away.nextTop;
        draft = away.draft;
        draftY = away.draftY;
        history = away.history;
        editingId = away.editingId;
        myPriority = away.myPriority;
        serverClashes = away.serverClashes;
        form = away.form;
        away = s;
    }

    /** Does something to one of the two drawings, whichever of them is on screen. */
    private void within(boolean arenas, Runnable change) {
        if (arenas == arenaMode) {
            change.run();
            return;
        }
        // the other drawing is changed behind the scenes: what you are doing right now must not notice
        String n = note;
        long at = noteAt;
        Drag d = drag;
        Picking.Handle h = hover;
        Tool t = tool;
        drag = Drag.NONE;
        swap();
        arenaMode = arenas;
        try {
            change.run();
        } finally {
            swap();
            arenaMode = !arenas;
            drag = d;
            hover = h;
            tool = t;
            note = n;
            noteAt = at;
            recheckOverlap();
            if (arenaMode) standing.restart(parts(), form.cuts());
        }
    }

    public void switchArenas() {
        setArenaMode(!arenaMode);
    }

    public void setArenaMode(boolean on) {
        if (on == arenaMode) return;
        if (on && !ToolClient.get().arenas()) {
            if (ToolClient.get().allowed()) say("Play areas aren't available to you on this server.");
            return;
        }
        if (drag != Drag.NONE) onLeftUp();
        swap();
        arenaMode = on;
        hover = null;
        hoverRegion = null;
        hoverArena = null;
        hoverPart = -1;
        pickedRegion = null;
        if (tool == Tool.POLYGON || tool == Tool.BOX) tool = mode == Mode.BOX ? Tool.BOX : Tool.POLYGON;
        recheckOverlap();
        if (on) {
            standing.restart(parts(), form.cuts());
            ToolClient.get().requestArenas(true);
            say("Play areas, for minigames. Nothing you do here touches the real regions.");
        } else {
            say("Regions. Your play area drawing is kept for when you switch back.");
        }
    }

    /** The server said whether we may change play areas. */
    void onArenasAllowed(boolean allowed) {
        if (allowed || !arenaMode) return;
        setArenaMode(false);
        say("You can't change play areas here any more, so this is Regions again.");
    }

    /** A click on open ground starts another play area, unless the one on screen was never saved or is being redrawn. */
    private void nextArena() {
        if (!arenaMode || shape == null || arenaId() == null) return;
        others = List.of();
        part = 0;
        form = newForm();
    }

    /** Fills in the town a new play area lies in, until you pick one yourself. */
    private void suggestTown() {
        if (arenaId() != null || form.full() || townPicked.contains(form.key())) return;
        List<Shape> all = parts();
        String town = "";
        long best = Long.MAX_VALUE;
        for (Messages.Arena a : all.isEmpty() ? List.<Messages.Arena>of() : ToolClient.get().arenaList()) {
            long size = (long) ArenaRules.across(a.parts(), true) * ArenaRules.across(a.parts(), false);
            if (a.full() && a.town() != null && size < best && ArenaRules.inside(all, a.parts())) {
                best = size;
                town = a.town();
            }
        }
        form = form.withTown(town);
    }

    /** The play area (or, with real regions shown, the region) under the pointer: by its name, or by a corner with the Pick tool. */
    private void hoverSaved(Ray ray) {
        double reach = 2 * Picking.CORNER_REACH, best = Double.MAX_VALUE;
        for (Messages.Arena a : ToolClient.get().arenaList()) {
            if (a.id().equals(arenaId()) && shape != null) continue;
            if (("arena:" + a.id()).equals(labelHover)) {
                hoverArena = a;
                return;
            }
            for (Shape p : tool == Tool.PICK ? a.parts() : List.<Shape>of()) {
                Picking.Handle h = Picking.pickCorner(p, ray, REACH, reach);
                if (h != null && h.t() < best) {
                    best = h.t();
                    hoverArena = a;
                }
            }
        }
        for (Messages.Region r : overlay ? ToolClient.get().regions() : List.<Messages.Region>of()) {
            if (r.id().equalsIgnoreCase(labelHover)) {
                hoverArena = null;
                hoverRegion = r;
                return;
            }
            for (Shape p : tool == Tool.PICK ? r.parts() : List.<Shape>of()) {
                Picking.Handle h = Picking.pickCorner(p, ray, REACH, reach);
                if (h != null && h.t() < best) {
                    best = h.t();
                    hoverArena = null;
                    hoverRegion = r;
                }
            }
        }
    }

    /** Loads what is under the pointer. False when nothing is. */
    private boolean openHovered() {
        if (hoverArena != null) loadArena(hoverArena);
        else if (hoverRegion != null) loadRegion(hoverRegion);
        else return false;
        return true;
    }

    public void loadArena(Messages.Arena a) {
        if (!arenaMode || a.parts() == null || a.parts().isEmpty()) return;
        record();
        form = new ArenaForm(++lastKey, a.name(), a.town() == null ? "" : a.town(), a.full(), a.games(), a.enabled(), a.cuts() == null ? List.of() : a.cuts());
        saved.put(form.key(), a);
        shape = a.parts().get(0);
        others = List.copyOf(a.parts().subList(1, a.parts().size()));
        part = 0;
        draft = null;
        corner = -1;
        nextBottom = nextTop = null;
        allCorners = true;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        if (tool == Tool.PICK || tool == Tool.POLYGON || tool == Tool.BOX) tool = mode == Mode.BOX ? Tool.BOX : Tool.POLYGON;
        edited(true);
        say("Loaded " + a.name() + ". Change it, then press Save.");
    }

    /** Draws the outline again from the start. Name, town and games stay. */
    public void redrawArena() {
        if (!arenaMode || parts().isEmpty()) return;
        record();
        shape = null;
        draft = null;
        others = List.of();
        part = 0;
        corner = -1;
        form = form.withCuts(List.of());
        if (tool != Tool.BOX) setTool(Tool.POLYGON);
        edited(true);
        say("Draw the new outline, then press Save. Undo brings the old one back.");
    }

    /** Takes back what was cut out for other towns. */
    public void fillCuts() {
        if (!arenaMode || form.cuts().isEmpty()) return;
        record();
        form = form.withCuts(List.of());
        edited(true);
        say("Filled in: nothing is cut out of it any more. Undo brings that back.");
    }

    public void arenaName(String v) {
        if (arenaMode) form = form.withName(v);
    }

    public void arenaTown(String v) {
        if (!arenaMode || v.equals(form.town())) return;
        townPicked.add(form.key());
        form = form.withTown(v);
    }

    public void arenaFull(boolean v) {
        if (arenaMode) form = form.withFull(v);
    }

    public void arenaEnabled(boolean v) {
        if (arenaMode) form = form.withEnabled(v);
    }

    /** Every game, also ones added later. Switching that off starts with all of today's games ticked. */
    public void arenaAllGames(boolean all) {
        if (!arenaMode) return;
        List<Messages.Game> games = ToolClient.get().games();
        form = form.withGames(all ? null : games == null ? List.of() : games.stream().map(Messages.Game::id).toList());
    }

    public void arenaGame(String id, boolean on) {
        if (!arenaMode || form.games() == null) return;
        List<String> list = new ArrayList<>(form.games());
        list.remove(id);
        if (on) list.add(id);
        form = form.withGames(list);
    }

    public void saveArena() {
        if (!arenaMode) return;
        if (draft != null) {
            say("Finish the outline first: click the first corner, or right-click.");
            return;
        }
        if (parts().isEmpty()) {
            say("Draw the play area first.");
            return;
        }
        if (form.name().isBlank()) {
            say("Give it a name on the right, then press Save.");
            return;
        }
        if (form.full() && form.town().isBlank()) form = form.withTown(form.name());
        Messages.Arena was = saved.get(form.key());
        boolean keep = was != null && sameShape(was);
        boolean sent = ToolClient.get().sendArenaSave(new Messages.Arena(was == null ? null : was.id(), form.name(), form.town().isBlank() ? null : form.town(),
                form.full(), keep ? null : parts(), keep || form.cuts().isEmpty() ? null : form.cuts(), form.games(), form.enabled()), form.key());
        say(sent ? "Saving " + form.name() + "..." : "This shape has too many corners to send. Take some out.");
    }

    public void pickRegion(String id) {
        pickedRegion = id;
        say("Picked the real region " + id + ". Press Use as play area to copy it.");
    }

    /** Copies the picked region into a new play area, or into the one being edited. */
    public void useRegion(boolean intoThis) {
        if (!arenaMode || pickedRegion == null) return;
        ToolClient.get().sendArenaCopy(pickedRegion, intoThis ? arenaId() : null, form.key());
        say("Copying " + pickedRegion + "...");
    }

    void onArenaResult(Messages.ArenaResult r) {
        within(true, () -> arenaResult(r));
    }

    private void arenaResult(Messages.ArenaResult r) {
        Messages.Arena a = r.arena();
        if ("ok".equals(r.status()) && a != null) {
            switch (r.action()) {
                case "save" -> {
                    saved.put(r.ref(), a);
                    if (form.key() == r.ref()) {
                        // the server tidies names; don't undo what was typed in the meantime
                        if (a.name().equals(ArenaRules.cleanName(form.name()))) form = form.withName(a.name());
                        if (a.town() != null && a.town().equalsIgnoreCase(ArenaRules.cleanName(form.town()))) form = form.withTown(a.town());
                    }
                }
                case "delete" -> {
                    boolean mine = a.id().equals(arenaId());
                    saved.values().removeIf(s -> s.id().equals(a.id()));
                    if (mine) clear();
                }
                case "on", "off" -> {
                    if (a.id().equals(arenaId())) form = form.withEnabled(a.enabled());
                    saved.replaceAll((k, s) -> !s.id().equals(a.id()) ? s
                            : new Messages.Arena(s.id(), s.name(), s.town(), s.full(), s.parts(), s.cuts(), s.games(), a.enabled()));
                }
                default -> { // a copy, or one that came back: here it is
                    pickedRegion = null;
                    loadArena(a);
                }
            }
        }
        say(r.message());
    }

    // ---- shared blocks ------------------------------------------------------------------------------

    /** Decides who keeps the blocks this town and another would both own; null asks again. */
    public void settle(String id, Boolean mine) {
        if (arenaMode) return;
        record();
        Map<String, Boolean> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        m.putAll(settled);
        if (mine == null) m.remove(id);
        else m.put(id, mine);
        settled = Collections.unmodifiableMap(m);
        edited(true);
        String me = editingId == null ? "this town" : editingId;
        if (mine != null) say(mine ? id + " will make room for " + me + " when you save." : me + " will be carved around " + id + ".");
    }

    private List<String> settledFor(boolean mine) {
        List<String> out = new ArrayList<>();
        settled.forEach((id, m) -> {
            if (m == mine) out.add(id);
        });
        return out;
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
        shape = Shape.polygon(draft, nextBottom(), nextTop());
        draft = null;
        corner = -1;
        edited(true);
        say("Polygon closed: " + shape.points().size() + " corners, y " + shape.minY() + " to " + shape.maxY() + ". Set its heights on the right, or with the Height tool.");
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
        if (mc.player == null) return;
        // also while the editor is open: you can fly a long way with it
        if (mc.screen == null || inEditor()) {
            ToolClient.get().requestRegions(false);
            if (arenaMode) ToolClient.get().requestArenas(false);
        }
        if (arenaMode && drag == Drag.NONE) standing.tick(mc.level);
        if (mc.screen != null) return;
        while (Keys.MODE.consumeClick()) switchMode();
        while (Keys.UNDO.consumeClick()) if (Keys.ctrlDown()) undo();
        while (Keys.REDO.consumeClick()) if (Keys.ctrlDown()) redo();
        while (Keys.SEND.consumeClick()) send();
        while (Keys.DEFINE.consumeClick()) openDefine();
        while (Keys.DELETE.consumeClick()) deletePoint();
        while (Keys.OVERLAY.consumeClick()) {
            overlay = !overlay;
            if (overlay) ToolClient.get().requestRegions(true);
            say(arenaMode ? overlay ? "Showing the real regions near you, as a guide." : "Real regions hidden."
                    : overlay ? "Showing regions near you. Orange ones are neighbours your region must not touch." : "Region overlay off.");
        }
        while (Keys.NEIGHBOUR.consumeClick()) cycleNeighbour();
        while (Keys.HIGHLIGHT.consumeClick()) toggleHighlightAll();
        while (Keys.ARENAS.consumeClick()) switchArenas();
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
        if (t == Tool.HEIGHT) say(allCorners ? "Height: drag a top or bottom handle up or down, or scroll on it." : "Height: click a corner, then drag its handles.");
        if (t == Tool.PICK) say(arenaMode ? "Pick: click a play area's corner or name to load it." : "Pick: click a region's corner or label to load it for editing.");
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
        if (arenaMode) {
            say(highlightAll ? "Every play area nearby, each in its own colour. The list on the right is the key." : "Play area highlights off.");
        } else if (highlightAll) {
            ToolClient.get().requestRegions(true);
            int n = ToolClient.get().regions().size();
            say(n == 0 ? "Highlighting regions. None within " + ToolClient.REGION_RADIUS + " blocks yet."
                    : "Highlighting all " + n + " regions nearby, each in its own colour. The list on the right is the key.");
        } else {
            say("Region highlights off.");
        }
    }

    public void toggleSnapping() {
        snapping = !snapping;
        refreshNeighbours();
        say(snapping ? "Snapping on: corners and walls stop one block clear of neighbours."
                : "Snapping off. Shared blocks still show in red, and you choose who keeps them.");
    }

    public void toggleSeeThrough() {
        seeThrough = !seeThrough;
    }

    /** Clears the selection (undo brings it back). */
    public void clear() {
        if (shape == null && draft == null && others.isEmpty()) return;
        record();
        shape = null;
        draft = null;
        others = List.of();
        part = 0;
        settled = Map.of();
        corner = -1;
        editingId = null;
        nextBottom = nextTop = null;
        allCorners = true;
        if (arenaMode) form = newForm();
        edited(true);
        say(arenaMode ? "Ready for a new play area. Undo brings the last one back." : "Selection cleared.");
    }

    /** Brings your current WorldEdit selection into the tool. */
    public void loadFromWorldEdit() {
        if (arenaMode) return;
        if (confirmed == null) {
            say("You have no WorldEdit selection the tool can show.");
            return;
        }
        record();
        shape = confirmed;
        corner = -1;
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
        else if (Keys.ARENAS.matches(e)) switchArenas();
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
        if (arenaMode) {
            saveArena();
        } else if (draft != null) {
            say("Finish the polygon first: click the first corner, or right-click.");
        } else if (shape == null) {
            say("Nothing selected yet.");
        } else {
            ToolClient.get().sendSelection(shape);
            say(shaped() ? "WorldEdit got this part's outline. It can't hold slopes or parts, so use Define for the real thing." : "Sending to WorldEdit...");
        }
    }

    void openDefine() {
        if (arenaMode) {
            if (form.name().isBlank() && !parts().isEmpty()) openEditor();
            saveArena();
        } else if (draft != null) {
            say("Finish the polygon first: click the first corner, or right-click.");
        } else if (shape == null) {
            say("Select something first.");
        } else {
            Minecraft.getInstance().setScreen(new DefineScreen(this));
        }
    }

    /** Called by the Define prompt. The priority decides which regions count as neighbours. */
    public void define(String id, boolean redefine, Integer priority) {
        if (shape == null || arenaMode) return;
        if ((shaped() || settled.containsValue(true)) && !ToolClient.get().towns()) {
            say("This server's plugin is too old for parts and uneven heights. Update it to 0.2.0.");
            return;
        }
        editingId = id;
        if (priority != null) myPriority = priority;
        refreshNeighbours();
        edited(true);
        ToolClient.get().sendDefine(id, redefine, priority, parts(), settledFor(false), settledFor(true));
        say((redefine ? "Redefining " : "Defining ") + id + "...");
    }

    /** The priority a new region would get, for the prompt. Changing it here re-checks overlaps. */
    public void previewPriority(int priority) {
        if (priority == myPriority || arenaMode) return;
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
            shape = shape.removeCorner(hover.index());
            hover = null;
            corner = -1;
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
        } else if (h != null && dy != 0 && (h.kind() == Picking.Kind.HIGH || h.kind() == Picking.Kind.LOW)) {
            scrollHeight(h, dy);
        } else if (h != null && h.kind() == Picking.Kind.VERTEX && dy == 0) {
            Col to = shape.toPolygon().points().get(h.index()).plus(dx, dz);
            shape = shape.isCuboid() ? Edits.moveBoxCorner(shape, h.index(), to) : shape.withPoints(Edits.setPoint(shape.points(), h.index(), to));
        } else {
            shape = Edits.moveClamped(shape, dx, dy, dz, lo, hi);
        }
        edited(true);
    }

    private void scrollHeight(Picking.Handle h, int blocks) {
        boolean high = h.kind() == Picking.Kind.HIGH;
        int now = shape.isCuboid() ? (high ? shape.maxY() : shape.minY()) : high ? shape.topAt(h.index()) : shape.bottomAt(h.index());
        shape = moveHeight(shape, h.index(), high, now + blocks);
    }

    /**
     * Scroll over a box face or a polygon's wall to push it out or pull it in, or over a height handle to
     * raise or lower it. Ctrl makes it ten blocks at a time. Returns false to let the hotbar have the scroll.
     */
    public boolean onScroll(double amount) {
        if (!(consumesInput() || (active && inEditor())) || hover == null || shape == null || amount == 0 || drag != Drag.NONE) return false;
        int blocks = (amount > 0 ? 1 : -1) * (Keys.ctrlDown() ? 10 : 1);
        State before = state();
        switch (hover.kind()) {
            case FACE -> shape = Edits.nudgeFace(shape, hover.face(), blocks, drawMinY(), drawMaxY());
            case TOP -> shape = Edits.nudgeFace(shape, Face.UP, blocks, drawMinY(), drawMaxY());
            case BOTTOM -> shape = Edits.nudgeFace(shape, Face.DOWN, blocks, drawMinY(), drawMaxY());
            case SIDE -> shape = Edits.pushWall(shape, hover.index(), blocks);
            case HIGH, LOW -> {
                corner = hover.index();
                scrollHeight(hover, blocks);
            }
            default -> {
                return false;
            }
        }
        if (!state().equals(before)) history.record(before);
        edited(true);
        return true;
    }

    private void cycleNeighbour() {
        if (arenaMode) {
            say("That setting is for real regions. Switch to Regions first.");
            return;
        }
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
        others = List.of();
        part = 0;
        settled = Map.of();
        corner = -1;
        mode = s.isCuboid() ? Mode.BOX : Mode.POLYGON;
        editingId = null;
        myPriority = 0;
        refreshNeighbours();
        edited(true);
    }

    public void loadRegion(Messages.Region r) {
        if (arenaMode) { // a real region is only ever copied from here, never edited
            pickRegion(r.id());
            return;
        }
        record();
        shape = r.shape();
        draft = null;
        others = r.more() == null ? List.of() : List.copyOf(r.more());
        part = 0;
        corner = -1;
        nextBottom = nextTop = null;
        allCorners = true;
        Map<String, Boolean> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (r.around() != null) r.around().forEach(o -> m.put(o, false));
        settled = Collections.unmodifiableMap(m);
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        if (tool == Tool.PICK) tool = mode == Mode.BOX ? Tool.BOX : Tool.POLYGON;
        editingId = r.id();
        myPriority = r.priority();
        refreshNeighbours();
        edited(true);
        say("Loaded " + r.id() + ". Change it, then press B and pick Redefine.");
    }

    // ---- from the server ----------------------------------------------------------------------

    /** Your WorldEdit selection changed. That is the Regions drawing's business, also while a play area is on screen. */
    void onServerSelection(Messages.Selection sel) {
        within(false, () -> serverSelection(sel));
    }

    private void serverSelection(Messages.Selection sel) {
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
        if (shaped()) {
            say("Your WorldEdit selection changed. Press Load to bring it in here.");
            return;
        }
        record();
        shape = sel.shape();
        draft = null;
        mode = shape.isCuboid() ? Mode.BOX : Mode.POLYGON;
        edited(true);
        if (active) say("Picked up your WorldEdit selection.");
    }

    void onRegionsChanged() {
        if (!arenaMode) recheckOverlap();
        DevAutopilot.regionsArrived();
    }

    void onResult(Messages.Result r) {
        within(false, () -> result(r));
    }

    private void result(Messages.Result r) {
        switch (r.status()) {
            case "overlap" -> serverClashes = r.clashes() == null ? List.of() : r.clashes();
            case "ok" -> {
                serverClashes = List.of();
                editingId = r.regionId();
                myPriority = r.priority();
                if (!shaped()) confirmed = shape;
                refreshNeighbours();
            }
            default -> serverClashes = List.of();
        }
        say(r.message());
    }

    // ---- bookkeeping --------------------------------------------------------------------------

    private State state() {
        return new State(mode, shape, draft == null ? null : List.copyOf(draft), others, part, settled, editingId, myPriority, form);
    }

    private void record() {
        history.record(state());
    }

    private void apply(State s) {
        mode = s.mode();
        shape = s.shape();
        draft = s.draft() == null ? null : new ArrayList<>(s.draft());
        others = s.others();
        part = s.part();
        settled = s.settled();
        // which region this is comes back too, or Redefine could give one town another's shape
        editingId = s.id();
        myPriority = s.priority();
        // undo is for the drawing: what was typed about this same play area since then stays
        if (arenaMode) form = s.form().key() == form.key() ? form.withCuts(s.form().cuts()) : s.form();
        drag = Drag.NONE;
        edited(true);
    }

    private void refreshNeighbours() {
        if (arenaMode) { // nothing to keep clear of
            neighbours = List.of();
            neighbourPrints = List.of();
            return;
        }
        List<Shape> all = parts();
        Shape now = shape != null ? shape : Shape.cuboid(0, nextBottom(), 0, 0, nextTop(), 0);
        if (shape == null) all.add(now);
        neighbours = Neighbours.of(ToolClient.get().regions(), editingId, myPriority, all);
        List<Footprint> prints = new ArrayList<>(neighbours.size());
        for (Messages.Region r : neighbours) {
            // once it is settled who keeps the shared blocks, there is nothing to keep clear of
            if (!snapping || settled.containsKey(r.id()) || r.makesRoomFor(editingId)) continue;
            for (Shape p : r.parts()) if (p.overlapsY(now)) prints.add(new Footprint(p));
        }
        neighbourPrints = prints;
    }

    /**
     * After any change: the server's old overlap answer no longer applies, and the live overlap check
     * runs again in the background (throttled while dragging).
     */
    private void edited(boolean finished) {
        if (shape != null && shape.isPolygon() && mode == Mode.BOX) { // a box given a corner or a slope is a polygon
            mode = Mode.POLYGON;
            if (tool == Tool.BOX) tool = Tool.POLYGON;
        }
        if (!finished) {
            long now = System.currentTimeMillis();
            if (now - overlapAt < 120) return;
            overlapAt = now;
        }
        serverClashes = List.of();
        recheckOverlap();
        if (arenaMode && finished) {
            suggestTown();
            standing.restart(parts(), form.cuts());
        }
    }

    private void recheckOverlap() {
        refreshNeighbours();
        if (arenaMode) {
            overlapGen.incrementAndGet();
            liveClashes = List.of();
            chunkMisses = List.of();
            return;
        }
        Shape s = shape;
        List<Shape> all = parts();
        List<Messages.Region> n = neighbours, regions = ToolClient.get().regions();
        List<String> around = settledFor(false), take = settledFor(true);
        String id = editingId;
        boolean plain = s != null && !shaped();
        int gen = overlapGen.incrementAndGet();
        if (all.isEmpty()) {
            liveClashes = List.of();
            chunkMisses = List.of();
            return;
        }
        overlapWorker.submit(() -> {
            if (overlapGen.get() != gen) return; // something newer is already waiting
            List<Messages.Clash> found = n.isEmpty() ? List.of() : Neighbours.clashes(id, all, around, take, n, regions, Protocol.MAX_OVERLAP_SAMPLES);
            List<Col> misses = plain ? WgChunkCache.missed(s) : List.of();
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
