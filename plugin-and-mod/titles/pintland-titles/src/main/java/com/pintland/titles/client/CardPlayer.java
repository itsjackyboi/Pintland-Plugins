package com.pintland.titles.client;

import com.pintland.titles.common.Messages;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * Plays one card at a time on the HUD. Mirrors the editor's frameFirst: the backing fades in, then the
 * name with the town's own entrance, the tagline, and each small line a beat apart. Then it holds and
 * fades out. The return-visit scroll unrolls from its left roller, holds, and rolls back up.
 */
final class CardPlayer {

    private record Placed(Messages.Layer layer, ImageCache.Tex tex) {}

    private final ImageCache images;
    private Messages.Show show;
    private List<Placed> layers = List.of();
    private long startNanos;
    private int nextSound;

    CardPlayer(ImageCache images) {
        this.images = images;
    }

    boolean playing() {
        return show != null;
    }

    String place() {
        return show == null ? null : show.place();
    }

    /** True while the day card is up: nothing else may replace it. */
    boolean playingDay() {
        return show != null && "day".equals(show.kind());
    }

    /** Elapsed milliseconds of the current card, or -1. */
    long elapsedMs() {
        return show == null ? -1 : (System.nanoTime() - startNanos) / 1_000_000L;
    }

    /** Starts a card. Every layer's image must already be loaded. */
    void start(Messages.Show s) {
        List<Placed> list = new ArrayList<>();
        for (Messages.Layer l : s.layers()) {
            ImageCache.Tex t = images.get(l.sha1());
            if (t != null) list.add(new Placed(l, t));
        }
        show = s;
        layers = list;
        startNanos = System.nanoTime();
        nextSound = 0;
    }

    void stop() {
        show = null;
        layers = List.of();
    }

    long totalMs() {
        if (show == null) return 0;
        if ("return".equals(show.kind())) return show.openMs() + show.holdMs() + show.outMs();
        return fadeTotal() + show.holdMs() + show.outMs();
    }

    private long fadeTotal() {
        Messages.Stagger S = stagger();
        long lines = layers.stream().filter(p -> "line".equals(p.layer().role())).count();
        return Math.max(S.nameMs(), S.lineDelayMs() + Math.max(0, lines - 1) * S.lineStepMs() + S.lineMs());
    }

    private Messages.Stagger stagger() {
        Messages.Stagger s = show.stagger();
        return s != null ? s : new Messages.Stagger(600, 1100, 450, 650, 800, 220, 600);
    }

