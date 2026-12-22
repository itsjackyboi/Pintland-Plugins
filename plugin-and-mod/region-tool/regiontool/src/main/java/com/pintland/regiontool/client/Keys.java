package com.pintland.regiontool.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** Every key the tool uses. All of them can be changed in Options, Controls, Key Binds. */
public final class Keys {
    private Keys() {}

    static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(RegionToolClient.MOD_ID, "tool"));

    public static KeyMapping TOGGLE, MOVE, UNDO, REDO, SEND, DEFINE, MODE, DELETE, OVERLAY, NEIGHBOUR, HIGHLIGHT, ARENAS;
    public static KeyMapping FORWARD, BACK, LEFT, RIGHT, UP, DOWN;

    static void register() {
        TOGGLE = key("toggle", GLFW.GLFW_KEY_EQUAL);
        MOVE = key("move", GLFW.GLFW_KEY_LEFT_ALT);
        UNDO = key("undo", GLFW.GLFW_KEY_Z);
        REDO = key("redo", GLFW.GLFW_KEY_Y);
        SEND = key("send", GLFW.GLFW_KEY_ENTER);
        DEFINE = key("define", GLFW.GLFW_KEY_B);
        MODE = key("mode", GLFW.GLFW_KEY_TAB);
        DELETE = key("delete", GLFW.GLFW_KEY_DELETE);
        OVERLAY = key("overlay", GLFW.GLFW_KEY_O);
        NEIGHBOUR = key("neighbour", GLFW.GLFW_KEY_N);
        HIGHLIGHT = key("highlight", GLFW.GLFW_KEY_G);
        ARENAS = key("arenas", GLFW.GLFW_KEY_BACKSLASH);
        FORWARD = key("forward", GLFW.GLFW_KEY_UP);
        BACK = key("back", GLFW.GLFW_KEY_DOWN);
        LEFT = key("left", GLFW.GLFW_KEY_LEFT);
        RIGHT = key("right", GLFW.GLFW_KEY_RIGHT);
        UP = key("up", GLFW.GLFW_KEY_PAGE_UP);
        DOWN = key("down", GLFW.GLFW_KEY_PAGE_DOWN);
    }

    private static KeyMapping key(String name, int glfw) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key." + RegionToolClient.MOD_ID + "." + name,
                InputConstants.Type.KEYSYM, glfw, CATEGORY));
    }

    /** Ctrl (either side), for undo and redo. */
    public static boolean ctrlDown() {
        var w = Minecraft.getInstance().getWindow();
        return InputConstants.isKeyDown(w, GLFW.GLFW_KEY_LEFT_CONTROL) || InputConstants.isKeyDown(w, GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    /** Throws away presses that came in while the tool was off, so they don't fire later. */
    static void drain() {
        for (KeyMapping k : new KeyMapping[] {UNDO, REDO, SEND, DEFINE, MODE, DELETE, OVERLAY, NEIGHBOUR, HIGHLIGHT, ARENAS, FORWARD, BACK, LEFT, RIGHT, UP, DOWN}) {
            while (k.consumeClick()) { /* drop */ }
        }
    }
}
