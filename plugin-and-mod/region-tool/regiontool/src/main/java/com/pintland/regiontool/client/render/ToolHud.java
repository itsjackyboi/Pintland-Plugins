package com.pintland.regiontool.client.render;

import com.pintland.regiontool.client.Keys;
import com.pintland.regiontool.client.SelectionTool;
import com.pintland.regiontool.client.ToolClient;
import com.pintland.regiontool.client.screen.EditorScreen;
import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Ray;
import com.pintland.regiontool.common.geom.V3;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Picking;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;

/**
 * The on-screen part: a panel with the size and corners, overlap and sync status and hints; the
 * region labels on the overlay; and, when you point at a region, a panel explaining its priority and
 * whether it counts as a neighbour.
 */
public final class ToolHud {
    private ToolHud() {}

    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFB8C4D0, GREEN = 0xFF7CFF8A, RED = 0xFFFF6B6B, YELLOW = 0xFFFFE04F,
            ORANGE = 0xFFFFB060, BG = 0xA0101418, VIOLET = 0xFFD2B0FF;

    // camera matrices from the last frame, for putting labels over regions
    private static final Matrix4f view = new Matrix4f(), proj = new Matrix4f();
    private static Vec3 camPos = Vec3.ZERO;
    private static boolean haveCamera;

    public static void captureCamera(Matrix4fc viewMatrix, Matrix4fc projection, Vec3 cam) {
        view.set(viewMatrix);
        proj.set(projection);
        camPos = cam;
        haveCamera = true;
    }

    /**
     * The ray from the camera through a point on the screen (GUI coordinates), using last frame's
     * camera. This is how the editor's free mouse cursor points into the world.
     */
    public static Ray rayThrough(double gx, double gy, int guiW, int guiH) {
        if (!haveCamera || guiW <= 0 || guiH <= 0) return null;
        Matrix4f inv = new Matrix4f(proj).mul(view).invert();
        float nx = (float) (gx / guiW * 2 - 1), ny = (float) (1 - gy / guiH * 2);
        Vector4f a = new Vector4f(nx, ny, -1f, 1f);
        inv.transform(a);
        a.div(a.w);
        Vector4f b = new Vector4f(nx, ny, 1f, 1f);
        inv.transform(b);
        b.div(b.w);
        V3 dir = new V3(b.x - a.x, b.y - a.y, b.z - a.z);
        if (dir.length() < 1e-9) return null;
        return new Ray(new V3(camPos.x, camPos.y, camPos.z), dir);
    }

    /** Where a world point lands on screen, in GUI coordinates, or null when it is behind the camera. */
    public static double[] project(double wx, double wy, double wz, int guiW, int guiH) {
        if (!haveCamera) return null;
        Vector4f v = new Vector4f((float) (wx - camPos.x), (float) (wy - camPos.y), (float) (wz - camPos.z), 1f);
        new Matrix4f(proj).mul(view).transform(v);
        if (v.w <= 0.05f) return null;
        return new double[] {(v.x / v.w * 0.5 + 0.5) * guiW, (1 - (v.y / v.w * 0.5 + 0.5)) * guiH};
    }

    /** Set by the editor every frame: the mouse cursor, which picks labels instead of the screen centre. */
    private static double[] pointer;

