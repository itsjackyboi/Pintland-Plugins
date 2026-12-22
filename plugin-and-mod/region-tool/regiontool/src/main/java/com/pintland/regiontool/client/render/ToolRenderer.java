package com.pintland.regiontool.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pintland.regiontool.client.SelectionTool;
import com.pintland.regiontool.client.ToolClient;
import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Picking;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Solid;
import com.pintland.regiontool.common.geom.V3;
import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Draws the selection in the world: see-through faces, a crisp outline, grab handles that light up
 * when pointed at, existing regions on the overlay, and any overlap in red.
 *
 * <p>Everything is collected first and then written one render type at a time, because switching
 * types mid-way would flush half-written buffers. Positions are worked out relative to the camera in
 * double precision, so a selection far from 0,0 doesn't wobble.
 */
public final class ToolRenderer {
    private ToolRenderer() {}

    // colours, ARGB
    static final int OUTLINE = 0xFF4FD8FF;
    static final int FACE = 0x284FD8FF;
    static final int HOVER = 0xFFFFE04F;
    static final int HOVER_FACE = 0x50FFE04F;
    static final int CORNER = 0xFFFFFFFF;
    static final int PLUS = 0xFF7CFF8A;
    static final int DRAFT = 0xFFFFB347;
    static final int CLASH = 0xFFFF3B3B;
    static final int CLASH_FACE = 0x80FF3B3B;
    static final int NEIGHBOUR = 0xFFFF9F40;
    static final int OTHER = 0xFF9FB4CC;
    static final int TARGET = 0xC0FFFFFF;

    private record Line(double x1, double y1, double z1, double x2, double y2, double z2, int argb, float width) {}

    /** Four corners and a colour for each, so faces can fade. */
    private record Quad(double[] xyz, int[] argb) {
        Quad(double[] xyz, int argb) {
            this(xyz, new int[] {argb, argb, argb, argb});
        }
    }

    /** 0..1, a slow breathing pulse for whatever handle is under the cursor. */
    private static float pulse;

    private static int alpha(int argb, double a) {
        int base = (argb >>> 24) & 0xFF;
        return ((int) Math.max(0, Math.min(255, base * a)) << 24) | (argb & 0x00FFFFFF);
    }

    static final int HIGH_HANDLE = 0xFF5CC8FF, LOW_HANDLE = 0xFFFFA63D, PART = 0xFF7FA9C4;
    /** Play areas: violet, so they are never taken for a real region. What is cut out of one is pink. */
    static final int ARENA = 0xFFB57BFF, ARENA_FACE = 0x2CB57BFF, ARENA_PART = 0xFFA58CCB, ARENA_OFF = 0xFF8A8396, ARENA_CUT = 0xFFFF8FB8;
    /** Which way the camera looks, for cutting off what is behind it. */
    private static V3 forward = new V3(0, 0, 1);

