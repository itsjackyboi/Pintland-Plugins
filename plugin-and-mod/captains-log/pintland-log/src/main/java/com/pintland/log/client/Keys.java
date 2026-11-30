package com.pintland.log.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Every key the Captain's Log uses, registered in the "Captain's Log" group of Minecraft's
 * Controls screen so players can rebind them. Screens ask {@link #matches} or {@link #down},
 * never a raw key code. Formatting keys are used with Ctrl held, like a word processor.
 */
public final class Keys {
    private Keys() {}

    public static KeyMapping quickNote, inbox, quickSnap, flash;
    public static KeyMapping shoot, zoomIn, zoomOut, shapeNext, shapePrev, grid, putAway;
    public static KeyMapping forward, backward, binBox, newText;
    public static KeyMapping bold, italic, underline, strike, bigger, smaller;
    public static KeyMapping nextPage, prevPage;

    private static KeyMapping reg(String id, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.pintland_log." + id, InputConstants.Type.KEYSYM, key,
                PintlandLogClient.CATEGORY));
    }

    static void register() {
        quickNote = reg("quick_note", GLFW.GLFW_KEY_N);
        inbox = reg("inbox", GLFW.GLFW_KEY_I);
        quickSnap = reg("quick_snap", GLFW.GLFW_KEY_O);
        flash = reg("vf_flash", GLFW.GLFW_KEY_H);
        shoot = reg("vf_shoot", GLFW.GLFW_KEY_ENTER);
        zoomIn = reg("vf_zoom_in", GLFW.GLFW_KEY_UP);
        zoomOut = reg("vf_zoom_out", GLFW.GLFW_KEY_DOWN);
        shapeNext = reg("vf_shape_next", GLFW.GLFW_KEY_RIGHT);
        shapePrev = reg("vf_shape_prev", GLFW.GLFW_KEY_LEFT);
        grid = reg("vf_grid", GLFW.GLFW_KEY_G);
        putAway = reg("vf_put_away", GLFW.GLFW_KEY_BACKSPACE);
        forward = reg("ed_forward", GLFW.GLFW_KEY_RIGHT_BRACKET);
        backward = reg("ed_backward", GLFW.GLFW_KEY_LEFT_BRACKET);
        binBox = reg("ed_bin", GLFW.GLFW_KEY_DELETE);
        newText = reg("ed_new_text", GLFW.GLFW_KEY_T);
        bold = reg("fmt_bold", GLFW.GLFW_KEY_B);
        italic = reg("fmt_italic", GLFW.GLFW_KEY_I);
        underline = reg("fmt_underline", GLFW.GLFW_KEY_U);
        strike = reg("fmt_strike", GLFW.GLFW_KEY_S);
        bigger = reg("fmt_bigger", GLFW.GLFW_KEY_EQUAL);
        smaller = reg("fmt_smaller", GLFW.GLFW_KEY_MINUS);
        nextPage = reg("page_next", GLFW.GLFW_KEY_RIGHT);
        prevPage = reg("page_prev", GLFW.GLFW_KEY_LEFT);
    }

    /** True if this key event is the player's binding for the mapping. */
    public static boolean matches(KeyMapping m, KeyEvent e) {
        return m != null && m.matches(e);
    }

    /** True while the mapping's bound key is held (for the viewfinder over the live game). */
    public static boolean down(KeyMapping m) {
        if (m == null) {
            return false;
        }
        InputConstants.Key k = KeyBindingHelper.getBoundKeyOf(m);
        return k.getType() == InputConstants.Type.KEYSYM && k.getValue() != GLFW.GLFW_KEY_UNKNOWN
                && InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), k.getValue());
    }

    /** The key's name as the player has it bound, for hints. */
    public static String name(KeyMapping m) {
        return m == null ? "?" : m.getTranslatedKeyMessage().getString();
    }
}
