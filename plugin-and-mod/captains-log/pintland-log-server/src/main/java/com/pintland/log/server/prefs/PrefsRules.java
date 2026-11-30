package com.pintland.log.server.prefs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.Wording;
import com.pintland.log.server.config.Customization;
import com.pintland.log.server.db.LogRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The pure part of {@link PrefsService}: reading the documents and deciding. No Bukkit. */
public final class PrefsRules {
    private PrefsRules() {}

    /** What to do with one automatic entry for one player. */
    /**
     * @param mode "review" (wait in the inbox for the player), "auto" (file it straight away) or "off"
     */
    public record Decision(boolean write, String tab, List<String> ownLines, boolean toast, String mode) {
        public boolean review() {
            return "review".equals(mode);
        }
    }

    /** Things that come from people auto-file by default; everything else waits for review. */
    public static final java.util.Set<String> AUTO_BY_DEFAULT = java.util.Set.of("gm", "received-note", "letter");

    public static String defaultMode(String type) {
        return AUTO_BY_DEFAULT.contains(type) ? "auto" : "review";
    }

    /** The parsed documents. Missing documents are empty objects. */
    public record Prefs(JsonObject events, JsonObject tabs, JsonObject wording) {
        public static final Prefs EMPTY = new Prefs(new JsonObject(), new JsonObject(), new JsonObject());
    }

    /** DB thread. The newest visible document of each kind wins. */
    public static Prefs load(LogRepository repo, String uuid) throws java.sql.SQLException {
        JsonObject events = null, tabs = null, wording = null;
        for (LogRepository.ItemView v : repo.list(LogRepository.Owner.player(uuid), Protocol.TAB_PROFILE, 0, 50, false)) {
            JsonObject body = parse(v.text());
            switch (v.type()) {
                case Protocol.DOC_EVENTS -> events = events == null ? body : events;
                case Protocol.DOC_TABS -> tabs = tabs == null ? body : tabs;
                case Protocol.DOC_WORDING -> wording = wording == null ? body : wording;
                default -> { }
            }
        }
        return new Prefs(nz(events), nz(tabs), nz(wording));
    }

    private static JsonObject parse(String text) {
        try {
            JsonElement e = text == null ? null : JsonParser.parseString(text);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException ex) {
            return new JsonObject();
        }
    }

    private static JsonObject nz(JsonObject o) {
        return o == null ? new JsonObject() : o;
    }

    /** Pure, for tests. */
    public static Decision decide(Prefs p, Customization rules, List<String> serverTabs, String type,
                                  Map<String, String> vars, String defaultTab, String customTrigger) {
        boolean locked = rules.locked("events." + type);
        JsonObject t = obj(obj(p.events(), "types"), type);
        if (!locked) {
            if ("off".equals(str(t, "mode")) || t.has("on") && !t.get("on").getAsBoolean()) {
                return new Decision(false, defaultTab, List.of(), false, "off");
            }
            if (t.has("min") && vars != null && vars.containsKey("amount")) {
                try {
                    double amount = Double.parseDouble(vars.get("amount").replace(",", ""));
                    if (amount < t.get("min").getAsDouble()) {
                        return new Decision(false, defaultTab, List.of(), false, "off");
                    }
                } catch (NumberFormatException ignored) {
                    // not a number: write it
                }
            }
        }
        String tab = defaultTab;
        if (!locked && t.has("tab") && t.get("tab").isJsonPrimitive() && usable(p, serverTabs, t.get("tab").getAsString())) {
            tab = t.get("tab").getAsString();
        }
        tab = followRemoved(p, serverTabs, tab);
        List<String> own = List.of();
        if (rules.allowOwnWording() && !rules.locked("wording") && !locked) {
            JsonArray lines = arr(obj(p.wording(), "types"), type);
            if (lines.size() > 0) {
                List<String> raw = new ArrayList<>();
                lines.forEach(l -> raw.add(l.isJsonPrimitive() ? l.getAsString() : ""));
                own = Wording.cleanAll(raw, Wording.allowed(type, customTrigger), rules.maxWordingLength());
            }
        }
        boolean toast = !t.has("toast") || t.get("toast").getAsBoolean();
        String mode = locked ? "auto" : str(t, "mode") != null ? str(t, "mode") : defaultMode(type);
        if (!"review".equals(mode)) {
            mode = "auto";
        }
        return new Decision(true, tab, own, toast, mode);
    }

    public static boolean usable(Prefs p, List<String> serverTabs, String tab) {
        if (tab == null || "trash".equals(tab)) {
            return false;
        }
        JsonObject entry = tabEntry(p, tab);
        if (entry != null && entry.has("removed") && entry.get("removed").getAsBoolean()) {
            return false;
        }
        return serverTabs.contains(tab) || (tab.startsWith(Protocol.CUSTOM_TAB_PREFIX) && entry != null);
    }

    /**
     * If the player deleted the tab an entry would land in, send it where they moved that tab's
     * pages ("into"); if they binned them, to their first remaining tab. Never into the Trash.
     */
    public static String followRemoved(Prefs p, List<String> serverTabs, String tab) {
        for (int hops = 0; hops < 8; hops++) {
            JsonObject entry = tabEntry(p, tab);
            if (entry == null || !entry.has("removed") || !entry.get("removed").getAsBoolean()) {
                return tab;
            }
            String into = entry.has("into") && entry.get("into").isJsonPrimitive() ? entry.get("into").getAsString() : null;
            if (into == null || into.equals(tab)) {
                break;
            }
            tab = into;
        }
        for (String s : serverTabs) {
            if (!"trash".equals(s) && usable(p, serverTabs, s)) {
                return s;
            }
        }
        return "log";
    }

    private static JsonObject tabEntry(Prefs p, String tab) {
        for (JsonElement e : arr(p.tabs(), "tabs")) {
            if (e.isJsonObject() && e.getAsJsonObject().has("id") && tab.equals(e.getAsJsonObject().get("id").getAsString())) {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    /** How many custom tabs the player has (for the cap). */
    public static int customTabCount(Prefs p) {
        int n = 0;
        for (JsonElement e : arr(p.tabs(), "tabs")) {
            if (e.isJsonObject() && e.getAsJsonObject().has("id") && e.getAsJsonObject().get("id").getAsString().startsWith(Protocol.CUSTOM_TAB_PREFIX)) {
                n++;
            }
        }
        return n;
    }

    private static JsonObject obj(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray arr(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }
    private static String str(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }
}
