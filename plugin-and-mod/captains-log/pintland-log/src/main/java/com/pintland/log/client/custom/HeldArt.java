package com.pintland.log.client.custom;

import com.mojang.blaze3d.platform.NativeImage;
import com.pintland.log.common.Looks;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;

/**
 * The item in your hand, held up to the lens. Photos are taken with the HUD hidden (like F1), which
 * also hides the hand, so for a picture of a storied item in your hand its own texture (from the
 * player's resource packs, custom item models included) is drawn into the shot, big and pixel
 * sharp, tilted the way you'd hold it up. The viewfinder shows it in the same place beforehand.
 */
public final class HeldArt {
    private HeldArt() {}

    private static final Pattern MODEL = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern LAYER0 = Pattern.compile("\"layer0\"\\s*:\\s*\"([^\"]+)\"");
    private static final Map<String, int[]> CACHE = new HashMap<>();

    /** Where the item sits in a frame of w*h: centre x, centre y, size, tilt in degrees. */
    public static float[] placement(int w, int h) {
        float size = Math.min(w, h) * 0.48f;
        return new float[] {w * 0.68f, h - size * 0.42f, size, -18f};
    }

    /** The item's flat texture as {w, h, argb...}, or null if it can't be found. */
    public static int[] sprite(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        String key = itemId + "|" + model;
        if (CACHE.containsKey(key)) {
            return CACHE.get(key);
        }
        int[] found = null;
        for (Identifier tex : candidates(model != null ? model : itemId, itemId)) {
            found = load(tex);
            if (found != null) {
                break;
            }
        }
        CACHE.put(key, found);
        return found;
    }

    /** Texture paths to try: what the item's model really uses, then the usual item and block textures. */
    private static List<Identifier> candidates(Identifier model, Identifier itemId) {
        List<Identifier> out = new ArrayList<>();
        String def = read(Identifier.fromNamespaceAndPath(model.getNamespace(), "items/" + model.getPath() + ".json"));
        String modelRef = null;
        if (def != null) {
            Matcher m = MODEL.matcher(def);
            if (m.find()) {
                modelRef = m.group(1);
            }
        }
        if (modelRef != null) {
            Identifier mid = Identifier.parse(modelRef);
            String json = read(Identifier.fromNamespaceAndPath(mid.getNamespace(), "models/" + mid.getPath() + ".json"));
            if (json != null) {
                Matcher m = LAYER0.matcher(json);
                if (m.find()) {
                    Identifier t = Identifier.parse(m.group(1));
                    out.add(Identifier.fromNamespaceAndPath(t.getNamespace(), "textures/" + t.getPath() + ".png"));
                }
            }
        }
        out.add(Identifier.fromNamespaceAndPath(model.getNamespace(), "textures/item/" + model.getPath() + ".png"));
        out.add(Identifier.fromNamespaceAndPath(itemId.getNamespace(), "textures/item/" + itemId.getPath() + ".png"));
        out.add(Identifier.fromNamespaceAndPath(itemId.getNamespace(), "textures/block/" + itemId.getPath() + ".png"));
        return out;
    }

    private static String read(Identifier id) {
        try {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(id);
            if (r.isEmpty()) {
                return null;
            }
            try (InputStream in = r.get().open()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static int[] load(Identifier tex) {
        try {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(tex);
            if (r.isEmpty()) {
                return null;
            }
            try (InputStream in = r.get().open(); NativeImage img = NativeImage.read(in)) {
                int w = img.getWidth(), h = Math.min(img.getHeight(), w); // animated strips: the first frame
                int[] out = new int[2 + w * h];
                out[0] = w;
                out[1] = h;
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        out[2 + y * w + x] = img.getPixel(x, y);
                    }
                }
                return out;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Draw the held item into a captured frame (ARGB, w*h), with a soft shadow under it. */
    public static boolean composite(int[] px, int w, int h, ItemStack stack) {
        int[] sp = sprite(stack);
        if (sp == null) {
            return false;
        }
        int sw = sp[0], sh = sp[1];
        float[] pl = placement(w, h);
        float cx = pl[0], cy = pl[1], size = pl[2];
        double a = Math.toRadians(pl[3]);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        float scale = size / Math.max(sw, sh);
        int reach = (int) Math.ceil(size * 0.75f) + 2;
        float shx = size * 0.05f, shy = size * 0.06f;
        for (int pass = 0; pass < 2; pass++) { // shadow first, then the item
            float ox = pass == 0 ? shx : 0, oy = pass == 0 ? shy : 0;
            for (int y = (int) (cy - reach); y <= cy + reach; y++) {
                if (y < 0 || y >= h) {
                    continue;
                }
                for (int x = (int) (cx - reach); x <= cx + reach; x++) {
                    if (x < 0 || x >= w) {
                        continue;
                    }
                    float dx = x - cx - ox, dy = y - cy - oy;
                    float u = (dx * cos + dy * sin) / scale + sw / 2f, v = (-dx * sin + dy * cos) / scale + sh / 2f;
                    int iu = (int) Math.floor(u), iv = (int) Math.floor(v);
                    if (iu < 0 || iv < 0 || iu >= sw || iv >= sh) {
                        continue;
                    }
                    int c = sp[2 + iv * sw + iu];
                    int alpha = c >>> 24;
                    if (alpha < 8) {
                        continue;
                    }
                    int i = y * w + x;
                    if (pass == 0) {
                        px[i] = Looks.mix(px[i], 0xFF000000, 0.35f * alpha / 255f);
                    } else {
                        px[i] = Looks.over(px[i] | 0xFF000000, c) | 0xFF000000;
                    }
                }
            }
        }
        return true;
    }
}