    public static void setPointer(double[] p) {
        pointer = p;
    }

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        SelectionTool tool = SelectionTool.get();
        String note = tool.note();
        boolean editor = mc.screen instanceof EditorScreen;
        if (!editor) pointer = null;
        if (!tool.active() || !ToolClient.get().allowed()) {
            if (note != null && mc.screen == null) toast(g, mc.font, note);
            return;
        }
        if (mc.options.hideGui && !editor) return;
        Font font = mc.font;
        if (tool.tool() == SelectionTool.Tool.HEIGHT && tool.shape() != null) heightLabels(g, font, tool);
        if (editor) {
            // the editor draws its own panels; only the region labels belong out in the world
            if (tool.arenaMode() || tool.overlay() || tool.highlightAll() || tool.tool() == SelectionTool.Tool.PICK) labels(g, font, tool);
            else tool.setLabelHover(null);
            return;
        }
        if (tool.arenaMode() || tool.overlay() || tool.highlightAll()) labels(g, font, tool);
        else tool.setLabelHover(null); // no labels, so none under the crosshair
        panel(g, font, tool, note);
        if (tool.arenaMode()) {
            String tag = "PLAY AREAS";
            int tw = font.width(tag), tx = (g.guiWidth() - tw) / 2;
            g.fill(tx - 8, 4, tx + tw + 8, 19, 0xE06A3FB5);
            g.renderOutline(tx - 8, 4, tw + 16, 15, 0xFFE2CFFF);
            g.drawString(font, tag, tx, 8, WHITE, false);
            if (tool.hoverArena() != null) box(g, font, List.of(new Object[] {tool.hoverArena().name(), WHITE},
                    new Object[] {EditorScreen.about(tool.hoverArena()), GREY}, new Object[] {"Click: load it to edit.", WHITE}));
            else if (tool.hoverRegion() != null) box(g, font, List.of(new Object[] {tool.hoverRegion().id(), WHITE},
                    new Object[] {"A real region, shown as a guide. Nothing you do here changes it.", GREY}, new Object[] {"Click: pick it, to copy it in the editor.", WHITE}));
        } else if (tool.hoverRegion() != null) explainer(g, font, tool, tool.hoverRegion());
    }

    // ---- the main panel -----------------------------------------------------------------------

    private static void panel(GuiGraphics g, Font font, SelectionTool tool, String note) {
        List<Object[]> rows = new ArrayList<>(); // {text, colour}
        boolean poly = tool.mode() == SelectionTool.Mode.POLYGON;
        boolean arena = tool.arenaMode();
        rows.add(new Object[] {(arena ? "Play areas: " : "Region Tool: ") + (poly ? "Polygon" : "Box") + "  (" + key(Keys.MODE) + " switches)", arena ? VIOLET : WHITE});
        Shape s = tool.shape();
        if (tool.draft() != null) {
            rows.add(new Object[] {"Drawing: " + tool.draft().size() + " corner" + (tool.draft().size() == 1 ? "" : "s")
                    + ". Click the first corner or right-click to close.", ORANGE});
        } else if (s == null) {
            rows.add(new Object[] {poly ? "Click blocks to place corners." : "Click a block and drag to another.", GREY});
        } else {
            long cols = PolygonMath.columns(s);
            rows.add(new Object[] {"Size " + s.width() + " x " + s.height() + " x " + s.depth() + "   "
                    + (s.isPolygon() ? s.points().size() + " corners   " : "") + String.format("%,d", cols) + " blocks per layer", WHITE});
            if (s.isCuboid()) {
                rows.add(new Object[] {"From " + s.minX() + ", " + s.minY() + ", " + s.minZ() + "  to  " + s.maxX() + ", " + s.maxY() + ", " + s.maxZ(), GREY});
            } else {
                rows.add(new Object[] {"Bottom y " + s.minY() + ", top y " + s.maxY() + "   (x " + s.minX() + " to " + s.maxX() + ", z " + s.minZ() + " to " + s.maxZ() + ")", GREY});
                if (!arena && PolygonMath.edgesCross(s.points())) {
                    rows.add(new Object[] {"Some edges cross. WorldGuard may not cover what you expect.", YELLOW});
                }
            }
        }
        if (arena) {
            String name = tool.form().name();
            rows.add(new Object[] {(tool.arenaId() == null ? "New play area" : "Editing") + (name.isBlank() ? "" : tool.arenaId() == null ? ": " + name : " " + name), GREY});
            for (String w : tool.arenaWarnings()) rows.add(new Object[] {w, YELLOW});
            if (s != null && tool.draft() == null) rows.add(tool.arenaSaved() ? new Object[] {"Saved", GREEN} : new Object[] {"Not saved yet (" + key(Keys.SEND) + ")", ORANGE});
        } else rows.add(new Object[] {(tool.editingId() == null ? "New region" : "Editing " + tool.editingId()) + ", priority " + tool.myPriority(), GREY});
        if (!arena && s != null && tool.draft() == null) {
            List<Messages.Clash> clashes = tool.clashes();
            if (!clashes.isEmpty()) {
                StringBuilder sb = new StringBuilder("Shares blocks with ");
                for (int i = 0; i < clashes.size() && i < 3; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(clashes.get(i).regionId()).append(" (").append(clashes.get(i).columns()).append(")");
                }
                if (clashes.size() > 3) sb.append(" and ").append(clashes.size() - 3).append(" more");
                rows.add(new Object[] {sb.toString(), RED});
            } else {
                long n = ToolClient.get().regions().stream().filter(tool::isNeighbour).count();
                rows.add(new Object[] {"No overlap with neighbours (" + n + " nearby at priority " + tool.myPriority() + ")", GREEN});
            }
            rows.add(tool.synced() ? new Object[] {"Matches your WorldEdit selection", GREEN}
                    : new Object[] {"Not sent to WorldEdit yet (" + key(Keys.SEND) + ")", GREY});
        }
        if (note != null) rows.add(new Object[] {note, YELLOW});
        rows.add(new Object[] {"Click: place or drag   " + key(Keys.MOVE) + "+drag: move   Scroll: push a wall   Arrows: nudge", GREY});
        if (arena) rows.add(new Object[] {key(Keys.SEND) + ": save   " + key(Keys.OVERLAY) + ": real regions   " + key(Keys.ARENAS) + ": back to Regions   Ctrl+"
                + key(Keys.UNDO) + " / Ctrl+" + key(Keys.REDO) + ": undo, redo", GREY});
        else rows.add(new Object[] {key(Keys.SEND) + ": send   " + key(Keys.DEFINE) + ": define   " + key(Keys.OVERLAY) + ": regions   "
                + (ToolClient.get().arenas() ? key(Keys.ARENAS) + ": play areas   " : "") + "Ctrl+"
                + key(Keys.UNDO) + " / Ctrl+" + key(Keys.REDO) + ": undo, redo", GREY});

        int maxW = Math.min(g.guiWidth() / 2 - (arena ? font.width("PLAY AREAS") / 2 + 20 : 0), 360); // beside the tag, not under it
        List<Object[]> wrapped = new ArrayList<>();
        int w = 0;
        for (Object[] r : rows) {
            for (FormattedCharSequence line : font.split(Component.literal((String) r[0]), maxW)) {
                wrapped.add(new Object[] {line, r[1]});
                w = Math.max(w, font.width(line));
            }
        }
        int x = 6, y = 6, lh = font.lineHeight + 2;
        g.fill(x - 3, y - 3, x + w + 3, y + wrapped.size() * lh + 1, BG);
        for (Object[] r : wrapped) {
            g.drawString(font, (FormattedCharSequence) r[0], x, y, (Integer) r[1], false);
            y += lh;
        }
    }

    // ---- pointing at a region: what priority means here ---------------------------------------

    private static void explainer(GuiGraphics g, Font font, SelectionTool tool, Messages.Region r) {
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[] {r.id(), WHITE});
        String kind = r.shape().isCuboid() ? "Box" : "Polygon, " + r.shape().points().size() + " corners";
        rows.add(new Object[] {kind + ", priority " + r.priority() + (r.parent() == null ? "" : ", inside parent " + r.parent()), GREY});
        String border = Neighbours.normalise(r.border());
        boolean n = tool.isNeighbour(r);
        String why = switch (border) {
            case Neighbours.ON -> "Neighbour: yes, always (set with " + key(Keys.NEIGHBOUR) + "). Your region can't share any blocks with it.";
            case Neighbours.OFF -> "Neighbour: no, never (set with " + key(Keys.NEIGHBOUR) + "). Your region may overlap it.";
            default -> n
                    ? "Neighbour: yes. It has the same priority as yours (" + tool.myPriority() + "), so your region can't share any blocks with it."
                    : "Neighbour: no. Its priority (" + r.priority() + ") is different from yours (" + tool.myPriority()
                            + "), so your region may sit inside it or around it.";
        };
        rows.add(new Object[] {why, n ? ORANGE : GREEN});
        rows.add(new Object[] {"How priority works: where two regions overlap, the one with the higher priority wins. "
                + "Regions with the same priority are neighbours, like towns side by side, and may not overlap. "
                + "To put a region inside another, like a tavern in a town, give it a different priority.", GREY});
        rows.add(new Object[] {"Click: load it to edit.   " + key(Keys.NEIGHBOUR) + ": neighbour setting (now "
                + switch (border) { case Neighbours.ON -> "always"; case Neighbours.OFF -> "never"; default -> "auto, by priority"; } + ")", WHITE});
        box(g, font, rows);
    }

    /** A block of text in the top right corner. */
    private static void box(GuiGraphics g, Font font, List<Object[]> rows) {
        int maxW = Math.min(g.guiWidth() / 2 - 20, 300);
        List<Object[]> wrapped = new ArrayList<>();
        int w = 0;
        for (Object[] row : rows) {
            for (FormattedCharSequence line : font.split(Component.literal((String) row[0]), maxW)) {
                wrapped.add(new Object[] {line, row[1]});
                w = Math.max(w, font.width(line));
            }
        }
        int lh = font.lineHeight + 2;
        int x = g.guiWidth() - w - 9, y = 6;
        g.fill(x - 3, y - 3, x + w + 3, y + wrapped.size() * lh + 1, BG);
        for (Object[] row : wrapped) {
            g.drawString(font, (FormattedCharSequence) row[0], x, y, (Integer) row[1], false);
            y += lh;
        }
    }

    // ---- region labels ------------------------------------------------------------------------

    /** The height each handle stands for, written beside it. Every corner when there are few, else the one in use. */
    private static void heightLabels(GuiGraphics g, Font font, SelectionTool tool) {
        Shape s = tool.shape().toPolygon();
        double us = EditorScreen.uiScale();
        Picking.Handle h = tool.hover();
        V3 eye = new V3(camPos.x, camPos.y, camPos.z);
        for (int i = 0; i < s.points().size(); i++) {
            boolean mine = tool.corner() == i || h != null && h.index() == i;
            if (!mine && s.points().size() > 12) continue;
            for (int up = 0; up < 2; up++) {
                double[] at = Picking.cornerXZ(s, i);
                double[] p = project(at[0], Picking.handleY(s, i, up == 1, eye), at[1], g.guiWidth(), g.guiHeight());
                if (p == null) continue;
                String text = up == 1 ? "top " + s.topAt(i) : "bottom " + s.bottomAt(i);
                g.pose().pushMatrix();
                g.pose().translate((float) p[0], (float) p[1]);
                g.pose().scale((float) us, (float) us);
                g.fill(11, -6, 17 + font.width(text), 6, mine ? 0xD0303844 : 0x90101418);
                g.drawString(font, text, 14, -4, mine ? WHITE : up == 1 ? 0xFF8FD8FF : 0xFFFFC27A, false);
                g.pose().popMatrix();
            }
        }
    }

    /** @param key the region's id, or "arena:" and the play area's id */
    private record Label(String key, String text, int colour, int sx, int sy, double dist) {}

    /** Something with a name out in the world. */
    private record Named(String key, String text, int colour, List<Shape> parts) {}

    private static List<Named> named(SelectionTool tool) {
        List<Named> out = new ArrayList<>();
        if (tool.arenaMode()) {
            for (Messages.Arena a : ToolClient.get().arenaList()) {
                if (a.id().equals(tool.arenaId()) && !tool.parts().isEmpty()) continue;
                out.add(new Named("arena:" + a.id(), a.name() + (a.enabled() ? "" : "  (off)"),
                        tool.highlightAll() ? RegionColours.ofArena(a.id()) : a.enabled() ? VIOLET : 0xFFA79FB5, a.parts()));
            }
            if (tool.overlay()) for (Messages.Region r : ToolClient.get().regions()) out.add(new Named(r.id(), r.id() + "  (real region)", 0xFF93A2B2, r.parts()));
            return out;
        }
        for (Messages.Region r : ToolClient.get().regions()) {
            out.add(new Named(r.id(), r.id() + "  (priority " + r.priority() + ")",
                    tool.highlightAll() ? RegionColours.of(r.id()) : tool.isNeighbour(r) ? ORANGE : 0xFFC8D6E5, r.parts()));
        }
        return out;
    }

    /**
     * Region names out in the world. Each sits on the ground at a spot inside its town (or at your
     * height if that chunk isn't loaded). Nearer towns go first, and a label that would cover one
     * already drawn is skipped, like a map, so they never pile up. The one being pointed at always shows.
     */
    private static void labels(GuiGraphics g, Font font, SelectionTool tool) {
        String underCrosshair = null;
        if (haveCamera) {
            int cx = pointer != null ? (int) pointer[0] : g.guiWidth() / 2, cy = pointer != null ? (int) pointer[1] : g.guiHeight() / 2;
            Matrix4f m = new Matrix4f(proj).mul(view);
            double us = EditorScreen.uiScale(); // in the editor, labels match the editor's interface size
            List<Label> found = new ArrayList<>();
            for (Named r : named(tool)) {
                Shape s = r.parts().stream().min(java.util.Comparator.comparingInt(x -> -x.maxY())).get(); // the part nearest the sky
                Col a = Ground.anchor(s);
                double ground = Ground.y(a.x(), a.z());
                double wy = Double.isNaN(ground) ? camPos.y + 3 : ground + 1.5;
                wy = Math.max(s.minY(), Math.min(s.maxY() + 1, wy));
                double wx = a.x() + 0.5, wz = a.z() + 0.5;
                Vector4f v = new Vector4f((float) (wx - camPos.x), (float) (wy - camPos.y), (float) (wz - camPos.z), 1f);
                m.transform(v);
                if (v.w <= 0.05f) continue; // behind the camera
                float nx = v.x / v.w, ny = v.y / v.w;
                if (nx < -1.1f || nx > 1.1f || ny < -1.1f || ny > 1.1f) continue;
                int sx = (int) ((nx * 0.5f + 0.5f) * g.guiWidth());
                int sy = (int) ((1f - (ny * 0.5f + 0.5f)) * g.guiHeight());
                double d = Math.sqrt((wx - camPos.x) * (wx - camPos.x) + (wz - camPos.z) * (wz - camPos.z));
                found.add(new Label(r.key(), r.text(), r.colour(), sx, sy, d));
            }
            // the label under the pointer first, then nearest first
            Label pointed = null;
            for (Label l : found) {
                double hw = (font.width(l.text()) / 2.0 + 3) * us;
                if (cx >= l.sx() - hw && cx <= l.sx() + hw && cy >= l.sy() - 6 * us && cy <= l.sy() + 7 * us
                        && (pointed == null || l.dist() < pointed.dist())) pointed = l;
            }
            if (pointed != null) underCrosshair = pointed.key();
            Label first = pointed;
            found.sort((x, y) -> x == first ? -1 : y == first ? 1 : Double.compare(x.dist(), y.dist()));
            List<int[]> placed = new ArrayList<>();
            for (Label l : found) {
                int tw = font.width(l.text());
                int hw = (int) Math.ceil((tw / 2.0 + 3) * us), top = (int) Math.ceil(6 * us), bottom = (int) Math.ceil(9 * us);
                int[] rect = {l.sx() - hw - 1, l.sy() - top - 1, l.sx() + hw + 1, l.sy() + bottom + 1};
                boolean picked = l == pointed || (tool.hoverRegion() != null && tool.hoverRegion().id().equalsIgnoreCase(l.key()))
                        || (tool.hoverArena() != null && l.key().equals("arena:" + tool.hoverArena().id()));
                boolean clear = true;
                for (int[] o : placed) {
                    if (rect[0] < o[2] && o[0] < rect[2] && rect[1] < o[3] && o[1] < rect[3]) {
                        clear = false;
                        break;
                    }
                }
                if (!clear && !picked) continue;
                placed.add(rect);
                int col = l.colour();
                g.pose().pushMatrix();
                g.pose().translate(l.sx(), l.sy());
                g.pose().scale((float) us, (float) us);
                g.fill(-tw / 2 - 3, -6, tw / 2 + 3, 7, picked ? 0xD0303844 : 0x90101418);
                if (picked) g.renderOutline(-tw / 2 - 3, -6, tw + 6, 13, 0xFFFFE04F);
                if (tool.highlightAll() && (!tool.arenaMode() || l.key().startsWith("arena:"))) g.fill(-tw / 2 - 3, 7, tw / 2 + 3, 9, col); // a colour bar matching its walls
                g.drawString(font, l.text(), -tw / 2, -4, picked ? WHITE : col, false);
                g.pose().popMatrix();
            }
        }
        tool.setLabelHover(underCrosshair);
    }

    /** A short message while the tool is off (for example, no plugin on this server). */
    private static void toast(GuiGraphics g, Font font, String note) {
        int w = font.width(note);
        int x = (g.guiWidth() - w) / 2, y = g.guiHeight() - 72;
        g.fill(x - 4, y - 3, x + w + 4, y + font.lineHeight + 2, BG);
        g.drawString(font, note, x, y, YELLOW, false);
    }

    private static String key(KeyMapping k) {
        return k.getTranslatedKeyMessage().getString();
    }
}
