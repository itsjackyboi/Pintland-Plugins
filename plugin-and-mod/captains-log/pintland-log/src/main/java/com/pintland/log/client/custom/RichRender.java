package com.pintland.log.client.custom;

import com.pintland.log.common.RichText;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * Lays out and draws {@link RichText}: word wrap across style changes (each run keeps its own
 * hand, size, ink, bold/italic/underline/strike, highlight), plus the box-level effects of the
 * desk editor: letter spacing, outline, shadow, handwriting wobble, text on a curve, a drop cap
 * and bullet, numbered or tickable lists.
 */
public final class RichRender {
    private RichRender() {}

    /**
     * Box-level text effects. {@code list}: null, "bullet", "number" or "check"; {@code checked}:
     * which paragraphs of a checklist are ticked; {@code arc}: degrees of curve (0 = straight,
     * positive bends like a smile's top, negative like a banner).
     */
    public record Fx(float spacing, Integer outline, boolean shadow, boolean jitter, int arc, boolean dropcap, String list,
                     Set<Integer> checked) {
        public static final Fx NONE = new Fx(0, null, false, false, 0, false, null, Set.of());

        boolean perChar() {
            return spacing != 0 || outline != null || jitter || arc != 0;
        }
    }

    /** One drawable piece: characters [start, end) of the text. */
    public record Piece(String text, int start, int end, FormattedCharSequence seq, int x, int width, int color, float scale,
                        Style mc, Integer highlight, Integer underlineColor, boolean drop) {}

    /** {@code marker}: the list mark drawn before this line ("•", "3.", "[ ]", "[x]"), or null. */
    public record Line(List<Piece> pieces, int y, int height, int start, int end, String marker, int indent) {
        public Line(List<Piece> pieces, int y, int height, int start, int end) {
            this(pieces, y, height, start, end, null, 0);
        }
    }

    public static List<Line> layout(Font font, RichText rt, int width, Style base, int baseColor, float baseScale, int lineH,
                                    boolean art) {
        return layout(font, rt, width, base, baseColor, baseScale, lineH, art, Fx.NONE);
    }

