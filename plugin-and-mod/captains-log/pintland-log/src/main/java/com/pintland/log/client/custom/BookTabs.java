package com.pintland.log.client.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.client.LogClient;
import com.pintland.log.common.Protocol;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The tabs of this player's book: the server's tabs (layout.yml) as the player renamed,
 * recoloured, re-iconed, reordered, hid or removed them, plus tabs they made themselves. Kept in
 * their "prefs-tabs" document. Trash always stays, so nothing can become unreachable.
 */
public final class BookTabs {

    /**
     * @param icon      a bundle texture id, or null when {@code iconItem} is set
     * @param iconItem  a Minecraft item id drawn as the icon (e.g. "minecraft:compass"), or null
     * @param removed   deleted from the book (its pages went to {@code into}, or the Trash)
     */
    public record Tab(String id, String title, int color, String icon, String iconItem, boolean hidden, boolean removed,
                      String into, boolean custom, String kind) {}

    private BookTabs() {}

    /** Every tab, in the player's order, including hidden and removed ones (for the Tabs screen). */
    public static List<Tab> all() {
        LogClient lc = LogClient.get();
        Map<String, Tab> server = new LinkedHashMap<>();
        for (JsonElement e : JournalStyle.arr(lc.config(), "tabs")) {
            if (!e.isJsonObject()) {
                continue;
            }
            JsonObject t = e.getAsJsonObject();
            if (t.has("enabled") && !t.get("enabled").getAsBoolean()) {
                continue;
            }
            String id = t.get("id").getAsString();
            server.put(id, new Tab(id, t.has("title") ? t.get("title").getAsString() : id,
                    JournalStyle.parseColor(t.has("color") ? t.get("color").getAsString() : "#8C2F1F", 0xFF8C2F1F),
                    t.has("icon") ? t.get("icon").getAsString() : "pintland_log:gui/icon_log", null, false, false, null, false,
                    t.has("kind") ? t.get("kind").getAsString() : "entries"));
        }
        List<Tab> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (JsonElement e : mine()) {
            if (!e.isJsonObject() || !e.getAsJsonObject().has("id")) {
                continue;
            }
            JsonObject o = e.getAsJsonObject();
            String id = o.get("id").getAsString();
            if (!seen.add(id)) {
                continue; // the same tab twice (two computers saving at once): the first wins
            }
            Tab base = server.remove(id);
            boolean custom = id.startsWith(Protocol.CUSTOM_TAB_PREFIX);
            if (base == null && !custom) {
                continue; // a server tab that no longer exists
            }
            if (base == null) {
                base = new Tab(id, id.substring(2), 0xFF5A4A3A, "pintland_log:gui/icon_journal", null, false, false, null, true, "journal");
            }
            boolean trash = "trash".equals(id);
            out.add(new Tab(id, o.has("title") ? o.get("title").getAsString() : base.title(),
                    o.has("color") ? JournalStyle.parseColor(o.get("color").getAsString(), base.color()) : base.color(),
                    o.has("icon") ? o.get("icon").getAsString() : base.icon(),
                    o.has("item") ? o.get("item").getAsString() : null,
                    !trash && o.has("hidden") && o.get("hidden").getAsBoolean(),
                    !trash && o.has("removed") && o.get("removed").getAsBoolean(),
                    o.has("into") && o.get("into").isJsonPrimitive() ? o.get("into").getAsString() : null, custom, base.kind()));
        }
        // Server tabs the player has never touched keep their place at the end, Trash last.
        Tab trash = server.remove("trash");
        out.addAll(server.values());
        if (trash != null) {
            out.add(trash);
        } else if (out.stream().noneMatch(t -> "trash".equals(t.id()))) {
            out.add(new Tab("trash", "Trash", 0xFF4A3A2E, "pintland_log:gui/icon_trash", null, false, false, null, false, "trash"));
        }
        return out;
    }

    /** The tabs shown on the book's edge. */
    public static List<Tab> visible() {
        return all().stream().filter(t -> !t.hidden() && !t.removed()).toList();
    }

    public static Tab get(String id) {
        return all().stream().filter(t -> t.id().equals(id)).findFirst().orElse(null);
    }

    /** Tabs a page can live in (for "Move to tab" and routing): visible or hidden, never removed or Trash. */
    public static List<Tab> destinations() {
        return all().stream().filter(t -> !t.removed() && !"trash".equals(t.id()) && !"search".equals(t.id())).toList();
    }

    public static JsonArray mine() {
        JsonObject doc = LogClient.get().profileDoc(Protocol.DOC_TABS);
        return doc.has("tabs") && doc.get("tabs").isJsonArray() ? doc.getAsJsonArray("tabs") : new JsonArray();
    }

    /**
     * Write the whole list back in this order. Every tab is written, so the order sticks even for
     * server tabs the player didn't otherwise change.
     */
    public static void save(List<Tab> tabs, Map<String, JsonObject> extra) {
        JsonObject doc = LogClient.get().profileDoc(Protocol.DOC_TABS).deepCopy();
        JsonArray arr = new JsonArray();
        for (Tab t : tabs) {
            JsonObject o = new JsonObject();
            o.addProperty("id", t.id());
            o.addProperty("title", t.title());
            o.addProperty("color", JournalStyle.hex(t.color()));
            if (t.icon() != null) {
                o.addProperty("icon", t.icon());
            }
            if (t.iconItem() != null) {
                o.addProperty("item", t.iconItem());
            }
            if (t.hidden()) {
                o.addProperty("hidden", true);
            }
            if (t.removed()) {
                o.addProperty("removed", true);
                if (t.into() != null) {
                    o.addProperty("into", t.into());
                }
            }
            JsonObject more = extra == null ? null : extra.get(t.id());
            if (more != null) {
                more.entrySet().forEach(en -> o.add(en.getKey(), en.getValue()));
            }
            arr.add(o);
        }
        doc.add("tabs", arr);
        LogClient.get().saveProfileDoc(Protocol.DOC_TABS, doc);
    }
}
