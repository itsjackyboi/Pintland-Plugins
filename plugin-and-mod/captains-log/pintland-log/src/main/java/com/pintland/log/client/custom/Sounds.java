package com.pintland.log.client.custom;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * The book's small sounds: pen scratching while you type, paper rustling while you drag, a stamp's
 * thunk, the camera's click, a page turning. One volume slider (Journal Style, 0 to 100) scales all
 * of them. Uses the bundle's CC0 pen sounds and vanilla sound ids only.
 */
public final class Sounds {
    private Sounds() {}

    private static long lastScratch, lastRustle;

    private static float volume() {
        return JournalStyle.current().i("sound-volume", 70) / 100f;
    }

    public static void play(String id, float base) {
        float v = base * volume();
        if (v <= 0.01f) {
            return;
        }
        try {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                    SoundEvent.createVariableRangeEvent(Identifier.parse(id)), 0.9f + (float) Math.random() * 0.2f, v));
        } catch (RuntimeException ignored) {
            // a missing sound is never worth an error
        }
    }

    /** A soft scratch of the pen, at most a few times a second. */
    public static void scratch() {
        long now = System.currentTimeMillis();
        if (now - lastScratch > 140) {
            lastScratch = now;
            play("pintland_log:pen_scratch", 0.25f);
        }
    }

    public static void rustle() {
        long now = System.currentTimeMillis();
        if (now - lastRustle > 260) {
            lastRustle = now;
            play("minecraft:item.book.page_turn", 0.18f);
        }
    }

    public static void thunk() {
        play("minecraft:block.wood.hit", 0.7f);
    }

    public static void click() {
        play("minecraft:ui.cartography_table.take_result", 0.8f);
    }

    public static void pageTurn() {
        play("minecraft:item.book.page_turn", 0.8f);
    }
}
