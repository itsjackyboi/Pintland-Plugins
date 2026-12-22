package com.pintland.regiontool.client.screen;

import com.pintland.regiontool.client.render.ToolHud;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** For the dev autopilot only: drives the open editor like a person would, through its own buttons and mouse handling. */
public final class EditorScreenAccess {
    private EditorScreenAccess() {}

    private static EditorScreen editor() {
        return Minecraft.getInstance().screen instanceof EditorScreen e ? e : null;
    }

    public static boolean open() {
        return editor() != null;
    }

    /** Clicks the panel button or menu item with this id. */
    public static boolean click(String id) {
        EditorScreen e = editor();
        return e != null && e.clickHot(id);
    }

    /** Presses or releases a mouse button where the cursor is. */
    public static boolean mouse(int button, boolean down) {
        EditorScreen e = editor();
        if (e == null) return false;
        e.autoMouse(button, down);
        return true;
    }

    /** Puts the free cursor over a point in the world. */
    public static void cursorAt(Vec3 world) {
        EditorScreen e = editor();
        if (e == null) return;
        double[] p = ToolHud.project(world.x, world.y, world.z, e.width, e.height);
        if (p != null) EditorScreen.cursorOverride = p;
    }

    /** Types an id and priority into the Region panel. */
    public static void type(String id, String priority) {
        EditorScreen e = editor();
        if (e != null) e.typeRegion(id, priority);
    }

    /** Whether a button or row with this id is in the editor right now. */
    public static boolean has(String id) {
        EditorScreen e = editor();
        return e != null && e.hasHot(id);
    }

    /** Types the name or town of a play area. */
    public static void arena(boolean town, String text) {
        EditorScreen e = editor();
        if (e != null) e.typeArena(town, text);
    }

    /** What the id field says. */
    public static String id() {
        EditorScreen e = editor();
        return e == null ? null : e.typedId();
    }

    /** Scrolls the wheel where the cursor is. */
    public static void scroll(double amount) {
        EditorScreen e = editor();
        if (e != null) e.autoScroll(amount);
    }

    /** Types a top or bottom into the Heights panel. */
    public static void height(boolean high, int y) {
        EditorScreen e = editor();
        if (e != null) e.typeHeight(high, y);
    }

    /** Types an id and priority into the Region panel and presses Define or Redefine. */
    public static void define(String id, String priority, String button) {
        EditorScreen e = editor();
        if (e == null) return;
        e.typeRegion(id, priority);
        e.clickHot(button);
    }
}
