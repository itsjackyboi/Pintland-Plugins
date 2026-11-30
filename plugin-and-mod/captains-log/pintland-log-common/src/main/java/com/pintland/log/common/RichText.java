package com.pintland.log.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Formatted text for a page: every character carries its own style (bold, italic, underline,
 * strikethrough, colour, size, hand), like a word processor. Stored as runs of equal style in a
 * small JSON body, {@code {"rich":1,"runs":[{"t":"Hello","b":1,"c":"#B02E26","s":1.25,"f":"caveat"}]}}.
 * Plain text stays plain: a body that isn't rich JSON is just text with the default style.
 *
 * <p>The server reads {@link #plain} for search, export and the vanilla book; Markdown export
 * keeps bold and italic.
 */
public final class RichText {

    /** One character's look. Null colour, font and 1.0 size mean "the box's own default". */
    /**
     * One character's look. Null colour, font and 1.0 size mean "the box's own default".
     * {@code highlight} is a marker colour behind the letters; {@code underlineColor} colours the
     * underline (null: same as the ink).
     */
    public record Style(boolean bold, boolean italic, boolean underline, boolean strike, Integer color, float size, String font,
                        Integer highlight, Integer underlineColor) {
        public static final Style PLAIN = new Style(false, false, false, false, null, 1f, null, null, null);

        public Style(boolean bold, boolean italic, boolean underline, boolean strike, Integer color, float size, String font) {
            this(bold, italic, underline, strike, color, size, font, null, null);
        }

        public Style withBold(boolean v) {
            return new Style(v, italic, underline, strike, color, size, font, highlight, underlineColor);
        }

        public Style withItalic(boolean v) {
            return new Style(bold, v, underline, strike, color, size, font, highlight, underlineColor);
        }

        public Style withUnderline(boolean v) {
            return new Style(bold, italic, v, strike, color, size, font, highlight, underlineColor);
        }

        public Style withStrike(boolean v) {
            return new Style(bold, italic, underline, v, color, size, font, highlight, underlineColor);
        }

        public Style withColor(Integer v) {
            return new Style(bold, italic, underline, strike, v, size, font, highlight, underlineColor);
        }

        public Style withSize(float v) {
            return new Style(bold, italic, underline, strike, color, Math.max(0.5f, Math.min(3f, v)), font, highlight, underlineColor);
        }

        public Style withFont(String v) {
            return new Style(bold, italic, underline, strike, color, size, v, highlight, underlineColor);
        }

        public Style withHighlight(Integer v) {
            return new Style(bold, italic, underline, strike, color, size, font, v, underlineColor);
        }

        public Style withUnderlineColor(Integer v) {
            return new Style(bold, italic, underline || v != null, strike, color, size, font, highlight, v);
        }
    }

    private final StringBuilder text = new StringBuilder();
    private final List<Style> styles = new ArrayList<>();

    public RichText() {}

    public static RichText of(String plain) {
        RichText r = new RichText();
        r.insert(0, plain == null ? "" : plain, Style.PLAIN);
        return r;
    }

    public RichText copy() {
        RichText r = new RichText();
        r.text.append(text);
        r.styles.addAll(styles);
        return r;
    }

    public int length() {
        return text.length();
    }

    public String text() {
        return text.toString();
    }

    public Style styleAt(int i) {
        if (styles.isEmpty()) {
            return Style.PLAIN;
        }
        return styles.get(Math.max(0, Math.min(styles.size() - 1, i)));
    }

    // ---- editing --------------------------------------------------------------------------------

    public void insert(int pos, String s, Style style) {
        pos = Math.max(0, Math.min(text.length(), pos));
        text.insert(pos, s);
        for (int i = 0; i < s.length(); i++) {
            styles.add(pos + i, style);
        }
    }

    public void delete(int start, int end) {
        start = Math.max(0, Math.min(text.length(), start));
        end = Math.max(start, Math.min(text.length(), end));
        text.delete(start, end);
        styles.subList(start, end).clear();
    }

    /** Change the style of a range with a function (e.g. {@code s -> s.withBold(true)}). */
    public void apply(int start, int end, java.util.function.UnaryOperator<Style> f) {
        start = Math.max(0, Math.min(text.length(), start));
        end = Math.max(start, Math.min(text.length(), end));
        for (int i = start; i < end; i++) {
            styles.set(i, f.apply(styles.get(i)));
        }
    }

    /** True if every character in the range has the property (for toggling bold and the like). */
    public boolean all(int start, int end, java.util.function.Predicate<Style> test) {
        if (start >= end) {
            return false;
        }
        for (int i = Math.max(0, start); i < Math.min(text.length(), end); i++) {
            if (!test.test(styles.get(i))) {
                return false;
            }
        }
        return true;
    }

    // ---- runs and storage ------------------------------------------------------------------------

    public record Run(String text, Style style) {}

    public List<Run> runs() {
        List<Run> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            Style s = styles.get(i);
            int j = i + 1;
            while (j < text.length() && Objects.equals(styles.get(j), s)) {
                j++;
            }
            out.add(new Run(text.substring(i, j), s));
            i = j;
        }
        return out;
    }

    public String toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("rich", 1);
        JsonArray arr = new JsonArray();
        for (Run r : runs()) {
            JsonObject j = new JsonObject();
            j.addProperty("t", r.text());
            Style s = r.style();
            if (s.bold()) {
                j.addProperty("b", 1);
            }
            if (s.italic()) {
                j.addProperty("i", 1);
            }
            if (s.underline()) {
                j.addProperty("u", 1);
            }
            if (s.strike()) {
                j.addProperty("x", 1);
            }
            if (s.color() != null) {
                j.addProperty("c", String.format("#%06X", s.color() & 0xFFFFFF));
            }
            if (s.size() != 1f) {
                j.addProperty("s", s.size());
            }
            if (s.font() != null) {
                j.addProperty("f", s.font());
            }
            if (s.highlight() != null) {
                j.addProperty("h", String.format("#%08X", s.highlight()));
            }
            if (s.underlineColor() != null) {
                j.addProperty("uc", String.format("#%06X", s.underlineColor() & 0xFFFFFF));
            }
            arr.add(j);
        }
        o.add("runs", arr);
        return o.toString();
    }

    /** True if a stored body is rich text (otherwise it's plain). */
    public static boolean isRich(String body) {
        return body != null && body.startsWith("{\"rich\":");
    }

    /** Read a stored body: rich JSON, or plain text with the default style. */
    public static RichText parse(String body) {
        if (!isRich(body)) {
            return of(body);
        }
        RichText r = new RichText();
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            for (JsonElement e : o.getAsJsonArray("runs")) {
                JsonObject j = e.getAsJsonObject();
                Integer color = null;
                if (j.has("c")) {
                    try {
                        color = 0xFF000000 | Integer.parseInt(j.get("c").getAsString().replace("#", ""), 16);
                    } catch (NumberFormatException ignored) {
                        // bad colour: default ink
                    }
                }
                Style s = new Style(j.has("b"), j.has("i"), j.has("u"), j.has("x"), color,
                        j.has("s") ? j.get("s").getAsFloat() : 1f, j.has("f") ? j.get("f").getAsString() : null,
                        hex(j, "h", false), hex(j, "uc", true));
                r.insert(r.length(), j.get("t").getAsString(), s);
            }
        } catch (RuntimeException e) {
            return of(body); // never lose the words: show the raw body
        }
        return r;
    }

    /** "#RRGGBB" or "#AARRGGBB" from a run, or null. {@code opaque} forces full alpha. */
    private static Integer hex(JsonObject j, String k, boolean opaque) {
        if (!j.has(k)) {
            return null;
        }
        try {
            String h = j.get(k).getAsString().replace("#", "");
            int v = (int) Long.parseLong(h, 16);
            return opaque || h.length() <= 6 ? 0xFF000000 | v : v;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The words without formatting (search, export, vanilla books). */
    public static String plain(String body) {
        return isRich(body) ? parse(body).text() : body;
    }

    /** Markdown with bold, italic and strikethrough kept (export). */
    public static String markdown(String body) {
        if (!isRich(body)) {
            return body;
        }
        StringBuilder sb = new StringBuilder();
        for (Run r : parse(body).runs()) {
            String t = r.text();
            if (t.isBlank()) {
                sb.append(t);
                continue;
            }
            String mark = (r.style().bold() ? "**" : "") + (r.style().italic() ? "*" : "");
            String strike = r.style().strike() ? "~~" : "";
            sb.append(strike).append(mark).append(t).append(new StringBuilder(mark).reverse()).append(strike);
        }
        return sb.toString();
    }
}