    /** Plays any sounds whose moment has come. Called every client tick. */
    void tick() {
        if (show == null) return;
        long t = elapsedMs();
        List<Messages.Sound> sounds = show.sounds() == null ? List.of() : show.sounds();
        while (nextSound < sounds.size() && sounds.get(nextSound).delayMs() <= t) {
            Messages.Sound s = sounds.get(nextSound++);
            Identifier id = Identifier.tryParse(s.id());
            if (id != null) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id),
                        s.pitch() <= 0 ? 1 : s.pitch(), s.volume() <= 0 ? 1 : s.volume()));
            }
        }
        if (t > totalMs()) stop();
    }

    // ---- drawing ---------------------------------------------------------------------------

    void render(GuiGraphics g, DeltaTracker delta) {
        if (show == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;
        long t = elapsedMs();
        float scale = g.guiWidth() / (float) Math.max(1, show.canvasW());
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        if ("return".equals(show.kind())) {
            renderScroll(g, t);
        } else {
            renderFirst(g, t);
        }
        g.pose().popMatrix();
    }

    private static float prog(long t, long start, long dur) {
        return Math.min(1f, Math.max(0f, (t - start) / (float) Math.max(1, dur)));
    }

    private static float easeOut(float x) {
        return 1 - (float) Math.pow(1 - x, 3);
    }

    private void renderFirst(GuiGraphics g, long t) {
        Messages.Stagger S = stagger();
        long outStart = fadeTotal() + show.holdMs();
        float out = t <= outStart ? 1f : 1f - prog(t, outStart, show.outMs());
        float pn = prog(t, 0, S.nameMs()), a = easeOut(pn);
        int lineIndex = 0;
        // swing: a tavern sign rocks on its chains about the top centre of the card box, and settles
        boolean swing = "swing".equals(show.effect()) && show.card() != null;
        float angle = swing ? (float) (Math.toRadians(9) * Math.exp(-t / 450.0) * Math.cos(2 * Math.PI * t / 700.0)) : 0f;
        float px = swing ? show.card().x() + show.card().w() / 2f : 0, py = swing ? show.card().y() : 0;
        for (Placed p : layers) {
            Messages.Layer l = p.layer();
            if ("fixed".equals(l.role())) { // the bracket the sign hangs from never moves
                draw(g, p, easeOut(prog(t, 0, S.underMs())) * out, 0, 0);
                continue;
            }
            if (swing) {
                g.pose().pushMatrix();
                g.pose().translate(px, py);
                g.pose().rotate(angle);
                g.pose().translate(-px, -py);
            }
            switch (l.role()) {
                case "under" -> {
                    float pu = easeOut(prog(t, 0, S.underMs()));
                    if ("unfurl".equals(show.effect())) unroll(g, p, pu, out); // the backing unrolls downward
                    else draw(g, p, pu * out, 0, 0);
                }
                case "name", "over" -> drawName(g, p, a, pn, out);
                case "tag" -> draw(g, p, easeOut(prog(t, S.taglineDelayMs(), S.taglineMs())) * out, 0, 0);
                case "line" -> {
                    draw(g, p, easeOut(prog(t, S.lineDelayMs() + (long) lineIndex * S.lineStepMs(), S.lineMs())) * out, 0, 0);
                    lineIndex++;
                }
                default -> { }
            }
            if (swing) g.pose().popMatrix();
        }
    }

    /** The name (and the decorations around it) with the town's entrance, softened as in the editor. */
    private void drawName(GuiGraphics g, Placed p, float a, float pn, float out) {
        Messages.Layer l = p.layer();
        Messages.Rect card = show.card() != null ? show.card() : new Messages.Rect(l.x(), l.y(), l.w(), l.h());
        switch (show.effect() == null ? "fade" : show.effect()) {
            case "ink", "brush" -> { // a wipe from the left; ink has a soft edge, the brush a hard one
                int edge = "ink".equals(show.effect()) ? 28 : 2;
                float x1 = card.x() - edge + (card.w() + edge * 2) * a, alpha = Math.min(1f, a * 1.4f) * out;
                int solidEnd = Math.min(l.x() + l.w(), (int) Math.floor(x1 - edge));
                if (solidEnd > l.x()) strip(g, p, l.x(), solidEnd, alpha);
                for (int sx = Math.max(l.x(), solidEnd); sx < Math.min(l.x() + l.w(), x1); sx += 2) {
                    float f = (x1 - (sx + 1)) / edge;
                    strip(g, p, sx, Math.min(sx + 2, l.x() + l.w()), alpha * Math.max(0, Math.min(1, f)));
                }
            }
            case "stamp" -> {
                // scale about the name's centre, so the decorations around it settle with it
                Messages.Layer n = layers.stream().map(Placed::layer).filter(x -> "name".equals(x.role())).findFirst().orElse(l);
                float s = 1 + 0.1f * (1 - a), cx = n.x() + n.w() / 2f, cy = n.y() + n.h() / 2f;
                g.pose().pushMatrix();
                g.pose().translate(cx, cy);
                g.pose().scale(s, s);
                g.pose().translate(-cx, -cy);
                draw(g, p, a * out, 0, 0);
                g.pose().popMatrix();
            }
            case "spray" -> {
                int lvl = Math.round(a * 16);
                if (lvl >= 16) draw(g, p, out, 0, 0);
                else if (lvl > 0) {
                    ImageCache.Tex d = images.dissolved(l.sha1(), l.x(), l.y(), lvl);
                    if (d != null) blit(g, d, l.x(), l.y(), 0, l.w(), out);
                }
            }
            case "swing" -> draw(g, p, a * out, 0, 0); // painted on the sign: it moves with it, no rise
            case "shimmer" -> { // the name gathers out of the aether under a fading violet glow
                int lvl = Math.round(a * 16);
                if (lvl >= 16) draw(g, p, out, 0, 0);
                else if (lvl > 0) {
                    ImageCache.Tex d = images.dissolved(l.sha1(), l.x(), l.y(), lvl);
                    if (d != null) blit(g, d, l.x(), l.y(), 0, l.w(), out);
                }
                ImageCache.Tex glow = lvl > 0 ? images.glow(l.sha1(), ImageCache.AETHER) : null;
                if (glow != null) blit(g, glow, l.x(), l.y(), 0, l.w(), (1 - pn) * 0.8f * out);
            }
            case "carve" -> {
                draw(g, p, a * out, 0, 0);
                ImageCache.Tex glow = images.glow(l.sha1(), ImageCache.EMBER);
                if (glow != null) blit(g, glow, l.x(), l.y(), 0, l.w(), a * (1 - pn) * 0.7f * out);
            }
            default -> draw(g, p, a * out, 0, Math.round(6 * (1 - a))); // fade and mist: a gentle rise
        }
    }

    private void renderScroll(GuiGraphics g, long t) {
        float reveal;
        if (t < show.openMs()) reveal = easeOut(prog(t, 0, show.openMs()));
        else if (t < show.openMs() + show.holdMs()) reveal = 1;
        else reveal = 1 - (float) Math.pow(prog(t, show.openMs() + show.holdMs(), show.outMs()), 2);
        Placed paper = null, roller = null;
        for (Placed p : layers) {
            if ("paper".equals(p.layer().role())) paper = p;
            if ("roller".equals(p.layer().role())) roller = p;
        }
        if (paper == null || roller == null) return;
        int shown = Math.round(paper.layer().w() * reveal);
        if (shown > 0) blit(g, paper.tex(), paper.layer().x(), paper.layer().y(), 0, shown, 1);
        draw(g, roller, 1, 0, 0);
        draw(g, roller, 1, shown, 0);
    }

    /** Draws the top part of a layer, {@code reveal} of its height, as if unrolling. */
    private static void unroll(GuiGraphics g, Placed p, float reveal, float alpha) {
        int h = Math.round(p.layer().h() * reveal);
        if (h <= 0 || alpha <= 0.004f) return;
        int a = Math.round(Math.min(1f, alpha) * 255);
        ImageCache.Tex t = p.tex();
        g.blit(RenderPipelines.GUI_TEXTURED, t.id(), p.layer().x(), p.layer().y(), 0, 0, t.w(), Math.min(h, t.h()), t.w(), t.h(), (a << 24) | 0xFFFFFF);
    }

    // ---- blits -----------------------------------------------------------------------------

    private void draw(GuiGraphics g, Placed p, float alpha, int dx, int dy) {
        if (alpha <= 0.004f) return;
        blitAt(g, p.tex(), p.layer().x() + dx, p.layer().y() + dy, 0, p.layer().w(), alpha);
    }

    /** Draws columns [x0, x1) of a layer, in canvas pixels. */
    private void strip(GuiGraphics g, Placed p, int x0, int x1, float alpha) {
        if (alpha <= 0.004f || x1 <= x0) return;
        blitAt(g, p.tex(), x0, p.layer().y(), x0 - p.layer().x(), x1 - x0, alpha);
    }

    private static void blit(GuiGraphics g, ImageCache.Tex t, int x, int y, int u, int w, float alpha) {
        blitAt(g, t, x, y, u, w, alpha);
    }

    private static void blitAt(GuiGraphics g, ImageCache.Tex t, int x, int y, int u, int w, float alpha) {
        if (alpha <= 0.004f || w <= 0) return;
        int a = Math.round(Math.min(1f, alpha) * 255);
        g.blit(RenderPipelines.GUI_TEXTURED, t.id(), x, y, u, 0, Math.min(w, t.w() - u), t.h(), t.w(), t.h(), (a << 24) | 0xFFFFFF);
    }
}
