package com.pintland.log.client.screen;

import com.pintland.log.client.ImageCache;
import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Png;
import java.util.Base64;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * A 16x16 pixel editor for your own stamps, wax seals, stickers, tape and borders. Designs are
 * yours; the six Liquor Kings can share theirs freely, a new sailor's design is checked by an
 * admin before anyone else sees it.
 */
public final class CosmeticScreen extends Screen {

    private int n = 16;
    private static final String[] SHAPES = {"round", "oval", "rect", "postage", "diamond", "shield"};
    private static final String[] BORDERS = {"single", "double", "rope", "dotted"};
    private int shape, border;
    private EditBox ringText;
    private String ringValue = "PINTLAND";
    private boolean dateLine;
    private static final int[] PALETTE = {0x00000000, 0xFF2A1A10, 0xFF5A3A1E, 0xFF8C1E14, 0xFFC04A2A, 0xFF8A6414,
            0xFFE0B040, 0xFF2F5A2A, 0xFF6A9A3A, 0xFF1F3F6B, 0xFF4A7AAA, 0xFF5A3A6A, 0xFFE8D6AC, 0xFFFFFFFF};
    private static final String[] KINDS = {"stamp", "seal", "sticker", "tape", "border"};

    private final String tab;
    private final int[] pixels = new int[32 * 32];
    private int color = PALETTE[1], kind;
    private EditBox name, giftTo;
    private String selectedId;
    private boolean listRequested;
    private String nameText = "";

    public CosmeticScreen(String tab) {
        super(Component.literal("Designer"));
        this.tab = tab;
    }

    private int cell() {
        return n == 16 ? 8 : 4;
    }

    private int gx() {
        return width / 2 - 160;
    }

    private int gy() {
        return Math.max(22, height / 2 - 110); // room for the stamp builder below the palette
    }

