package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;

/**
 * Reads values out of the server's layout JSON with a default for everything, so a missing or
 * mistyped key never breaks the book; it just falls back.
 */
final class Cfg {
    private Cfg() {}

    static JsonElement at(JsonObject root, String path) {
        JsonElement cur = root;
        for (String part : path.split("\\.")) {
            if (cur == null || !cur.isJsonObject()) {
                return null;
            }
            cur = cur.getAsJsonObject().get(part);
        }
        return cur;
    }

    static int i(JsonObject root, String path, int def) {
        JsonElement e = at(root, path);
        try {
            return e != null && e.isJsonPrimitive() ? (int) Math.round(e.getAsDouble()) : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    static String s(JsonObject root, String path, String def) {
        JsonElement e = at(root, path);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }

    static boolean b(JsonObject root, String path, boolean def) {
        JsonElement e = at(root, path);
        return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : def;
    }

    static JsonObject obj(JsonObject root, String path) {
        JsonElement e = at(root, path);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    static JsonArray arr(JsonObject root, String path) {
        JsonElement e = at(root, path);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    /** "#3A2414" to opaque ARGB. Minecraft skips text drawn with alpha 0, so alpha is always set. */
    static int color(JsonObject root, String path, int def) {
        String v = s(root, path, null);
        if (v == null) {
            return def;
        }
        try {
            return 0xFF000000 | Integer.parseInt(v.replace("#", ""), 16);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** "pintland_log:gui/spread" to the texture file id "pintland_log:textures/gui/spread.png". */
    static Identifier texture(String id) {
        Identifier base = Identifier.parse(id);
        return Identifier.fromNamespaceAndPath(base.getNamespace(), "textures/" + base.getPath() + ".png");
    }
}
