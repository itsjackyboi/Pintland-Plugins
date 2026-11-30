package com.pintland.log.client.screen;

import com.pintland.log.client.Keys;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The guided tour, shown the first time a player opens the book (and again from Settings): the
 * book stays visible behind it, dimmed except for the part each step is about, with a note
 * explaining it. Back, Next and Skip; nothing in the book changes while it runs.
 */
public final class TourScreen extends Screen {

    private record Step(String title, String body, String target) {}

    private static boolean shownThisSession;
    private final LogBookScreen book;
    private int step;

    public TourScreen(LogBookScreen book) {
        super(Component.literal("How to use your book"));
        this.book = book;
    }

    /** Has this player had the tour (it is remembered with their book, on the server)? */
    public static boolean seen() {
        return shownThisSession || !LogClient.get().setting("tour-done", "").isEmpty()
                || System.getProperty("pintland.log.autopilot") != null; // never in the way of the test autopilot
    }

    private static String key(net.minecraft.client.KeyMapping m) {
        return Keys.name(m);
    }

    private List<Step> steps() {
        return List.of(
                new Step("Welcome to your Captain's Log",
                        "This book is yours for as long as you play: a scrapbook, a journal and a field guide that keeps growing with you. "
                                + "This short tour shows you around. You can watch it again any time from Settings.", "book"),
                new Step("Tabs",
                        "The ribbons down the side are your tabs. The Log is your scrapbook, the Journal is for writing, the Gallery keeps "
                                + "every picture you take, and the Scratch Pad catches anything new. Click a ribbon to open its tab.", "tabs"),
                new Step("Contents",
                        "Every tab opens with a short note and its contents. Add chapters and they appear here with their page numbers; "
                                + "the contents grow onto more pages as your book does. Click a line to jump to it.", "left"),
                new Step("Writing and the desk",
                        "Click a page, or Edit page, to open the desk. Drag words, pictures and scrapbook pieces wherever you like, format "
                                + "text like a word processor, and pin photos from the tray's Gallery. + New page starts a fresh page.", "arrange"),
                new Step("Your inbox",
                        "Things you do out in the world (new places, creatures, achievements) wait for you to look at. Keep one and it goes "
                                + "to the Scratch Pad unless you pick another tab, or Toss it and it's gone for good. Press "
                                + key(Keys.inbox) + " any time to review.", "book"),
                new Step("The camera",
                        key(PintlandLogClient.cameraKey) + " opens the camera; " + key(Keys.quickSnap) + " is a quick snap, then "
                                + key(Keys.shoot) + " to save it straight to your Gallery. " + key(Keys.flash) + " turns the flash on for "
                                + "night shots. Every picture lands in the Gallery at once; you can add it to any tab after.", "camera"),
                new Step("Search, ribbons and settings",
                        "Search every tab from the box at the top. Lay a ribbon to keep your place. The gear holds your journal style, "
                                + "tabs, what your book records, and this tour.", "settings"),
                new Step("That's everything",
                        "The front of your Journal has a 'How to use your book' chapter to look back on. Fair winds, and happy writing.", null));
    }

    @Override
    protected void init() {
        book.init(width, height);
        int bw = 70, y = height - 30, cx = width / 2;
        List<Step> all = steps();
        if (step > 0) {
            addRenderableWidget(Button.builder(Component.literal("Back"), b -> {
                step--;
                rebuildWidgets();
            }).bounds(cx - bw - bw / 2 - 4, y, bw, 20).build());
        }
        boolean last = step >= all.size() - 1;
        addRenderableWidget(Button.builder(Component.literal(last ? "Start writing" : "Next"), b -> {
            if (last) {
                finish();
            } else {
                step++;
                rebuildWidgets();
            }
        }).bounds(cx - bw / 2, y, bw, 20).build());
        if (!last) {
            addRenderableWidget(Button.builder(Component.literal("Skip tour"), b -> finish()).bounds(cx + bw / 2 + 4, y, bw, 20).build());
        }
    }

    private void finish() {
        shownThisSession = true;
        LogClient.get().saveSetting("tour-done", "1");
        minecraft.setScreen(book);
    }

    @Override
    public void onClose() {
        finish();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        book.render(g, -1, -1, delta);
        Step s = steps().get(step);
        int[] r = s.target() == null ? null : book.tourTarget(s.target());
        int dim = 0xB0100804;
        if (r == null) {
            g.fill(0, 0, width, height, dim);
        } else {
            int pad = 3, x0 = Math.max(0, r[0] - pad), y0 = Math.max(0, r[1] - pad), x1 = Math.min(width, r[2] + pad), y1 = Math.min(height, r[3] + pad);
            g.fill(0, 0, width, y0, dim);
            g.fill(0, y1, width, height, dim);
            g.fill(0, y0, x0, y1, dim);
            g.fill(x1, y0, width, y1, dim);
            int pulse = (int) (Math.sin(System.currentTimeMillis() / 220.0) * 40 + 200) << 24 | 0xF0D070;
            g.fill(x0, y0, x1, y0 + 1, pulse);
            g.fill(x0, y1 - 1, x1, y1, pulse);
            g.fill(x0, y0, x0 + 1, y1, pulse);
            g.fill(x1 - 1, y0, x1, y1, pulse);
        }
        // the note: parchment, out of the way of what it points at
        int nw = Math.min(300, width - 20);
        List<FormattedCharSequence> lines = font.split(Component.literal(s.body()), nw - 16);
        int nh = 26 + lines.size() * 10 + 6;
        int nx = (width - nw) / 2;
        int ny = r != null && r[1] > height / 2 ? Math.max(6, r[1] - nh - 12) : height - 40 - nh;
        if (r != null && ny < r[3] && ny + nh > r[1]) {
            ny = Math.max(6, Math.min(height - 40 - nh, r[3] + 10));
        }
        g.fill(nx + 3, ny + 3, nx + nw + 3, ny + nh + 3, 0x60000000);
        g.fill(nx, ny, nx + nw, ny + nh, 0xFFF1E4C4);
        g.fill(nx, ny, nx + nw, ny + 1, 0xFF8C6A40);
        g.fill(nx, ny + nh - 1, nx + nw, ny + nh, 0xFF8C6A40);
        g.drawString(font, s.title(), nx + 8, ny + 7, 0xFF5E1E14, false);
        String count = (step + 1) + " / " + steps().size();
        g.drawString(font, count, nx + nw - 8 - font.width(count), ny + 7, 0xFF8C6A40, false);
        int ly = ny + 22;
        for (FormattedCharSequence l : lines) {
            g.drawString(font, l, nx + 8, ly, 0xFF3A2414, false);
            ly += 10;
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
