package com.pintland.log.client.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.LogClient;
import com.pintland.log.common.Protocol;

/**
 * The player's journal style: their "prefs-style" document read against the server's catalog
 * (layout.yml {@code styles}), with a default for every choice. Old settings (handwriting, effects,
 * seal colour) count until the player saves a style of their own, so nothing they chose before
 * is lost. Writes go back through {@link LogClient#saveProfileDoc}, so every change is a revision.
 */
public final class JournalStyle {

    /** Per-element look. {@code font} is a hand id from layout.yml fonts.hands, or "label". */
    public record Element(String font, int color, float scale, boolean italic, String align) {}

    private final JsonObject doc;
    private final JsonObject cfg;

    private JournalStyle(JsonObject doc, JsonObject cfg) {
        this.doc = doc;
        this.cfg = cfg;
    }

    public static JournalStyle current() {
        LogClient lc = LogClient.get();
        return new JournalStyle(lc.profileDoc(Protocol.DOC_STYLE), lc.config());
    }

    public JsonObject doc() {
        return doc;
    }

    /** A copy to edit and then {@link #save}. */
    public JsonObject editable() {
        return doc.deepCopy();
    }

    public static void save(JsonObject doc) {
        LogClient.get().saveProfileDoc(Protocol.DOC_STYLE, doc);
    }

    // ---- reading -----------------------------------------------------------------------------

    public String s(String key, String def) {
        JsonElement e = doc.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }

    public boolean b(String key, boolean def) {
        JsonElement e = doc.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : def;
    }

