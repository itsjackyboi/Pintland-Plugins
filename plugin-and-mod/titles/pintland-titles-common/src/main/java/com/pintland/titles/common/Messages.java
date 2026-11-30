package com.pintland.titles.common;

import java.util.List;

/**
 * Message bodies, sent as JSON. Every field may be missing in a newer or older peer, so readers
 * treat each one as optional (null, 0 or false).
 */
public final class Messages {
    private Messages() {}

    /** C2S, first thing after joining. */
    public record Hello(int proto, String modVersion, List<String> capabilities) {}

    /** S2C reply to Hello. */
    public record Welcome(int proto, int minProto) {}

    /** S2C images the client should fetch while nothing is showing. */
    public record Preload(List<String> sha1s) {}

    /** C2S the images this client is missing. */
    public record Need(List<String> sha1s) {}

    /**
     * One image on the card canvas, in canvas pixels.
     *
     * @param role under, over, name, tag or line (first visit); fixed (part of the backing that never moves,
     *             like a tavern sign's bracket); paper or roller (return visit)
     */
    public record Layer(String role, String sha1, int x, int y, int w, int h) {}

    /** A box on the card canvas. */
    public record Rect(int x, int y, int w, int h) {}

    /** When each part of a first-visit card comes in, in milliseconds from the start. */
    public record Stagger(int underMs, int nameMs, int taglineDelayMs, int taglineMs,
                          int lineDelayMs, int lineStepMs, int lineMs) {}

    /** A vanilla sound event played by the mod. */
    public record Sound(String id, float volume, float pitch, int delayMs) {}

    /**
     * S2C play a card. The canvas is drawn scaled to the screen width, nearest-neighbour.
     *
     * @param kind   "first" (full card), "return" (the corner scroll) or "day" (today's date, on join)
     * @param effect the name's entrance: one of {@link Protocol#EFFECTS}
     * @param card   the box around the name, tagline and lines (the wipe effects sweep across it). For the swing
     *               entrance, its top centre is the point the sign hangs from.
     * @param openMs return visit only: how long the scroll takes to unroll
     */
    public record Show(String place, String kind, int canvasW, int canvasH, Rect card, List<Layer> layers,
                       String effect, Stagger stagger, int openMs, int holdMs, int outMs, List<Sound> sounds) {}

    /** S2C clear whatever is showing. */
    public record Stop(String reason) {}
}