    /**
     * @param base      the box's own style (font) used where a character has no font of its own
     * @param baseColor the box's ink
     * @param baseScale the box's size
     * @param lineH     line height at scale 1
     */
    public static List<Line> layout(Font font, RichText rt, int width, Style base, int baseColor, float baseScale, int lineH,
                                    boolean art, Fx fx) {
        List<Line> lines = new ArrayList<>();
        String text = rt.text();
        int listIndent = fx.list() == null ? 0 : Math.round((fx.list().equals("number") ? 12 : 9) * baseScale);
        // drop cap: the first letter, big, with the first lines indented around it
        Piece drop = null;
        int dropW = 0, dropH = 0, i = 0;
        if (fx.dropcap() && !text.isEmpty() && !Character.isWhitespace(text.charAt(0))) {
            RichText.Style s0 = rt.styleAt(0);
            float ds = baseScale * 2.6f;
            Style st = mcStyle(base, s0, art);
            FormattedCharSequence seq = Component.literal(text.substring(0, 1)).withStyle(st).getVisualOrderText();
            dropW = Math.round(font.width(seq) * ds) + 2;
            dropH = Math.round(lineH * baseScale * 2);
            drop = new Piece(text.substring(0, 1), 0, 1, seq, 0, dropW - 2, s0.color() != null ? s0.color() : baseColor, ds, st,
                    s0.highlight(), null, true);
            i = 1;
        }
        List<Piece> cur = new ArrayList<>();
        if (drop != null) {
            cur.add(drop);
        }
        int x = 0, y = 0, lineStart = 0, para = 0;
        float lineScale = baseScale;
        boolean paraStart = true;
        String marker = marker(fx, para);
        while (i <= text.length()) {
            int indent = listIndent + (y < dropH ? dropW : 0);
            if (i == text.length() || text.charAt(i) == '\n') {
                int h = Math.round(lineH * lineScale);
                lines.add(new Line(cur, y, h, lineStart, i, paraStart ? marker : null, indent));
                y += h;
                cur = new ArrayList<>();
                x = 0;
                lineScale = baseScale;
                lineStart = i + 1;
                i++;
                para++;
                paraStart = true;
                marker = marker(fx, para);
                continue;
            }
            // one word (with its trailing spaces), split further where the style changes
            int j = i;
            while (j < text.length() && text.charAt(j) != '\n' && text.charAt(j) != ' ') {
                j++;
            }
            while (j < text.length() && text.charAt(j) == ' ') {
                j++;
            }
            List<Piece> word = new ArrayList<>();
            int wordW = 0, k = i;
            while (k < j) {
                RichText.Style s = rt.styleAt(k);
                int m = k + 1;
                while (m < j && rt.styleAt(m).equals(s)) {
                    m++;
                }
                String chunk = text.substring(k, m);
                float scale = baseScale * s.size();
                Style st = mcStyle(base, s, art);
                FormattedCharSequence seq = Component.literal(chunk).withStyle(st).getVisualOrderText();
                int w = Math.round((font.width(seq) + fx.spacing() * chunk.length()) * scale);
                int color = s.color() != null ? s.color() : baseColor;
                word.add(new Piece(chunk, k, m, seq, wordW, w, color, scale, st, s.highlight(), s.underline() ? s.underlineColor() : null, false));
                wordW += w;
                lineScale = Math.max(lineScale, scale);
                k = m;
            }
            if (x > 0 && x + wordW - trailing(font, word) > width - indent) {
                int h = Math.round(lineH * lineScale);
                lines.add(new Line(cur, y, h, lineStart, i, paraStart ? marker : null, indent));
                paraStart = false;
                y += h;
                cur = new ArrayList<>();
                x = 0;
                lineStart = i;
                indent = listIndent + (y < dropH ? dropW : 0);
            }
            for (Piece p : word) {
                cur.add(new Piece(p.text(), p.start(), p.end(), p.seq(), indent + x + p.x(), p.width(), p.color(), p.scale(), p.mc(),
                        p.highlight(), p.underlineColor(), false));
            }
            x += wordW;
            i = j;
        }
        // a drop cap taller than the text still needs its room
        if (drop != null && !lines.isEmpty()) {
            Line last = lines.get(lines.size() - 1);
            int bottom = last.y() + last.height();
            if (bottom < dropH) {
                lines.set(lines.size() - 1, new Line(last.pieces(), last.y(), last.height() + dropH - bottom, last.start(), last.end(),
                        last.marker(), last.indent()));
            }
        }
        return lines;
    }

    private static String marker(Fx fx, int para) {
        if (fx.list() == null) {
            return null;
        }
        return switch (fx.list()) {
            case "number" -> (para + 1) + ".";
            case "check" -> fx.checked().contains(para) ? "[x]" : "[ ]";
            default -> "•";
        };
    }

    private static int trailing(Font font, List<Piece> word) {
        if (word.isEmpty()) {
            return 0;
        }
        Piece last = word.get(word.size() - 1);
        int spaces = 0;
        for (int i = last.text().length() - 1; i >= 0 && last.text().charAt(i) == ' '; i--) {
            spaces++;
        }
        return Math.round(font.width(" ") * spaces * last.scale());
    }

    public static Style mcStyle(Style base, RichText.Style s, boolean art) {
        Style st = base;
        if (s.font() != null && (art || s.font().startsWith("minecraft"))) {
            String f = JournalStyle.current().fontFor(s.font());
            if (art || f.startsWith("minecraft:")) {
                st = st.withFont(new FontDescription.Resource(Identifier.parse(f)));
            }
        }
        return st.withBold(s.bold()).withItalic(s.italic() || Boolean.TRUE.equals(base.isItalic()))
                .withUnderlined(s.underline() && s.underlineColor() == null).withStrikethrough(s.strike());
    }