    /** Slopes worked out once per shape, not once per frame. */
    private static final Map<Shape, Solid> solids = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Shape, Solid> e) {
            return size() > 128;
        }
    };

    private static final List<Line> lines = new ArrayList<>(), xLines = new ArrayList<>();
    private static final List<Quad> quads = new ArrayList<>(), xQuads = new ArrayList<>();

    public static void render(WorldRenderContext ctx) {
        SelectionTool tool = SelectionTool.get();
        if (!tool.active() || !ToolClient.get().allowed()) return;
        Vec3 cam = ctx.worldState().cameraRenderState.pos;
        lines.clear();
        xLines.clear();
        quads.clear();
        xQuads.clear();
        Vector3f f = ctx.worldState().cameraRenderState.orientation.transform(new Vector3f(0, 0, -1));
        forward = new V3(f.x, f.y, f.z);
        pulse = (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 180.0));

        if (tool.arenaMode()) arenas(tool, cam);
        else if (tool.overlay() || tool.highlightAll() || tool.tool() == SelectionTool.Tool.PICK) overlay(tool, cam);
        for (int i = 0; i < tool.others().size(); i++) {
            int at = tool.shape() == null || i < tool.part() ? i : i + 1;
            outline(tool.others().get(i), cam, tool.hoverPart() == at ? alpha(HOVER, 0.7 + 0.3 * pulse) : tool.arenaMode() ? ARENA_PART : PART, 2f, 0.12, true);
        }
        if (tool.draft() != null) draft(tool, cam);
        else if (tool.shape() != null) shape(tool, tool.shape(), cam);
        clashes(tool, cam);
        if (tool.hover() == null && !tool.dragging() && tool.hoverRegion() == null && tool.hoverArena() == null && tool.hoverBlock() != null) {
            BlockPos b = tool.hoverBlock();
            box(b.getX(), b.getY(), b.getZ(), b.getX() + 1, b.getY() + 1, b.getZ() + 1, TARGET, 1.5f, false);
        }

        PoseStack.Pose pose = ctx.matrices().last();
        MultiBufferSource src = ctx.consumers();
        emitQuads(src, RenderTypes.debugQuads(), quads, pose, cam);
        emitLines(src, RenderTypes.lines(), lines, pose, cam);
        if (tool.seeThrough() && XrayTypes.ready()) {
            try {
                emitQuads(src, XrayTypes.quads, xQuads, pose, cam);
                emitLines(src, XrayTypes.lines, xLines, pose, cam);
            } catch (Throwable t) {
                XrayTypes.disable(t);
            }
        }
    }

    // ---- what to draw -------------------------------------------------------------------------

    private static void shape(SelectionTool tool, Shape s, Vec3 cam) {
        Picking.Handle h = tool.hover();
        boolean clash = !tool.clashes().isEmpty();
        int outline = clash ? CLASH : tool.arenaMode() ? ARENA : OUTLINE, plain = tool.arenaMode() ? ARENA_FACE : FACE;
        int hoverCol = alpha(HOVER, 0.7 + 0.3 * pulse);
        Picking.Kind kind = h == null ? null : h.kind();
        boolean heights = tool.tool() == SelectionTool.Tool.HEIGHT;
        int n = Picking.corners(s);
        double[][] c = new double[n][];
        for (int i = 0; i < n; i++) c[i] = Picking.cornerXZ(s, i);
        if (s.isCuboid()) {
            double x0 = s.minX(), y0 = s.minY(), z0 = s.minZ(), x1 = s.maxX() + 1, y1 = s.maxY() + 1, z1 = s.maxZ() + 1;
            boxFaces(x0, y0, z0, x1, y1, z1, plain);
            if (kind == Picking.Kind.FACE) {
                faceGrid(x0, y0, z0, x1, y1, z1, h.face().axis, h.face().max);
                faceHighlight(x0, y0, z0, x1, y1, z1, h.face().axis, h.face().max, hoverCol);
            }
        } else {
            surfaces(s, cam, outline, 0.13);
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double la = low(s, i), lb = low(s, j), ha = high(s, i), hb = high(s, j);
            boolean side = kind == Picking.Kind.SIDE && h.index() == i;
            if (s.isPolygon()) wall(c[i], c[j], la, ha, lb, hb, cam.y, side ? HOVER_FACE : clash ? CLASH_FACE : plain);
            line(c[i][0], ha, c[i][1], c[j][0], hb, c[j][1], kind == Picking.Kind.TOP || side ? hoverCol : outline, kind == Picking.Kind.TOP ? 4f : 2.5f, true);
            line(c[i][0], la, c[i][1], c[j][0], lb, c[j][1], kind == Picking.Kind.BOTTOM || side ? hoverCol : outline, kind == Picking.Kind.BOTTOM ? 4f : 2.5f, true);
            // a bright ring at your own height, and one lying on the ground, seen from above
            double ra = Picking.ringY(cam.y, la, ha), rb = Picking.ringY(cam.y, lb, hb);
            line(c[i][0], ra, c[i][1], c[j][0], rb, c[j][1], side ? hoverCol : outline, side ? 4f : 3f, true);
            groundLine(s, i, j, c[i], c[j], outline, 2.5f, true);
            if (heights) continue;
            if (s.isPolygon() && s.points().get(i).dist2(s.points().get(j)) >= 9) {
                V3 m = Picking.edgeMid(s.points(), i);
                boolean hv = kind == Picking.Kind.EDGE && h.index() == i && h.face() != null;
                double my = clamp(cam.y, (la + lb) / 2, (ha + hb) / 2);
                diamond(m.x(), my, m.z(), (hv ? 0.42 : 0.28) * grow(m.x(), my, m.z(), cam), hv ? hoverCol : PLUS);
            }
        }
        for (int i = 0; i < n; i++) {
            boolean hv = kind == Picking.Kind.VERTEX && h.index() == i, picked = heights && !tool.allCorners() && tool.corner() == i;
            corner(c[i], low(s, i), high(s, i), cam, hv ? hoverCol : picked ? HOVER : CORNER, hv || picked);
        }
        // where a new corner would go if the border is clicked here
        if (kind == Picking.Kind.EDGE && h.face() == null) {
            V3 at = h.point();
            diamond(at.x(), at.y(), at.z(), 0.4 * grow(at.x(), at.y(), at.z(), cam), hoverCol);
        }
        if (heights) {
            Shape flat = s.toPolygon();
            V3 eye = new V3(cam.x, cam.y, cam.z);
            for (int i = 0; i < n; i++) {
                double[] at = Picking.cornerXZ(flat, i);
                for (int up = 0; up < 2; up++) {
                    double y = Picking.handleY(flat, i, up == 1, eye), g = grow(at[0], y, at[1], cam);
                    boolean hv = h != null && kind == (up == 1 ? Picking.Kind.HIGH : Picking.Kind.LOW) && (h.index() == i || tool.allCorners());
                    arrow(at[0], y, at[1], (hv ? 0.75 : 0.55) * g, up == 1 ? 1 : -1, hv ? hoverCol : up == 1 ? HIGH_HANDLE : LOW_HANDLE);
                }
            }
        }
    }

    private static double low(Shape s, int corner) {
        return s.isCuboid() ? s.minY() : s.bottomAt(corner);
    }

    private static double high(Shape s, int corner) {
        return (s.isCuboid() ? s.maxY() : s.topAt(corner)) + 1;
    }

    /** Handles get bigger with distance, so a far corner is still something you can see and hit. */
    private static double grow(double x, double y, double z, Vec3 cam) {
        double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
        return Math.max(1, Math.min(12, Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.02));
    }

    /** A corner: a thin line up its whole height, and a solid knob near your own height to grab. */
    private static void corner(double[] at, double lo, double hi, Vec3 cam, int col, boolean strong) {
        line(at[0], lo, at[1], at[0], hi, at[1], alpha(col, strong ? 1 : 0.55), strong ? 2.5f : 1.5f, true);
        double y = clamp(Math.floor(cam.y) - 0.5, lo, hi), k = (strong ? 0.62 : 0.5) * grow(at[0], y, at[1], cam);
        boxFaces(at[0] - k, y - k, at[1] - k, at[0] + k, y + k, at[1] + k, alpha(col, strong ? 0.45 : 0.3));
        box(at[0] - k, y - k, at[1] - k, at[0] + k, y + k, at[1] + k, col, strong ? 3f : 2f, true);
    }

    /** A height handle: a solid pyramid pointing the way it can be pulled from the shape. */
    private static void arrow(double x, double y, double z, double r, int up, int argb) {
        double tip = y + up * r * 1.6;
        double[][] base = {{x - r, z - r}, {x + r, z - r}, {x + r, z + r}, {x - r, z + r}};
        for (int i = 0; i < 4; i++) {
            double[] a = base[i], b = base[(i + 1) % 4];
            double[] q = {a[0], y, a[1], b[0], y, b[1], x, tip, z, x, tip, z};
            quads.add(new Quad(q, alpha(argb, 0.7)));
            xQuads.add(new Quad(q, alpha(argb, 0.3)));
            line(a[0], y, a[1], b[0], y, b[1], argb, 2f, true);
            line(a[0], y, a[1], x, tip, z, argb, 2f, true);
        }
    }

    /** The floor and ceiling themselves: flat triangles between the corners, so slopes can be seen. */
    private static void surfaces(Shape s, Vec3 cam, int argb, double strength) {
        if (s.points().size() > 200) return;
        Solid solid = solids.computeIfAbsent(s.isUneven() ? s : s.withCornerY(0, s.minY() - 1, s.maxY()), Solid::new);
        for (int[] t : solid.triangles()) {
            for (int up = 0; up < 2; up++) {
                double[] q = new double[12];
                double nearest = Double.MAX_VALUE;
                for (int k = 0; k < 4; k++) {
                    int i = t[Math.min(k, 2)];
                    double[] at = Picking.cornerXZ(s, i);
                    q[k * 3] = at[0];
                    q[k * 3 + 1] = up == 1 ? high(s, i) : low(s, i);
                    q[k * 3 + 2] = at[1];
                    nearest = Math.min(nearest, Math.abs(q[k * 3 + 1] - cam.y));
                }
                if (nearest > 160) continue;
                quads.add(new Quad(q, alpha(argb, strength)));
                if (!s.isUneven()) continue;
                for (int k = 0; k < 3; k++) {
                    int m = (k + 1) % 3;
                    line(q[k * 3], q[k * 3 + 1], q[k * 3 + 2], q[m * 3], q[m * 3 + 1], q[m * 3 + 2], alpha(argb, 0.45), 1f, false);
                }
            }
        }
    }

    /** A whole shape in one colour: another part of the town, or another region. */
    private static void outline(Shape s, Vec3 cam, int col, float w, double walls, boolean knobs) {
        int n = Picking.corners(s);
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double[] a = Picking.cornerXZ(s, i), b = Picking.cornerXZ(s, j);
            double la = low(s, i), lb = low(s, j), ha = high(s, i), hb = high(s, j);
            if (walls > 0) wall(a, b, la, ha, lb, hb, cam.y, alpha(col, walls));
            line(a[0], Picking.ringY(cam.y, la, ha), a[1], b[0], Picking.ringY(cam.y, lb, hb), b[1], col, w, true);
            groundLine(s, i, j, a, b, col, w + (walls > 0 ? 0.5f : 0), walls > 0);
            if (Math.min(Math.abs(ha - cam.y), Math.abs(hb - cam.y)) < 128) line(a[0], ha, a[1], b[0], hb, b[1], col, w, walls > 0);
            if (Math.min(Math.abs(la - cam.y), Math.abs(lb - cam.y)) < 128) line(a[0], la, a[1], b[0], lb, b[1], col, w, walls > 0);
            if (knobs) corner(a, la, ha, cam, col, false);
            else line(a[0], la, a[1], a[0], ha, a[1], alpha(col, 0.8), 1.5f, false);
        }
        if (s.isUneven()) surfaces(s, cam, col, 0.1);
    }

    /**
     * A see-through wall between two corners: strongest in a band around your own height and
     * fading out above and below, so a region as tall as the world doesn't fill the whole screen.
     */
    private static void wall(double[] a, double[] b, double la, double ha, double lb, double hb, double eye, int argb) {
        double band = 6, fade = 28, ref = Math.floor(eye) - 1;
        double[] at = {ref - 400, ref - band - fade, ref - band, ref + band, ref + band + fade, ref + 400};
        double[] as = {0.15, 0.15, 1, 1, 0.15, 0.15};
        for (int i = 0; i < at.length - 1; i++) {
            // each end is cut to its own floor and ceiling, so a sloping wall keeps its slope
            double a0 = clamp(at[i], la, ha), a1 = clamp(at[i + 1], la, ha), b0 = clamp(at[i], lb, hb), b1 = clamp(at[i + 1], lb, hb);
            if (a1 - a0 < 1e-3 && b1 - b0 < 1e-3) continue;
            int lo = alpha(argb, as[i]), hi = alpha(argb, as[i + 1]);
            quads.add(new Quad(new double[] {a[0], a0, a[1], b[0], b0, b[1], b[0], b1, b[1], a[0], a1, a[1]}, new int[] {lo, lo, hi, hi}));
        }
    }

    /**
     * An outline edge lying on the terrain: from the ground at one corner to the ground at the next,
     * so a town reads from high above too. Skipped where the chunk isn't loaded.
     */
    private static void groundLine(Shape s, int i, int j, double[] a, double[] b, int argb, float w, boolean xray) {
        List<Col> pts = s.toPolygon().points();
        double ga = Ground.y(pts.get(i).x(), pts.get(i).z()), gb = Ground.y(pts.get(j).x(), pts.get(j).z());
        if (Double.isNaN(ga) || Double.isNaN(gb)) return;
        // a part that is wholly under (or over) the ground there has no line on it
        if (ga > high(s, i) && gb > high(s, j) || ga < low(s, i) && gb < low(s, j)) return;
        line(a[0], clamp(ga, low(s, i), high(s, i)) + 0.06, a[1], b[0], clamp(gb, low(s, j), high(s, j)) + 0.06, b[1], argb, w, xray);
    }

    /** A small diamond (two crossed squares turned on their corners), the "add a corner here" handle. */
    private static void diamond(double x, double y, double z, double r, int argb) {
        quads.add(new Quad(new double[] {x - r, y, z, x, y + r, z, x + r, y, z, x, y - r, z}, alpha(argb, 0.75)));
        quads.add(new Quad(new double[] {x, y, z - r, x, y + r, z, x, y, z + r, x, y - r, z}, alpha(argb, 0.75)));
        line(x - r, y, z, x, y + r, z, argb, 2f, false);
        line(x, y + r, z, x + r, y, z, argb, 2f, false);
        line(x + r, y, z, x, y - r, z, argb, 2f, false);
        line(x, y - r, z, x - r, y, z, argb, 2f, false);
    }

    /** The block grid on the face being pointed at, so you can count blocks as you drag. */
    private static void faceGrid(double x0, double y0, double z0, double x1, double y1, double z1, int axis, boolean max) {
        int grid = 0x50FFE04F;
        double eps = 0.01;
        if (axis == 0) {
            double x = (max ? x1 : x0) + (max ? eps : -eps);
            if (y1 - y0 <= 96) for (double y = y0 + 1; y < y1; y++) line(x, y, z0, x, y, z1, grid, 1f, false);
            if (z1 - z0 <= 96) for (double z = z0 + 1; z < z1; z++) line(x, y0, z, x, y1, z, grid, 1f, false);
        } else if (axis == 1) {
            double y = (max ? y1 : y0) + (max ? eps : -eps);
            if (x1 - x0 <= 96) for (double x = x0 + 1; x < x1; x++) line(x, y, z0, x, y, z1, grid, 1f, false);
            if (z1 - z0 <= 96) for (double z = z0 + 1; z < z1; z++) line(x0, y, z, x1, y, z, grid, 1f, false);
        } else {
            double z = (max ? z1 : z0) + (max ? eps : -eps);
            if (x1 - x0 <= 96) for (double x = x0 + 1; x < x1; x++) line(x, y0, z, x, y1, z, grid, 1f, false);
            if (y1 - y0 <= 96) for (double y = y0 + 1; y < y1; y++) line(x0, y, z, x1, y, z, grid, 1f, false);
        }
    }

    private static void draft(SelectionTool tool, Vec3 cam) {
        List<Col> pts = tool.draft();
        int y0 = tool.nextBottom(), y1 = tool.nextTop() + 1;
        double ref = tool.draftY() + 0.02;
        Picking.Handle h = tool.hover();
        for (int i = 0; i < pts.size(); i++) {
            Col c = pts.get(i);
            boolean closeHover = i == 0 && h != null && h.index() == 0 && pts.size() >= 3;
            corner(new double[] {c.x() + 0.5, c.z() + 0.5}, y0, y1, cam, closeHover ? HOVER : DRAFT, closeHover);
            if (i > 0) {
                Col p = pts.get(i - 1);
                line(p.x() + 0.5, ref, p.z() + 0.5, c.x() + 0.5, ref, c.z() + 0.5, DRAFT, 2.5f, true);
            }
        }
        // where the next corner would go
        BlockPos b = tool.hoverBlock();
        if (b != null && !pts.isEmpty() && (h == null)) {
            Col last = pts.get(pts.size() - 1);
            line(last.x() + 0.5, ref, last.z() + 0.5, b.getX() + 0.5, ref, b.getZ() + 0.5, 0x90FFB347, 1.5f, false);
        }
    }

    /** Every play area nearby, what is cut out of the one being edited, and the real regions as a faint guide. */
    private static void arenas(SelectionTool tool, Vec3 cam) {
        for (Messages.Region r : ToolClient.get().regions()) {
            boolean picked = r.id().equals(tool.pickedRegion()), hover = tool.hoverRegion() != null && tool.hoverRegion().id().equals(r.id());
            if (!tool.overlay() && !picked) continue;
            for (Shape part : r.parts()) outline(part, cam, picked || hover ? HOVER : alpha(OTHER, 0.4), picked || hover ? 3f : 1f, picked ? 0.12 : 0, false);
        }
        for (Messages.Arena a : ToolClient.get().arenaList()) {
            if (a.id().equals(tool.arenaId()) && !tool.parts().isEmpty()) continue; // it is on screen as the drawing
            boolean hover = tool.hoverArena() != null && tool.hoverArena().id().equals(a.id()), all = tool.highlightAll();
            int c = hover ? 0xFFFFFFFF : all ? RegionColours.ofArena(a.id()) : a.enabled() ? ARENA_PART : ARENA_OFF;
            for (Shape part : a.parts()) outline(part, cam, c, hover ? 3.5f : all ? 2.5f : 1.5f, all ? hover ? 0.34 : 0.22 : 0, true);
        }
        for (Shape cut : tool.cuts()) outline(cut, cam, alpha(ARENA_CUT, 0.7), 1.5f, 0.06, false);
    }

    private static void overlay(SelectionTool tool, Vec3 cam) {
        Messages.Region hovered = tool.hoverRegion();
        for (Messages.Region r : ToolClient.get().regions()) {
            if (tool.editingId() != null && tool.editingId().equalsIgnoreCase(r.id()) && tool.shape() != null) continue;
            boolean isHover = hovered != null && hovered.id().equalsIgnoreCase(r.id());
            boolean all = tool.highlightAll();
            // highlight all: every region in its own colour, with see-through walls and a stronger line
            int own = all ? RegionColours.of(r.id()) : tool.isNeighbour(r) ? NEIGHBOUR : OTHER;
            int c = isHover ? 0xFFFFFFFF : own;
            float w = isHover ? 3.5f : all ? 2.5f : 1.5f;
            for (Shape part : r.parts()) outline(part, cam, c, w, all ? isHover ? 0.34 : 0.22 : 0, true);
        }
    }

    /** Overlapping columns as red squares at your height, seen through the ground too. Blocks WorldGuard would skip, in orange. */
    private static void clashes(SelectionTool tool, Vec3 cam) {
        Shape s = tool.shape();
        if (s != null && tool.draft() == null) {
            double y = clamp(Math.floor(cam.y) - 1, s.minY(), s.maxY() + 1) + 0.07;
            int a = alpha(0xFFFF9F1C, 0.45 + 0.3 * pulse);
            for (Col col : tool.chunkMisses()) {
                double[] q = {col.x(), y, col.z(), col.x() + 1, y, col.z(), col.x() + 1, y, col.z() + 1, col.x(), y, col.z() + 1};
                quads.add(new Quad(q, a));
                xQuads.add(new Quad(q, 0x50FF9F1C));
            }
        }
        for (Messages.Clash c : tool.clashes()) {
            if (c.samples() == null) continue;
            double y = clamp(Math.floor(cam.y) - 1, c.minY(), c.maxY() + 1) + 0.05;
            for (Col col : c.samples()) {
                double[] q = {col.x(), y, col.z(), col.x() + 1, y, col.z(), col.x() + 1, y, col.z() + 1, col.x(), y, col.z() + 1};
                quads.add(new Quad(q, CLASH_FACE));
                xQuads.add(new Quad(q, 0x50FF3B3B));
            }
        }
    }

    // ---- primitives ---------------------------------------------------------------------------

    private static void line(double x1, double y1, double z1, double x2, double y2, double z2, int argb, float w, boolean xray) {
        // a soft dark halo under every main line, so it reads against bright sky and dark ground alike
        if (w >= 2f) lines.add(new Line(x1, y1, z1, x2, y2, z2, alpha(0x70000000, ((argb >>> 24) & 0xFF) / 255.0), w + 2.5f));
        lines.add(new Line(x1, y1, z1, x2, y2, z2, argb, w));
        if (xray) xLines.add(new Line(x1, y1, z1, x2, y2, z2, (argb & 0x00FFFFFF) | 0x50000000, Math.max(1f, w - 1f)));
    }

    private static void box(double x0, double y0, double z0, double x1, double y1, double z1, int argb, float w, boolean xray) {
        line(x0, y0, z0, x1, y0, z0, argb, w, xray);
        line(x0, y0, z1, x1, y0, z1, argb, w, xray);
        line(x0, y1, z0, x1, y1, z0, argb, w, xray);
        line(x0, y1, z1, x1, y1, z1, argb, w, xray);
        line(x0, y0, z0, x0, y0, z1, argb, w, xray);
        line(x1, y0, z0, x1, y0, z1, argb, w, xray);
        line(x0, y1, z0, x0, y1, z1, argb, w, xray);
        line(x1, y1, z0, x1, y1, z1, argb, w, xray);
        line(x0, y0, z0, x0, y1, z0, argb, w, xray);
        line(x1, y0, z0, x1, y1, z0, argb, w, xray);
        line(x0, y0, z1, x0, y1, z1, argb, w, xray);
        line(x1, y0, z1, x1, y1, z1, argb, w, xray);
    }

    private static void boxFaces(double x0, double y0, double z0, double x1, double y1, double z1, int argb) {
        for (int axis = 0; axis < 3; axis++) {
            quads.add(new Quad(face(x0, y0, z0, x1, y1, z1, axis, false), argb));
            quads.add(new Quad(face(x0, y0, z0, x1, y1, z1, axis, true), argb));
        }
    }

    private static void faceHighlight(double x0, double y0, double z0, double x1, double y1, double z1, int axis, boolean max, int colour) {
        double[] q = face(x0, y0, z0, x1, y1, z1, axis, max);
        quads.add(new Quad(q, alpha(HOVER_FACE, 0.6 + 0.4 * pulse)));
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            line(q[i * 3], q[i * 3 + 1], q[i * 3 + 2], q[j * 3], q[j * 3 + 1], q[j * 3 + 2], colour, 4f, true);
        }
    }

    private static double[] face(double x0, double y0, double z0, double x1, double y1, double z1, int axis, boolean max) {
        return switch (axis) {
            case 0 -> {
                double x = max ? x1 : x0;
                yield new double[] {x, y0, z0, x, y0, z1, x, y1, z1, x, y1, z0};
            }
            case 1 -> {
                double y = max ? y1 : y0;
                yield new double[] {x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1};
            }
            default -> {
                double z = max ? z1 : z0;
                yield new double[] {x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z};
            }
        };
    }

    /**
     * Cuts a line off just in front of the camera. Minecraft's line drawing goes wrong when one end is
     * behind you, which is most of the time for lines as tall as a very tall world.
     */
    private static Line inFront(Line l, Vec3 cam) {
        double d1 = forward.dot(new V3(l.x1 - cam.x, l.y1 - cam.y, l.z1 - cam.z)), d2 = forward.dot(new V3(l.x2 - cam.x, l.y2 - cam.y, l.z2 - cam.z));
        double near = 0.1;
        if (d1 < near && d2 < near) return null;
        if (d1 >= near && d2 >= near) return l;
        double f = (near - d1) / (d2 - d1);
        double x = l.x1 + (l.x2 - l.x1) * f, y = l.y1 + (l.y2 - l.y1) * f, z = l.z1 + (l.z2 - l.z1) * f;
        return d1 < near ? new Line(x, y, z, l.x2, l.y2, l.z2, l.argb, l.width) : new Line(l.x1, l.y1, l.z1, x, y, z, l.argb, l.width);
    }

    private static void emitLines(MultiBufferSource src, RenderType type, List<Line> list, PoseStack.Pose pose, Vec3 cam) {
        if (list.isEmpty()) return;
        VertexConsumer vc = src.getBuffer(type);
        for (Line whole : list) {
            Line l = inFront(whole, cam);
            if (l == null) continue;
            float x1 = (float) (l.x1 - cam.x), y1 = (float) (l.y1 - cam.y), z1 = (float) (l.z1 - cam.z);
            float x2 = (float) (l.x2 - cam.x), y2 = (float) (l.y2 - cam.y), z2 = (float) (l.z2 - cam.z);
            float nx = x2 - x1, ny = y2 - y1, nz = z2 - z1;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1e-6f) continue;
            nx /= len;
            ny /= len;
            nz /= len;
            vc.addVertex(pose, x1, y1, z1).setColor(l.argb).setNormal(pose, nx, ny, nz).setLineWidth(l.width);
            vc.addVertex(pose, x2, y2, z2).setColor(l.argb).setNormal(pose, nx, ny, nz).setLineWidth(l.width);
        }
        if (src instanceof MultiBufferSource.BufferSource bs) bs.endBatch(type);
    }

    private static void emitQuads(MultiBufferSource src, RenderType type, List<Quad> list, PoseStack.Pose pose, Vec3 cam) {
        if (list.isEmpty()) return;
        VertexConsumer vc = src.getBuffer(type);
        for (Quad q : list) {
            for (int i = 0; i < 4; i++) {
                vc.addVertex(pose, (float) (q.xyz[i * 3] - cam.x), (float) (q.xyz[i * 3 + 1] - cam.y), (float) (q.xyz[i * 3 + 2] - cam.z)).setColor(q.argb[i]);
            }
        }
        if (src instanceof MultiBufferSource.BufferSource bs) bs.endBatch(type);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