    @Override
    protected void init() {
        LogClient lc = LogClient.get();
        if (!listRequested) {
            listRequested = true;
            lc.cosmeticAction("list", null, null, null, null, null);
        }
        int x = gx(), y = gy() + n * cell() + 6;
        for (int i = 0; i < PALETTE.length; i++) {
            int c = PALETTE[i];
            addRenderableWidget(Button.builder(Component.literal(c == color ? "*" : ""), b -> { color = c; rebuildWidgets(); })
                    .bounds(x + (i % 7) * 18, y + (i / 7) * 18, 16, 16).build());
        }
        int rx = gx() + n * cell() + 12;
        addRenderableWidget(Button.builder(Component.literal("Kind: " + KINDS[kind]), b -> { kind = (kind + 1) % KINDS.length; rebuildWidgets(); })
                .bounds(rx, gy(), 120, 18).build());
        name = new EditBox(font, rx, gy() + 22, 120, 16, Component.literal("Name"));
        name.setHint(Component.literal("name it"));
        name.setMaxLength(32);
        name.setValue(nameText);
        name.setResponder(v -> nameText = v);
        addRenderableWidget(name);
        addRenderableWidget(Button.builder(Component.literal("Save design"), b -> {
            byte[] png = Png.encode(n, n, java.util.Arrays.copyOf(pixels, n * n));
            lc.cosmeticAction("save", null, KINDS[kind], name.getValue(), Base64.getEncoder().encodeToString(png), null);
        }).bounds(rx, gy() + 42, 120, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> java.util.Arrays.fill(pixels, 0)).bounds(rx, gy() + 62, 58, 18).build());
        addRenderableWidget(Button.builder(Component.literal(n + "x" + n), b -> {
            n = n == 16 ? 32 : 16;
            java.util.Arrays.fill(pixels, 0);
            rebuildWidgets();
        }).bounds(rx + 62, gy() + 62, 58, 18).build());
        // the stamp builder, under the grid's palette
        int sx = gx() - 4, sy = gy() + n * cell() + 41;
        addRenderableWidget(Button.builder(Component.literal("Shape: " + SHAPES[shape]), b -> { shape = (shape + 1) % SHAPES.length; rebuildWidgets(); })
                .bounds(sx, sy, 70, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Edge: " + BORDERS[border]), b -> { border = (border + 1) % BORDERS.length; rebuildWidgets(); })
                .bounds(sx + 72, sy, 70, 16).build());
        ringText = new EditBox(font, sx, sy + 18, 70, 14, Component.literal("Words"));
        ringText.setMaxLength(8);
        ringText.setValue(ringValue);
        ringText.setResponder(v -> ringValue = v);
        addRenderableWidget(ringText);
        addRenderableWidget(Button.builder(Component.literal(dateLine ? "Date: yes" : "Date: no"), b -> { dateLine = !dateLine; rebuildWidgets(); })
                .bounds(sx + 72, sy + 17, 70, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Build stamp (held item in the middle)"), b -> buildStamp()).bounds(sx, sy + 34, 142, 16).build());

        // your designs
        List<Messages.Cosmetic> mine = lc.cosmetics().stream().filter(Messages.Cosmetic::owned).toList();
        int ly = gy() + 86;
        for (int i = 0; i < Math.min(4, mine.size()); i++) {
            Messages.Cosmetic c = mine.get(i);
            addRenderableWidget(Button.builder(Component.literal((c.id().equals(selectedId) ? "> " : "") + c.name() + " (" + c.status() + ")"), b -> {
                selectedId = c.id();
                rebuildWidgets();
            }).bounds(rx, ly + i * 20, 120, 18).build());
        }
        int ay = ly + 4 * 20 + 2;
        addRenderableWidget(Button.builder(Component.literal("Share with everyone"), b -> {
            if (selectedId != null) {
                lc.cosmeticAction("publish", selectedId, null, null, null, null);
            }
        }).bounds(rx, ay, 120, 18).build());
        giftTo = new EditBox(font, rx, ay + 22, 70, 16, Component.literal("Player"));
        giftTo.setHint(Component.literal("player"));
        addRenderableWidget(giftTo);
        addRenderableWidget(Button.builder(Component.literal("Gift"), b -> {
            if (selectedId != null && !giftTo.getValue().isBlank()) {
                lc.cosmeticAction("gift", selectedId, null, null, null, giftTo.getValue().strip());
            }
        }).bounds(rx + 74, ay + 21, 46, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(rx, ay + 44, 120, 18).build());
    }

    /**
     * Draw a stamp into the grid: the chosen shape and edge in the current ink, the words along
     * the bottom in block letters, an optional day line, and the held item's silhouette in the
     * middle. The grid stays editable afterwards, pixel by pixel.
     */
    private void buildStamp() {
        n = 32;
        java.util.Arrays.fill(pixels, 0);
        int ink = (color >>> 24) == 0 ? 0xFF8C1E14 : color;
        int c = 16;
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                double dx = (x + 0.5 - c) / 15.0, dy = (y + 0.5 - c) / 15.0;
                double d = switch (SHAPES[shape]) {
                    case "oval" -> Math.sqrt(dx * dx + dy * dy / 0.62);
                    case "rect", "postage" -> Math.max(Math.abs(dx), Math.abs(dy) / 0.8);
                    case "diamond" -> Math.abs(dx) + Math.abs(dy);
                    case "shield" -> dy < 0 ? Math.max(Math.abs(dx), -dy / 0.9) : Math.abs(dx) / Math.max(0.15, 1 - dy * 0.85) + dy * 0.2;
                    default -> Math.sqrt(dx * dx + dy * dy);
                };
                boolean outer = d <= 1.0 && d > 0.87;
                boolean inner = d <= 0.78 && d > 0.70;
                boolean on = switch (BORDERS[border]) {
                    case "double" -> outer || inner;
                    case "rope" -> outer && (x + y) % 3 != 0 || inner && (x + y) % 3 == 0;
                    case "dotted" -> outer && (x + y) % 2 == 0;
                    default -> outer;
                };
                if ("postage".equals(SHAPES[shape]) && d <= 1.0 && d > 0.93 && (x + y) % 2 == 1) {
                    on = false; // perforations
                }
                if (on) {
                    pixels[y * 32 + x] = ink;
                }
            }
        }
        String words = ringValue == null ? "" : ringValue.strip();
        while (com.pintland.log.common.PixelFont.width(words, 1) > 26 && words.length() > 1) {
            words = words.substring(0, words.length() - 1); // it has to fit inside the edge
        }
        if (!words.isEmpty()) {
            int tw = com.pintland.log.common.PixelFont.width(words, 1);
            com.pintland.log.common.PixelFont.draw(pixels, 32, 32, Math.max(1, 16 - tw / 2), 21, words, ink, 1);
        }
        if (dateLine) {
            String day = new java.text.SimpleDateFormat("d MMM").format(new java.util.Date()).toUpperCase(java.util.Locale.ROOT);
            int tw = com.pintland.log.common.PixelFont.width(day, 1);
            com.pintland.log.common.PixelFont.draw(pixels, 32, 32, Math.max(1, 16 - tw / 2), 5, day, ink, 1);
        }
        var held = minecraft.player == null ? net.minecraft.world.item.ItemStack.EMPTY : minecraft.player.getMainHandItem();
        if (!held.isEmpty()) {
            int[] sil = silhouette(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).toString());
            if (sil != null) {
                for (int y = 0; y < 12; y++) {
                    for (int x = 0; x < 12; x++) {
                        if (sil[y * 12 + x] != 0) {
                            pixels[(9 + y) * 32 + 10 + x] = ink;
                        }
                    }
                }
            }
        }
        kind = 0; // a stamp
        rebuildWidgets();
    }

    /** The item's own 16x16 texture, shrunk to a 12x12 silhouette (read from the game's resources). */
    private static int[] silhouette(String itemId) {
        Identifier id = Identifier.parse(itemId);
        for (String folder : new String[] {"item", "block"}) {
            var res = net.minecraft.client.Minecraft.getInstance().getResourceManager()
                    .getResource(Identifier.fromNamespaceAndPath(id.getNamespace(), "textures/" + folder + "/" + id.getPath() + ".png"));
            if (res.isPresent()) {
                try (var in = res.get().open(); var img = com.mojang.blaze3d.platform.NativeImage.read(in)) {
                    int[] out = new int[144];
                    int w = img.getWidth(), h = Math.min(img.getHeight(), w);
                    for (int y = 0; y < 12; y++) {
                        for (int x = 0; x < 12; x++) {
                            out[y * 12 + x] = (img.getPixel(x * w / 12, y * h / 12) >>> 24) > 100 ? 1 : 0;
                        }
                    }
                    return out;
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** New list from the server. */
    public void listChanged() {
        rebuildWidgets();
    }

    private boolean paint(double mx, double my) {
        int cx = (int) ((mx - gx()) / cell()), cy = (int) ((my - gy()) / cell());
        if (mx < gx() || my < gy() || cx >= n || cy >= n) {
            return false;
        }
        pixels[cy * n + cx] = color;
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        return super.mouseClicked(e, dbl) || paint(e.x(), e.y());
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        return paint(e.x(), e.y()) || super.mouseDragged(e, dx, dy);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new SettingsScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = gx(), y = gy();
        g.fill(x - 10, y - 24, x + 300, y + 264, 0xF0402818);
        g.drawString(font, "Draw a stamp, seal, sticker, tape or border", x, y - 16, 0xFFE6D6B4, false);
        g.fill(x - 1, y - 1, x + n * cell() + 1, y + n * cell() + 1, 0xFF7A5B3E);
        for (int i = 0; i < n * n; i++) {
            int px = x + (i % n) * cell(), py = y + (i / n) * cell();
            int checker = ((i % n) + (i / n)) % 2 == 0 ? 0xFFE8D6AC : 0xFFD8C69C;
            g.fill(px, py, px + cell(), py + cell(), (pixels[i] >>> 24) == 0 ? checker : pixels[i]);
        }
        super.render(g, mouseX, mouseY, delta);
        int py = y + n * cell() + 6;
        for (int i = 0; i < PALETTE.length; i++) {
            int sx = x + (i % 7) * 18 + 3, sy = py + (i / 7) * 18 + 3;
            g.fill(sx, sy, sx + 10, sy + 10, PALETTE[i] == 0 ? 0xFFD8C69C : PALETTE[i]);
        }
        if (selectedId != null) {
            Identifier tex = ImageCache.get().cosmetic(selectedId);
            if (tex != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, tex, x + n * cell() + 140, y + 86, 0, 0, 32, 32, 32, 32);
            }
        }
        String note = LogClient.get().notice();
        if (note != null) {
            g.drawString(font, note, x, y + 250, 0xFFE0C890, false);
        }
    }
}