    /** Draw laid-out lines at (x, y), each line aligned within {@code width}. */
    public static void draw(GuiGraphics g, Font font, List<Line> lines, int x, int y, int width, String align) {
        draw(g, font, lines, x, y, width, align, Fx.NONE);
    }

    public static void draw(GuiGraphics g, Font font, List<Line> lines, int x, int y, int width, String align, Fx fx) {
        for (Line l : lines) {
            int lw = lineWidth(l);
            int off = "center".equals(align) ? (width - lw - l.indent()) / 2 : "right".equals(align) ? width - lw - l.indent() : 0;
            if (l.marker() != null) {
                int mc = l.pieces().isEmpty() ? 0xFF3A2414 : firstColor(l);
                if (l.marker().startsWith("[")) {
                    int s = 6, bx = x + off + l.indent() - 9 - (fx.dropcap() ? 0 : 0), by = y + l.y() + Math.max(1, (l.height() - s) / 2);
                    bx = x + Math.max(0, l.indent() - 9);
                    g.fill(bx, by, bx + s, by + 1, mc);
                    g.fill(bx, by + s - 1, bx + s, by + s, mc);
                    g.fill(bx, by, bx + 1, by + s, mc);
                    g.fill(bx + s - 1, by, bx + s, by + s, mc);
                    if ("[x]".equals(l.marker())) {
                        for (int k = 1; k < s - 1; k++) {
                            g.fill(bx + k, by + k, bx + k + 1, by + k + 1, mc);
                            g.fill(bx + s - 1 - k, by + k, bx + s - k, by + k + 1, mc);
                        }
                    }
                } else {
                    g.drawString(font, l.marker(), x + Math.max(0, l.indent() - font.width(l.marker()) - 2),
                            y + l.y() + Math.max(0, l.height() - 9), mc, false);
                }
            }
            for (Piece p : l.pieces()) {
                if (p.drop()) {
                    g.pose().pushMatrix();
                    g.pose().translate(x, y);
                    g.pose().scale(p.scale(), p.scale());
                    g.drawString(font, p.seq(), 0, 0, p.color(), fx.shadow());
                    g.pose().popMatrix();
                    continue;
                }
                int baseline = l.height() - Math.round(9 * p.scale());
                int px = x + off + p.x(), py = y + l.y() + Math.max(0, baseline);
                if (p.highlight() != null) {
                    int hc = (p.highlight() >>> 24) == 0xFF ? (0x70 << 24) | (p.highlight() & 0xFFFFFF) : p.highlight();
                    g.fill(px - 1, py, px + trimmedWidth(font, p), py + Math.round(9 * p.scale()), hc);
                }
                if (fx.arc() != 0) {
                    continue; // drawn per line below
                }
                if (fx.perChar()) {
                    drawChars(g, font, p, px, py, fx, null);
                } else {
                    g.pose().pushMatrix();
                    g.pose().translate(px, py);
                    g.pose().scale(p.scale(), p.scale());
                    g.drawString(font, p.seq(), 0, 0, p.color(), fx.shadow());
                    g.pose().popMatrix();
                }
                if (p.underlineColor() != null) {
                    g.fill(px, py + Math.round(9 * p.scale()), px + trimmedWidth(font, p), py + Math.round(9 * p.scale()) + 1,
                            p.underlineColor());
                }
            }
            if (fx.arc() != 0) {
                drawArc(g, font, l, x + off, y, width, fx);
            }
        }
    }

    private static int firstColor(Line l) {
        for (Piece p : l.pieces()) {
            if (!p.drop()) {
                return p.color();
            }
        }
        return 0xFF3A2414;
    }

    private static int trimmedWidth(Font font, Piece p) {
        String t = p.text();
        int n = t.length();
        while (n > 0 && t.charAt(n - 1) == ' ') {
            n--;
        }
        return n == t.length() ? p.width() : Math.round(p.width() * (n / (float) Math.max(1, t.length())));
    }