    public int i(String key, int def) {
        JsonElement e = doc.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsInt() : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    public long l(String key, long def) {
        JsonElement e = doc.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    /** A per-tab choice ({"default": x, "journal": y}), falling back to default, then {@code def}. */
    public String perTab(String key, String tab, String def) {
        JsonElement e = doc.get(key);
        if (e != null && e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has(tab) && o.get(tab).isJsonPrimitive()) {
                return o.get(tab).getAsString();
            }
            if (o.has("default") && o.get("default").isJsonPrimitive()) {
                return o.get("default").getAsString();
            }
        } else if (e != null && e.isJsonPrimitive()) {
            return e.getAsString();
        }
        return def;
    }

    public String hand() {
        return s("hand", LogClient.get().setting("hand", str(cfg, "fonts", "default-hand", "caveat")));
    }

    /** The font id for a hand id, from layout.yml fonts.hands. */
    public String fontFor(String handId) {
        if ("label".equals(handId)) {
            return str(cfg, "fonts", "label", "minecraft:default");
        }
        for (JsonElement e : arr(cfg, "fonts", "hands")) {
            if (e.isJsonObject() && handId.equals(e.getAsJsonObject().has("id") ? e.getAsJsonObject().get("id").getAsString() : "")) {
                return e.getAsJsonObject().has("font") ? e.getAsJsonObject().get("font").getAsString() : "minecraft:default";
            }
        }
        return "minecraft:default";
    }

    public Element element(String id, int defaultColor) {
        JsonObject el = doc.has("el") && doc.get("el").isJsonObject() && doc.getAsJsonObject("el").has(id)
                && doc.getAsJsonObject("el").get(id).isJsonObject() ? doc.getAsJsonObject("el").getAsJsonObject(id) : new JsonObject();
        String defaultFont = "label".equals(id) ? "label" : hand();
        String font = el.has("font") ? el.get("font").getAsString() : defaultFont;
        int color = el.has("color") ? parseColor(el.get("color").getAsString(), defaultColor) : defaultColor;
        float scale = el.has("scale") ? Math.max(0.5f, Math.min(2f, el.get("scale").getAsFloat())) : 1f;
        boolean italic = el.has("italic") && el.get("italic").getAsBoolean();
        String align = el.has("align") ? el.get("align").getAsString() : "left";
        return new Element(font, color, scale, italic, align);
    }

    public String paper(String tab) {
        return perTab("paper", tab, "parchment");
    }

    public String ruling(String tab) {
        return perTab("ruling", tab, "none");
    }

    public String template(String tab) {
        JsonElement e = doc.get("templates");
        if (e != null && e.isJsonObject() && e.getAsJsonObject().has(tab)) {
            return e.getAsJsonObject().get(tab).getAsString();
        }
        for (JsonElement t : arr(cfg, "tabs")) {
            if (t.isJsonObject() && tab.equals(t.getAsJsonObject().has("id") ? t.getAsJsonObject().get("id").getAsString() : "")
                    && t.getAsJsonObject().has("template")) {
                return t.getAsJsonObject().get("template").getAsString();
            }
        }
        JsonObject tabs = LogClient.get().profileDoc(Protocol.DOC_TABS);
        for (JsonElement t : tabs.has("tabs") && tabs.get("tabs").isJsonArray() ? tabs.getAsJsonArray("tabs") : new JsonArray()) {
            if (t.isJsonObject() && tab.equals(t.getAsJsonObject().get("id").getAsString()) && t.getAsJsonObject().has("template")) {
                return t.getAsJsonObject().get("template").getAsString();
            }
        }
        return "flow";
    }

    public String cover() {
        return s("cover", "leather");
    }

    public int coverTint() {
        return parseColor(s("cover-tint", "#6B3A1E"), 0xFF6B3A1E);
    }

    public String divider() {
        return s("divider", "dotted");
    }

    public String frame() {
        return s("frame", "tape");
    }

    public String dateFormat() {
        return s("date-format", "pintland");
    }

    public boolean effect(String key) {
        JsonElement fx = doc.get("fx");
        if (fx != null && fx.isJsonObject() && fx.getAsJsonObject().has(key)) {
            return fx.getAsJsonObject().get(key).getAsBoolean();
        }
        return LogClient.get().settingBool("fx." + key, true);
    }

    /**
     * The corner metal as drawn now. Copper turns exposed, weathered, then oxidized every
     * {@code days-per-stage} real days after it was fitted, unless waxed.
     */
    /** A styles list entry by id, or null. */
    public JsonObject styleEntry(String list, String id) {
        for (JsonElement e : arr(cfg, "styles", list)) {
            if (e.isJsonObject() && e.getAsJsonObject().has("id") && id.equals(e.getAsJsonObject().get("id").getAsString())) {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    /**
     * The corner texture for the player's corner style: corner_<metal>[_<copper stage>][_<variant>].
     * The matching clasp is the same name with clasp_ in front.
     */
    public String cornerTexture() {
        String id = s("corner", "gold");
        if ("none".equals(id)) {
            return null;
        }
        JsonObject entry = styleEntry("corners", id);
        String c = entry != null && entry.has("metal") ? entry.get("metal").getAsString() : id;
        String variant = entry != null && entry.has("variant") ? "_" + entry.get("variant").getAsString() : "";
        if ("copper".equals(c) && !b("waxed", false)) {
            int perStage = entry != null && entry.has("days-per-stage") ? Math.max(1, entry.get("days-per-stage").getAsInt()) : 14;
            long since = l("corner-since", System.currentTimeMillis());
            long days = (System.currentTimeMillis() - since) / 86_400_000L;
            int stage = (int) Math.min(3, days / perStage);
            c = new String[] {"copper", "copper_exposed", "copper_weathered", "copper_oxidized"}[stage];
        }
        return "pintland_log:gui/style/corner_" + c + variant;
    }

    /** How a picture frame holds the picture (tape, corners, pin, clip, none) and the texture it draws. */
    public String[] frameInfo(String id) {
        JsonObject e = styleEntry("frames", id);
        String kind = e != null && e.has("kind") ? e.get("kind").getAsString() : id;
        String tex = e != null && e.has("texture") ? e.get("texture").getAsString() : null;
        return new String[] {kind, tex};
    }

    /** The frame round the cover material, or null for none. */
    public String coverFrameTexture() {
        JsonObject e = styleEntry("cover-frames", s("cover-frame", "frame"));
        if (e == null) {
            return "none".equals(s("cover-frame", "frame")) ? null : "pintland_log:gui/style/book_frame";
        }
        return e.has("texture") ? e.get("texture").getAsString() : null;
    }

    /** The tab marker texture for a styled book. */
    public String tabMarkerTexture() {
        JsonObject e = styleEntry("tab-markers", s("tab-marker", "ribbon"));
        if (e == null || !e.has("texture")) {
            JsonArray all = arr(cfg, "styles", "tab-markers");
            e = all.isEmpty() || !all.get(0).isJsonObject() ? null : all.get(0).getAsJsonObject();
        }
        return e != null && e.has("texture") ? e.get("texture").getAsString() : "pintland_log:gui/style/bookmark";
    }

    /** The Minecraft item drawn for an icon texture (icon-items in layout.yml), or null to draw the texture. */
    public String iconItem(String icon) {
        if (icon == null || !(cfg.get("icon-items") instanceof JsonObject m) || !m.has(icon)) {
            return null;
        }
        String item = m.get(icon).getAsString();
        return item.isBlank() || "none".equals(item) ? null : item;
    }

    /** The texture for a catalog entry's id (covers, papers), or null. */
    public String catalogTexture(String list, String id) {
        for (JsonElement e : arr(cfg, "styles", list)) {
            if (e.isJsonObject() && id.equals(e.getAsJsonObject().get("id").getAsString()) && e.getAsJsonObject().has("texture")) {
                return e.getAsJsonObject().get("texture").getAsString();
            }
        }
        return null;
    }

    public boolean coverDyeable() {
        for (JsonElement e : arr(cfg, "styles", "covers")) {
            if (e.isJsonObject() && cover().equals(e.getAsJsonObject().get("id").getAsString())) {
                return e.getAsJsonObject().has("dyeable") && e.getAsJsonObject().get("dyeable").getAsBoolean();
            }
        }
        return false;
    }

    /** Ink that reads on this paper (light ink on slate), if the paper names one. */
    public Integer paperInk(String paperId) {
        for (JsonElement e : arr(cfg, "styles", "papers")) {
            if (e.isJsonObject() && paperId.equals(e.getAsJsonObject().get("id").getAsString()) && e.getAsJsonObject().has("ink")) {
                return parseColor(e.getAsJsonObject().get("ink").getAsString(), 0xFF3A2414);
            }
        }
        return null;
    }

    // ---- helpers -----------------------------------------------------------------------------

    public static int parseColor(String hex, int def) {
        try {
            return 0xFF000000 | Integer.parseInt(hex.replace("#", ""), 16);
        } catch (RuntimeException e) {
            return def;
        }
    }

    public static String hex(int argb) {
        return String.format("#%06X", argb & 0xFFFFFF);
    }

    public static JsonArray arr(JsonObject root, String... path) {
        JsonElement cur = root;
        for (String p : path) {
            if (cur == null || !cur.isJsonObject()) {
                return new JsonArray();
            }
            cur = cur.getAsJsonObject().get(p);
        }
        return cur != null && cur.isJsonArray() ? cur.getAsJsonArray() : new JsonArray();
    }

    static String str(JsonObject root, String a, String b, String def) {
        JsonElement e = root.has(a) && root.get(a).isJsonObject() ? root.getAsJsonObject(a).get(b) : null;
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }
}
