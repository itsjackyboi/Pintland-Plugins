package com.pintland.regiontool.client.screen;

import com.pintland.regiontool.client.RegionToolClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * The tool's own icon sheet: 18 pixel icons, 16x16 each, four to a row. Drawn by
 * {@code tools/icons/make_icons.py}; the order here must match that script.
 */
final class Icons {
    private Icons() {}

    static final Identifier SHEET = Identifier.fromNamespaceAndPath(RegionToolClient.MOD_ID, "textures/gui/icons.png");

    static final int POLYGON = 0, BOX = 1, MOVE = 2, PICK = 3, SEND = 4, LOAD = 5, DEFINE = 6, UNDO = 7,
            REDO = 8, REGIONS = 9, CLEAR = 10, SNAP = 11, CROSSHAIR = 12, ADD_CORNER = 13, REMOVE_CORNER = 14, CLOSE = 15, HIGHLIGHT = 16, HEIGHT = 17;

    /** Draws icon {@code i} at x, y, {@code size} pixels square (16 is one pixel per texel). */
    static void draw(GuiGraphics g, int i, int x, int y, int size) {
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET, x, y, (i % 4) * 16, (i / 4) * 16, size, size, 16, 16, 64, 80);
    }
}