    private static int lineWidth(Line l) {
        int w = 0;
        for (Piece p : l.pieces()) {
            if (!p.drop()) {
                w = Math.max(w, p.x() + p.width() - l.indent());
            }
        }
        return w;
    }

    /** One character at a time: spacing, outline, wobble. {@code arcAt} places each character on the curve. */
    private static void drawChars(GuiGraphics g, Font font, Piece p, int px, int py, Fx fx, float[] arcAt) {
        float cx = 0;
        for (int k = 0; k < p.text().length(); k++) {
            String ch = p.text().substring(k, k + 1);
            FormattedCharSequence seq = Component.literal(ch).withStyle(p.mc()).getVisualOrderText();
            float cw = font.width(seq);
            int idx = p.start() + k;
            float dy = 0, rot = 0;
            int color = p.color();
            if (fx.jitter()) {
                int hsh = idx * 73856093 ^ 0x5bd1e995;
                dy = ((hsh >>> 3) % 3 - 1) * 0.5f;
                rot = ((hsh >>> 7) % 5 - 2) * 1.2f;
                int a = 0xD8 + ((hsh >>> 11) % 0x28);
                color = (Math.min(255, a) << 24) | (color & 0xFFFFFF);
            }
            g.pose().pushMatrix();
            g.pose().translate(px + cx * p.scale(), py + dy);
            g.pose().scale(p.scale(), p.scale());
            if (rot != 0) {
                g.pose().translate(cw / 2f, 4.5f);
                g.pose().rotate((float) Math.toRadians(rot));
                g.pose().translate(-cw / 2f, -4.5f);
            }
            if (fx.outline() != null) {
                for (int[] o : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {1, 1}, {-1, 1}, {1, -1}}) {
                    g.drawString(font, seq, o[0], o[1], fx.outline(), false);
                }
            }
            g.drawString(font, seq, 0, 0, color, fx.shadow() && fx.outline() == null);
            g.pose().popMatrix();
            cx += cw + fx.spacing();
        }
    }

    /** A line bent along a circle: banners, stamps, round labels. */
    private static void drawArc(GuiGraphics g, Font font, Line l, int x, int y, int width, Fx fx) {
        int lw = Math.max(1, lineWidth(l));
        double ang = Math.toRadians(Math.max(-300, Math.min(300, fx.arc())));
        double r = lw / Math.abs(ang);
        float sign = fx.arc() > 0 ? 1 : -1;
        int left = l.indent();
        for (Piece p : l.pieces()) {
            if (p.drop()) {
                continue;
            }
            float cx = 0;
            for (int k = 0; k < p.text().length(); k++) {
                String ch = p.text().substring(k, k + 1);
                FormattedCharSequence seq = Component.literal(ch).withStyle(p.mc()).getVisualOrderText();
                float cw = font.width(seq) * p.scale();
                double along = (p.x() - left) + cx + cw / 2.0 - lw / 2.0; // distance from the middle of the line
                double t = along / r;
                double ox = r * Math.sin(t), oy = sign * r * (1 - Math.cos(t));
                g.pose().pushMatrix();
                g.pose().translate((float) (x + left + lw / 2.0 + ox), (float) (y + l.y() + oy));
                g.pose().rotate((float) (sign * t));
                g.pose().translate(-cw / 2f, 0);
                g.pose().scale(p.scale(), p.scale());
                if (fx.outline() != null) {
                    for (int[] o : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                        g.drawString(font, seq, o[0], o[1], fx.outline(), false);
                    }
                }
                g.drawString(font, seq, 0, 0, p.color(), fx.shadow());
                g.pose().popMatrix();
                cx += cw + fx.spacing() * p.scale();
            }
        }
    }

    public static int height(List<Line> lines) {
        return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).y() + lines.get(lines.size() - 1).height();
    }

    /** Which paragraph a character index sits in (for ticking checklist items). */
    public static int paragraphOf(String text, int index) {
        int n = 0;
        for (int i = 0; i < Math.min(index, text.length()); i++) {
            if (text.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }
}
