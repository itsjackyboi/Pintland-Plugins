package com.pintland.log.common;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Boxes on a page that make room for each other. When one box is dropped or resized, every box
 * it lands on slides down out of its way, and so on down the page, like objects on a desk being
 * nudged aside. Boxes pushed past the bottom are reported, so the editor can carry them onto the
 * facing page.
 */
public final class BoxLayout {
    private BoxLayout() {}

    public static final class Box {
        public int x, y, w, h;

        public Box(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        public boolean overlaps(Box o, int gap) {
            return x < o.x + o.w + gap && o.x < x + w + gap && y < o.y + o.h + gap && o.y < y + h + gap;
        }

        @Override
        public String toString() {
            return "Box[" + x + "," + y + " " + w + "x" + h + "]";
        }
    }

    /**
     * Settle the page after {@code moved} changed: it stays where it was put (kept inside the
     * page's width and top), and everything else slides down just enough to clear what's above.
     *
     * @return indexes of boxes now running past the bottom of the page
     */
    public static List<Integer> resolve(List<Box> boxes, int moved, int pageW, int pageH, int gap) {
        if (moved >= 0 && moved < boxes.size()) {
            Box m = boxes.get(moved);
            m.w = Math.min(m.w, pageW);
            m.x = Math.max(0, Math.min(pageW - m.w, m.x));
            m.y = Math.max(0, m.y);
        }
        List<Box> placed = new ArrayList<>();
        if (moved >= 0 && moved < boxes.size()) {
            placed.add(boxes.get(moved));
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            if (i != moved) {
                order.add(i);
            }
        }
        order.sort(Comparator.comparingInt((Integer i) -> boxes.get(i).y).thenComparingInt(i -> boxes.get(i).x));
        for (int i : order) {
            Box b = boxes.get(i);
            b.x = Math.max(0, Math.min(pageW - Math.min(b.w, pageW), b.x));
            boolean movedDown = true;
            while (movedDown) {
                movedDown = false;
                for (Box p : placed) {
                    if (b.overlaps(p, gap)) {
                        b.y = p.y + p.h + gap; // slide just below what it hit
                        movedDown = true;
                    }
                }
            }
            placed.add(b);
        }
        List<Integer> over = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            Box b = boxes.get(i);
            if (b.y + b.h > pageH) {
                over.add(i);
            }
        }
        return over;
    }

    /** The first y on the page where a box of this size fits among the others (for spill-over). */
    public static int freeY(List<Box> boxes, int x, int w, int h, int pageH, int gap) {
        for (int y = 0; y + h <= pageH; y += 2) {
            Box probe = new Box(x, y, w, h);
            boolean clear = true;
            for (Box b : boxes) {
                if (probe.overlaps(b, gap)) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                return y;
            }
        }
        return -1;
    }
}
