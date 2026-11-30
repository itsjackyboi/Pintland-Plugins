package com.pintland.log.client.screen;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import com.pintland.log.common.Looks;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Png;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The sketch maker: what the player saw, drawn in a look of their choosing (pencil,
 * pen, watercolour, ink wash, coloured pencil, charcoal, marker, pastel), tuned with sliders.
 * No drawing by hand: the look does the drawing. Saving (or leaving) asks which tab it goes in;
 * it is also kept in the Gallery.
 */
public final class SketchScreen extends Screen {

    private static final Identifier PREVIEW = Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID, "dynamic/sketch_preview");
    private static final String[] SLIDERS = {"Stroke", "Line", "Shading", "Contrast", "Colour", "Paper", "Grain", "Border"};
    private static final int OUT_W = 360;

    private final ViewfinderScreen.Shot shot;
    private final String tab;
    private int look;
    private int[] v;
    private String caption = "";
    private int[] rendered;
    private int rw, rh;
    private NativeImage image;
    private DynamicTexture texture;
    private boolean dirty = true;
    private java.util.concurrent.CompletableFuture<int[]> pending;
    private int pendingW, pendingH;
    private long changedAt;

    /** From the book's "+ New sketch": raise the camera first, then come back here. */
    public SketchScreen(Messages.Entry ignored, String tab) {
        super(Component.literal("Sketch"));
        this.shot = null;
        this.tab = tab;
    }

    private SketchScreen(ViewfinderScreen.Shot shot, String tab) {
        super(Component.literal("Sketch"));
        this.shot = shot;
        this.tab = tab;
        loadDefaults();
    }

    public static SketchScreen fromShot(ViewfinderScreen.Shot shot, String tab) {
        return new SketchScreen(shot, tab);
    }

    private void loadDefaults() {
        Looks.Params p = Looks.Params.defaults(Looks.IDS[look]);
        v = new int[] {p.line(), p.edge(), p.hatch(), p.contrast(), p.color(), p.paper(), p.grain(), p.vignette()};
        changed();
    }

    private void changed() {
        dirty = true;
        changedAt = System.currentTimeMillis();
    }

    private Looks.Params params() {
        return new Looks.Params(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7]);
    }

    private int panelX() {
        return width - 136;
    }

    @Override
    protected void init() {
        if (shot == null) { // a new sketch starts with the camera
            minecraft.setScreen(null);
            ViewfinderScreen.openForSketch(s -> Minecraft.getInstance().setScreen(fromShot(s, tab)));
            return;
        }
        int x = panelX(), y = 18;
        for (int i = 0; i < Looks.IDS.length; i++) {
            int k = i;
            addRenderableWidget(Button.builder(Component.literal((look == i ? "> " : "") + Looks.NAMES[i]), b -> {
                look = k;
                loadDefaults();
                rebuildWidgets();
            }).bounds(x + (i % 2) * 66, y + (i / 2) * 16, 64, 15).build());
        }
        int sy = y + 5 * 16 + 4;
        for (int i = 0; i < SLIDERS.length; i++) {
            int k = i, col = i % 2, row = i / 2;
            int min = i == 0 ? 1 : 0, max = i == 0 ? 4 : 100, step = i == 0 ? 1 : 10;
            int bx = x + col * 66, by = sy + row * 24;
            addRenderableWidget(Button.builder(Component.literal("-"), b -> { v[k] = Math.max(min, v[k] - step); changed(); }).bounds(bx, by + 9, 14, 14).build());
            addRenderableWidget(Button.builder(Component.literal("+"), b -> { v[k] = Math.min(max, v[k] + step); changed(); }).bounds(bx + 50, by + 9, 14, 14).build());
        }
        int cy = sy + 4 * 24 + 2;
        EditBox cap = new EditBox(font, x, cy, 130, 14, Component.literal("Caption"));
        cap.setHint(Component.literal("Name this sketch..."));
        cap.setMaxLength(48);
        cap.setValue(caption);
        cap.setResponder(s -> caption = s);
        addRenderableWidget(cap);
        int by = Math.min(height - 20, cy + 18);
        addRenderableWidget(Button.builder(Component.literal("Retake"), b -> {
            release();
            minecraft.setScreen(null);
            ViewfinderScreen.openForSketch(s -> Minecraft.getInstance().setScreen(fromShot(s, tab)));
        }).bounds(x, by, 64, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Save..."), b -> pickTab()).bounds(x + 66, by, 64, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Discard"), b -> {
            release();
            LogClient.get().showNotice("Sketch thrown away.");
            minecraft.setScreen(null);
        }).bounds(x + 132, by, 50, 16).build());
    }

    private void render(boolean finalQuality) {
        int w = finalQuality ? OUT_W : 240;
        int h = (int) Math.round(w * (double) shot.h() / shot.w());
        rendered = Looks.apply(Looks.IDS[look], params(), shot.argb(), shot.w(), shot.h(), w, h);
        rw = w;
        rh = h;
    }

    private void upload() {
        if (image == null || image.getWidth() != rw || image.getHeight() != rh) {
            release();
            image = new NativeImage(rw, rh, true);
            texture = new DynamicTexture(() -> "pintland_log sketch", image);
            Minecraft.getInstance().getTextureManager().register(PREVIEW, texture);
        }
        for (int i = 0; i < rendered.length; i++) {
            image.setPixel(i % rw, i / rw, rendered[i]);
        }
        texture.upload();
    }

    /** Save: into the Gallery first, then the last page of a tab if one is picked. */
    private void pickTab() {
        minecraft.setScreen(new TabPickerScreen(this, "photos".equals(tab) || "sketches".equals(tab) ? null : tab, chosen -> {
            if (chosen == null) {
                release();
                LogClient.get().showNotice("Sketch thrown away.");
                minecraft.setScreen(new LogBookScreen(tab));
                return;
            }
            save(chosen);
        }, true));
    }

    private void save(String into) {
        if (dirty || pending != null || rendered == null || rw != OUT_W) {
            render(true);
        }
        JsonObject meta = shot.facts() == null ? new JsonObject() : shot.facts().deepCopy();
        meta.addProperty("sketchLook", Looks.IDS[look]);
        meta.add("lookParams", params().toJson());
        // made to fit the server's size limit: a detailed sketch is never refused for its size
        com.pintland.log.client.custom.Pictures.Saved s = com.pintland.log.client.custom.Pictures.toGallery(rw, rh, rendered,
                caption.isBlank() ? null : caption.strip(), meta);
        com.pintland.log.client.custom.Pictures.file(s, into);
        ViewfinderScreen.afterUpload(s.id, shot);
        release();
        LogClient.get().showNotice("photos".equals(into) ? "Sketched into your Gallery." : "Sketched into your Gallery, and on the last page of the tab.");
        minecraft.setScreen(LogBookScreen.atEnd(into, s.id));
    }

    private void release() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(PREVIEW);
            texture = null;
            image = null;
        }
    }

    @Override
    public void onClose() {
        save("photos"); // leaving keeps it: straight into the Gallery (Discard is its own button)
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0302014);
        // The drawing takes a moment: it's made off the render thread and swapped in when done.
        if (shot != null && dirty && pending == null && System.currentTimeMillis() - changedAt > 80) {
            dirty = false;
            String lk = Looks.IDS[look];
            Looks.Params pp = params();
            int w = OUT_W, h = (int) Math.round(w * (double) shot.h() / shot.w());
            pending = java.util.concurrent.CompletableFuture.supplyAsync(() -> Looks.apply(lk, pp, shot.argb(), shot.w(), shot.h(), w, h));
            pendingW = w;
            pendingH = h;
        }
        if (pending != null && pending.isDone()) {
            try {
                rendered = pending.join();
                rw = pendingW;
                rh = pendingH;
                upload();
            } catch (RuntimeException e) {
                LogClient.LOG.warn("Sketch preview failed", e);
            }
            pending = null;
        }
        int x = panelX();
        g.drawString(font, pending != null || dirty ? "Sketch from life  (drawing...)" : "Sketch from life", 8, 6, 0xFFE6D6B4, false);
        if (texture != null) {
            int maxW = x - 20, maxH = height - 30;
            float s = Math.min(maxW / (float) rw, maxH / (float) rh);
            int dw = (int) (rw * s), dh = (int) (rh * s);
            int px = 10 + (maxW - dw) / 2, py = 20 + (maxH - dh) / 2;
            g.fill(px + 3, py + 3, px + dw + 3, py + dh + 3, 0x60000000);
            g.blit(RenderPipelines.GUI_TEXTURED, PREVIEW, px, py, 0, 0, dw, dh, dw, dh);
        }
        g.drawString(font, "Look", x, 8, 0xFFB8A888, false);
        int sy = 18 + 5 * 16 + 4;
        for (int i = 0; i < SLIDERS.length; i++) {
            int bx = x + (i % 2) * 66, by = sy + (i / 2) * 24;
            g.drawString(font, SLIDERS[i], bx + 1, by, 0xFFB8A888, false);
            g.drawCenteredString(font, String.valueOf(v == null ? 0 : v[i]), bx + 32, by + 12, 0xFFE6D6B4);
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
