package com.pintland.regiontool.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pintland.regiontool.client.SelectionTool;
import com.pintland.regiontool.client.ToolClient;
import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Picking;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.V3;
import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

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
        pulse = (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 180.0));

        if (tool.overlay() || tool.highlightAll() || tool.tool() == SelectionTool.Tool.PICK) overlay(tool, cam);
        if (tool.draft() != null) draft(tool);
        else if (tool.shape() != null) shape(tool, tool.shape(), cam);
        clashes(tool, cam);
        if (tool.hover() == null && !tool.dragging() && tool.hoverRegion() == null && tool.hoverBlock() != null) {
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
        int outline = clash ? CLASH : OUTLINE;
        int hoverCol = alpha(HOVER, 0.7 + 0.3 * pulse);
        if (s.isCuboid()) {
            double x0 = s.minX(), y0 = s.minY(), z0 = s.minZ(), x1 = s.maxX() + 1, y1 = s.maxY() + 1, z1 = s.maxZ() + 1;
            boxFaces(x0, y0, z0, x1, y1, z1, FACE);
            box(x0, y0, z0, x1, y1, z1, outline, 2.5f, true);
            if (h != null && h.kind() == Picking.Kind.FACE) {
                faceGrid(x0, y0, z0, x1, y1, z1, h.face().axis, h.face().max);
                faceHighlight(x0, y0, z0, x1, y1, z1, h.face().axis, h.face().max, hoverCol);
            }
            return;
        }
        List<Col> pts = s.points();
        int n = pts.size();
        double y0 = s.minY(), y1 = s.maxY() + 1;
        double ref = clamp(Math.floor(cam.y) - 1, y0, y1);
        boolean topHover = h != null && h.kind() == Picking.Kind.TOP, bottomHover = h != null && h.kind() == Picking.Kind.BOTTOM;
        for (int i = 0; i < n; i++) {
            Col a = pts.get(i), b = pts.get((i + 1) % n);
            double ax = a.x() + 0.5, az = a.z() + 0.5, bx = b.x() + 0.5, bz = b.z() + 0.5;
            wall(ax, az, bx, bz, y0, y1, ref, clash ? CLASH_FACE : FACE);
            line(ax, y1, az, bx, y1, bz, topHover ? hoverCol : outline, topHover ? 4f : 2.5f, true);
            line(ax, y0, az, bx, y0, bz, bottomHover ? hoverCol : outline, bottomHover ? 4f : 2.5f, true);
            line(ax, ref + 0.02, az, bx, ref + 0.02, bz, outline, 3f, true); // a bright ring at your own height
            groundLine(a, b, ax, az, bx, bz, y0, y1, outline, 2.5f, true); // and one lying on the ground, seen from above
            // the "+" halfway along each edge, at eye height so it is always in reach
            V3 m = Picking.edgeMid(pts, i);
            boolean plusHover = h != null && h.kind() == Picking.Kind.EDGE && h.index() == i;
            diamond(m.x(), clamp(cam.y, y0, y1), m.z(), plusHover ? 0.42 : 0.28, plusHover ? hoverCol : PLUS);
        }
        for (int i = 0; i < n; i++) {
            Col c = pts.get(i);
            boolean hv = h != null && h.kind() == Picking.Kind.VERTEX && h.index() == i;
            int col = hv ? hoverCol : CORNER;
            // a thin line up the whole corner, and a solid knob at your height to grab
            line(c.x() + 0.5, y0, c.z() + 0.5, c.x() + 0.5, y1, c.z() + 0.5, alpha(col, hv ? 1 : 0.55), hv ? 2.5f : 1.5f, true);
            double k = hv ? 0.62 : 0.5, ky = clamp(ref + 0.5, y0 + k, y1 - k);
            boxFaces(c.x() + 0.5 - k, ky - k, c.z() + 0.5 - k, c.x() + 0.5 + k, ky + k, c.z() + 0.5 + k, alpha(col, hv ? 0.45 : 0.3));
            box(c.x() + 0.5 - k, ky - k, c.z() + 0.5 - k, c.x() + 0.5 + k, ky + k, c.z() + 0.5 + k, col, hv ? 3f : 2f, true);
        }
    }

    /**
     * A see-through wall from (ax, az) to (bx, bz): strongest in a band around your own height and
     * fading out above and below, so a 384-block-tall polygon doesn't fill the whole screen.
     */
    private static void wall(double ax, double az, double bx, double bz, double y0, double y1, double ref, int argb) {
        double band = 6, fade = 28;
        double[] ys = {y0, Math.max(y0, ref - band - fade), Math.max(y0, ref - band), Math.min(y1, ref + band), Math.min(y1, ref + band + fade), y1};
        double[] as = {0.15, 0.15, 1, 1, 0.15, 0.15};
        for (int i = 0; i < ys.length - 1; i++) {
            if (ys[i + 1] - ys[i] < 1e-3) continue;
            int lo = alpha(argb, as[i]), hi = alpha(argb, as[i + 1]);
            quads.add(new Quad(new double[] {ax, ys[i], az, bx, ys[i], bz, bx, ys[i + 1], bz, ax, ys[i + 1], az}, new int[] {lo, lo, hi, hi}));
        }
    }

    /**
     * An outline edge lying on the terrain: from the ground at one corner to the ground at the next,
     * so a town reads from high above too. Skipped where the chunk isn't loaded.
     */
    private static void groundLine(Col a, Col b, double ax, double az, double bx, double bz, double y0, double y1, int argb, float w, boolean xray) {
        double ga = Ground.y(a.x(), a.z()), gb = Ground.y(b.x(), b.z());
        if (Double.isNaN(ga) || Double.isNaN(gb)) return;
        ga = clamp(ga, y0, y1) + 0.06;
        gb = clamp(gb, y0, y1) + 0.06;
        line(ax, ga, az, bx, gb, bz, argb, w, xray);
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

    private static void draft(SelectionTool tool) {
        List<Col> pts = tool.draft();
        int y0 = tool.drawMinY(), y1 = tool.drawMaxY() + 1;
        double ref = tool.draftY() + 0.02;
        Picking.Handle h = tool.hover();
        for (int i = 0; i < pts.size(); i++) {
            Col c = pts.get(i);
            boolean closeHover = i == 0 && h != null && h.index() == 0 && pts.size() >= 3;
            box(c.x(), y0, c.z(), c.x() + 1, y1, c.z() + 1, closeHover ? HOVER : DRAFT, closeHover ? 3.5f : 2f, true);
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
            Shape s = r.shape().toPolygon();
            List<Col> pts = s.points();
            double y0 = s.minY(), y1 = s.maxY() + 1;
            double ref = clamp(Math.floor(cam.y) - 1, y0, y1) + 0.03;
            boolean box = r.shape().isCuboid();
            for (int i = 0; i < pts.size(); i++) {
                Col a = pts.get(i), b = pts.get((i + 1) % pts.size());
                // boxes are drawn round their blocks, polygons through their corner blocks' middles
                double ax = box ? edgeX(a, s, true) : a.x() + 0.5, az = box ? edgeZ(a, s, true) : a.z() + 0.5;
                double bx = box ? edgeX(b, s, true) : b.x() + 0.5, bz = box ? edgeZ(b, s, true) : b.z() + 0.5;
                if (all) wall(ax, az, bx, bz, y0, y1, ref, alpha(own, isHover ? 0.34 : 0.22));
                groundLine(a, b, ax, az, bx, bz, y0, y1, c, w + (all ? 0.5f : 0f), all);
                line(ax, ref, az, bx, ref, bz, c, w, true);
                if (Math.abs(y1 - cam.y) < 96) line(ax, y1, az, bx, y1, bz, c, w, all);
                if (Math.abs(y0 - cam.y) < 96) line(ax, y0, az, bx, y0, bz, c, w, all);
                line(ax, y0, az, ax, y1, az, alpha(c, all ? 0.8 : 1), all ? 1.5f : w, false);
            }
        }
    }

    private static double edgeX(Col c, Shape s, boolean box) {
        return c.x() == s.maxX() ? c.x() + 1 : c.x();
    }

    private static double edgeZ(Col c, Shape s, boolean box) {
        return c.z() == s.maxZ() ? c.z() + 1 : c.z();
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

    private static void emitLines(MultiBufferSource src, RenderType type, List<Line> list, PoseStack.Pose pose, Vec3 cam) {
        if (list.isEmpty()) return;
        VertexConsumer vc = src.getBuffer(type);
        for (Line l : list) {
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
