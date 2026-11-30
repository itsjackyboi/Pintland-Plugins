package com.pintland.log.client.screen;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import com.pintland.log.client.custom.BookTabs;
import com.pintland.log.common.PhotoStyle;
import com.pintland.log.common.Png;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
 * Developing a picture: a camera shot from the viewfinder, or an image from the player's
 * computer (dropped on the window or chosen). Pick a film look, tune it, write a caption, choose
 * the tab, and pin it in the book. A camera shot can be turned into a sketch instead.
 *
 * <p>Images from the computer are shrunk and re-encoded as a fresh PNG here, so nothing hidden in
 * the original file (such as where a photo was taken) ever leaves the player's computer.
 */
public final class PhotoScreen extends Screen {

    private static final Identifier PREVIEW = Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID, "dynamic/photo_preview");
    private static final String[] SLIDERS = {"warmth", "fade", "contrast", "grain", "vignette", "pixel"};

    private final ViewfinderScreen.Shot shot;
    private final boolean upload;
    private String tab;
    private int style;
    private int[] params;
    private String shape;
    private EditBox caption;
    private String captionText = "";
    private PhotoStyle.Result result;
    private NativeImage image;
    private DynamicTexture texture;
    private boolean dirty = true;
    /** A camera shot is in the Gallery from the moment it's taken; changes here update it. */
    private com.pintland.log.client.custom.Pictures.Saved saved;
    private String savedSig;

    public PhotoScreen(ViewfinderScreen.Shot shot, String tab) {
        this(shot, tab, false);
    }

    private PhotoScreen(ViewfinderScreen.Shot shot, String tab, boolean upload) {
        super(Component.literal("Develop"));
        this.shot = shot;
        this.upload = upload;
        this.tab = tab == null ? "photos" : tab;
        this.shape = shot.shape() == null ? "4:3" : shot.shape();
        this.style = upload ? 5 : 0; // uploads start plain, camera shots as instant photos
        loadDefaults();
        if (!upload) { // saved to the Gallery straight away, before any choices
            result = PhotoStyle.render(PhotoStyle.IDS[style], params(), shot.argb(), shot.w(), shot.h(), shape, 256);
            saved = com.pintland.log.client.custom.Pictures.toGallery(result.w(), result.h(), result.argb(), null, meta());
            savedSig = sig();
            ViewfinderScreen.afterUpload(saved.id, shot);
        }
    }

    /** What the picture looks like now, to tell whether the Gallery copy needs updating. */
    private String sig() {
        return style + java.util.Arrays.toString(params) + shape + "|" + captionText.strip();
    }

    private JsonObject meta() {
        JsonObject meta = shot.facts() == null ? new JsonObject() : shot.facts().deepCopy();
        meta.addProperty("photoStyle", PhotoStyle.IDS[style]);
        if (upload) {
            meta.addProperty("upload", true);
            meta.remove("subjects");
        }
        return meta;
    }

    /** Open a picture from the player's computer. Returns an error message, or null. */
    public static String fromFile(Path file, String tab) {
        try {
            if (Files.size(file) > 25L * 1024 * 1024) {
                return "That file is too big to be a picture for the book.";
            }
            BufferedImage img = javax.imageio.ImageIO.read(file.toFile());
            if (img == null) {
                return "That isn't a picture the book can read (try PNG or JPEG).";
            }
            int w = img.getWidth(), h = img.getHeight();
            int[] px = img.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) {
                px[i] |= 0xFF000000;
            }
            double ar = w / (double) h;
            String shape = ar > 1.5 ? "wide" : ar > 1.1 ? "4:3" : ar > 0.9 ? "square" : "portrait";
            Minecraft.getInstance().setScreen(new PhotoScreen(new ViewfinderScreen.Shot(px, w, h, new JsonObject(), shape), tab, true));
            return null;
        } catch (Exception e) {
            return "Could not open that picture: " + e.getMessage();
        }
    }

    /** The system file chooser (LWJGL's tinyfd, which Minecraft already ships). */
    public static void choose(String tab) {
        String f = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Choose a picture for your journal", "", null, null, false);
        if (f != null) {
            String err = fromFile(Path.of(f), tab);
            if (err != null) {
                LogClient.get().showNotice(err);
            }
        }
    }

    private void loadDefaults() {
        PhotoStyle.Params d = PhotoStyle.Params.defaults(PhotoStyle.IDS[style]);
        params = new int[] {d.warmth(), d.fade(), d.contrast(), d.grain(), d.vignette(), d.pixel()};
        dirty = true;
    }

    private PhotoStyle.Params params() {
        return new PhotoStyle.Params(params[0], params[1], params[2], params[3], params[4], params[5]);
    }

    @Override
    protected void init() {
        int x = width / 2 + 20, y = Math.max(6, height / 2 - 110);
        addRenderableWidget(Button.builder(Component.literal("Look: " + PhotoStyle.NAMES[style]), b -> {
            style = (style + 1) % PhotoStyle.IDS.length;
            loadDefaults();
            rebuildWidgets();
        }).bounds(x, y, 150, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Shape: " + shape), b -> {
            int i = java.util.Arrays.asList(PhotoStyle.SHAPES).indexOf(shape);
            shape = PhotoStyle.SHAPES[(i + 1) % PhotoStyle.SHAPES.length];
            dirty = true;
            rebuildWidgets();
        }).bounds(x, y + 20, 150, 18).build());
        for (int i = 0; i < SLIDERS.length; i++) {
            int k = i;
            int step = i == 5 ? 1 : 10, max = i == 5 ? 6 : 100, min = i == 5 ? 1 : 0;
            addRenderableWidget(Button.builder(Component.literal("-"), b -> { params[k] = Math.max(min, params[k] - step); dirty = true; })
                    .bounds(x, y + 42 + i * 17, 16, 15).build());
            addRenderableWidget(Button.builder(Component.literal("+"), b -> { params[k] = Math.min(max, params[k] + step); dirty = true; })
                    .bounds(x + 134, y + 42 + i * 17, 16, 15).build());
        }
        caption = new EditBox(font, x, y + 146, 150, 15, Component.literal("Caption"));
        caption.setHint(Component.literal("Write a caption..."));
        caption.setMaxLength(60);
        caption.setValue(captionText);
        caption.setResponder(v -> captionText = v);
        addRenderableWidget(caption);
        addRenderableWidget(Button.builder(Component.literal(upload ? "Put it in the book..." : "Add to a tab..."), b -> pickTab())
                .bounds(x, y + 164, 150, 18).build());
        if (!upload) {
            addRenderableWidget(Button.builder(Component.literal("Sketch it instead"), b -> {
                retract();
                release();
                minecraft.setScreen(SketchScreen.fromShot(shot, tab));
            }).bounds(x, y + 184, 73, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Retake"), b -> {
                retract();
                release();
                ViewfinderScreen.open(tab);
            }).bounds(x + 77, y + 184, 73, 18).build());
        }
    }

    /** Retake or sketch instead: the first shot goes to the Trash (still restorable). */
    private void retract() {
        if (saved != null) {
            com.pintland.log.client.custom.Pictures.retract(saved);
            LogClient.get().showNotice("The first shot is in the Trash if you want it back.");
            saved = null;
        }
    }

    /** "Add it to a tab too?" (a camera shot is already in the Gallery); an upload can still be thrown away. */
    private void pickTab() {
        minecraft.setScreen(new TabPickerScreen(this, "photos".equals(tab) ? null : tab, chosen -> {
            if (chosen == null) {
                release();
                minecraft.setScreen(new LogBookScreen(tab));
            } else {
                tab = chosen;
                pin();
            }
        }, saved != null));
    }

    private String titleOf(String id) {
        BookTabs.Tab t = BookTabs.get(id);
        return t == null ? id : t.title();
    }

    private void develop() {
        result = PhotoStyle.render(PhotoStyle.IDS[style], params(), shot.argb(), shot.w(), shot.h(), shape, upload ? 300 : 256);
        if (image == null || image.getWidth() != result.w() || image.getHeight() != result.h()) {
            release();
            image = new NativeImage(result.w(), result.h(), true);
            texture = new DynamicTexture(() -> "pintland_log photo", image);
            Minecraft.getInstance().getTextureManager().register(PREVIEW, texture);
        }
        int[] px = result.argb();
        for (int i = 0; i < px.length; i++) {
            image.setPixel(i % result.w(), i / result.w(), px[i]);
        }
        texture.upload();
        dirty = false;
    }

    private void pin() {
        if (result == null || dirty) {
            develop();
        }
        String title = captionText.isBlank() ? null : captionText.strip();
        if (saved == null) {
            saved = com.pintland.log.client.custom.Pictures.toGallery(result.w(), result.h(), result.argb(), title, meta());
            ViewfinderScreen.afterUpload(saved.id, shot);
        } else if (!sig().equals(savedSig)) {
            com.pintland.log.client.custom.Pictures.update(saved, result.w(), result.h(), result.argb(), title, meta());
        }
        savedSig = sig();
        com.pintland.log.client.custom.Pictures.file(saved, tab);
        LogClient.get().showNotice("photos".equals(tab) ? "In your Gallery." : "In your Gallery, and on the last page of " + titleOf(tab) + ".");
        release();
        minecraft.setScreen(LogBookScreen.atEnd(tab, saved.id));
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
        if (saved != null) { // a camera shot: it's in the Gallery; keep any changes and get back to the game
            if (!sig().equals(savedSig)) {
                if (dirty) {
                    develop();
                }
                com.pintland.log.client.custom.Pictures.update(saved, result.w(), result.h(), result.argb(),
                        captionText.isBlank() ? null : captionText.strip(), meta());
            }
            release();
            minecraft.setScreen(null);
            return;
        }
        pickTab(); // an image from the computer: where it goes, or throw it away
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (dirty) {
            develop();
        }
        g.fill(0, 0, width, height, 0xC0201410);
        int maxW = width / 2 - 30, maxH = height - 60;
        float s = Math.min(1.5f, Math.min(maxW / (float) result.w(), maxH / (float) result.h()));
        int dw = (int) (result.w() * s), dh = (int) (result.h() * s);
        int px = width / 2 - 10 - dw, py = (height - dh) / 2;
        g.fill(px + 3, py + 3, px + dw + 3, py + dh + 3, 0x60000000);
        if (texture != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, PREVIEW, px, py, 0, 0, dw, dh, dw, dh);
        }
        if ("instant".equals(PhotoStyle.IDS[style]) && !captionText.isBlank()) {
            g.drawCenteredString(font, captionText, px + dw / 2, py + dh - (int) (22 * s), 0xFF3A2414);
        }
        int x = width / 2 + 20, y = Math.max(6, height / 2 - 110);
        for (int i = 0; i < SLIDERS.length; i++) {
            g.drawCenteredString(font, SLIDERS[i] + " " + params[i], x + 75, y + 46 + i * 17, 0xFFE6D6B4);
        }
        if (saved != null) {
            g.drawString(font, "Saved to your Gallery. Change the look or caption, add it to a tab, or press Esc to carry on.",
                    8, 8, 0xFFB8A888);
        }
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawString(font, n, 8, height - 14, 0xFFE0C890);
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
