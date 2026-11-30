package com.pintland.log.client.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * The scrapbook asset catalog (papers, tape, stickers, stamps, frames...) from the downloaded
 * bundle, and the textures to draw them with.
 *
 * <p>Each player picks how scrapbook art looks: <b>realistic</b> (the original pictures, smoothly
 * scaled) or <b>pixel</b> (the same pictures reduced to a coarse pixel grid so they sit with the
 * rest of Minecraft). Both are made here on first use from the bundle zip, so the download only
 * carries one copy of each picture.
 */
public final class Scrap {

    public record Asset(String id, String type, String name, int w, int h, String group, List<String> tags, boolean opaque,
                        String by, String license) {

        public boolean matches(String q) {
            if (q == null || q.isBlank()) {
                return true;
            }
            String s = q.toLowerCase(Locale.ROOT).trim();
            if (name.toLowerCase(Locale.ROOT).contains(s) || type.contains(s) || id.toLowerCase(Locale.ROOT).contains(s)) {
                return true;
            }
            for (String t : tags) {
                if (t.contains(s)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Tray tabs, in order: type id, label. */
    public static final List<String[]> TRAY = List.of(
            new String[] {"fav", "Favourites"}, new String[] {"recent", "Recent"},
            new String[] {"sticker", "Stickers"}, new String[] {"stamp", "Stamps"}, new String[] {"postmark", "Postmarks"},
            new String[] {"seal", "Wax seals"}, new String[] {"label", "Labels"}, new String[] {"tape", "Tape"},
            new String[] {"note", "Notes"}, new String[] {"frame", "Frames"}, new String[] {"envelope", "Envelopes"},
            new String[] {"flower", "Flowers"}, new String[] {"print", "Prints"}, new String[] {"nautical", "Nautical"},
            new String[] {"curio", "Curios"}, new String[] {"ornament", "Flourishes"}, new String[] {"ribbon", "Twine"},
            new String[] {"stain", "Stains"}, new String[] {"silhouette", "Stamp shapes"}, new String[] {"theme", "Themes"},
            new String[] {"paper", "Papers"});

    /** Which tray tab a catalog type belongs to (themed extras share one tab, sticker sheets join Stickers). */
    public static String trayOf(String type) {
        return switch (type) {
            case "pirate", "medieval", "sailing", "tavern" -> "theme";
            case "sheet" -> "sticker";
            case "cover" -> "paper";
            default -> type;
        };
    }

    private static final Scrap INSTANCE = new Scrap();

    public static Scrap get() {
        return INSTANCE;
    }

    private String loadedFor = "";
    private Map<String, Asset> assets = Map.of();
    private ZipFile zip;
    private final Map<String, Identifier> textures = new HashMap<>();
    private final Map<String, Boolean> missing = new HashMap<>();

    private Scrap() {}

    /** (Re)read the catalog when the active bundle changed. Cheap when it did not. */
    private synchronized void refresh() {
        var bundle = LogClient.get().bundle();
        String hash = bundle.activeHash();
        if (hash.equals(loadedFor)) {
            return;
        }
        loadedFor = hash;
        textures.values().forEach(id -> Minecraft.getInstance().getTextureManager().release(id));
        textures.clear();
        missing.clear();
        assets = Map.of();
        try {
            if (zip != null) {
                zip.close();
            }
        } catch (IOException ignored) {
            // an old cache file
        }
        zip = null;
        Path p = bundle.activeZip();
        if (p == null) {
            return;
        }
        try {
            zip = new ZipFile(p.toFile());
            ZipEntry e = zip.getEntry("assets/pintland_log/scrap/catalog.json");
            if (e == null) {
                return;
            }
            JsonObject cat;
            try (InputStream in = zip.getInputStream(e)) {
                cat = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
            Map<String, Asset> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> en : cat.getAsJsonObject("assets").entrySet()) {
                JsonObject a = en.getValue().getAsJsonObject();
                List<String> tags = new ArrayList<>();
                if (a.get("tags") instanceof JsonArray ta) {
                    ta.forEach(t -> tags.add(t.getAsString().toLowerCase(Locale.ROOT)));
                }
                String id = en.getKey().toLowerCase(Locale.ROOT);
                out.put(id, new Asset(id, str(a, "type"), str(a, "name"), a.get("w").getAsInt(), a.get("h").getAsInt(), str(a, "group"),
                        tags, a.has("opaque") && a.get("opaque").getAsBoolean(), str(a, "by"), str(a, "license")));
            }
            assets = Collections.unmodifiableMap(out);
            LogClient.LOG.info("Scrapbook catalog: {} assets", out.size());
        } catch (IOException | RuntimeException ex) {
            LogClient.LOG.warn("Could not read the scrapbook catalog: {}", ex.toString());
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    public Map<String, Asset> assets() {
        refresh();
        return assets;
    }

    public Asset asset(String id) {
        return id == null ? null : assets().get(id.toLowerCase(Locale.ROOT));
    }

    public boolean ready() {
        return !assets().isEmpty();
    }

    /** "realistic" or "pixel", the player's own choice (Journal style). */
    public static boolean pixelMode() {
        return "pixel".equals(JournalStyle.current().s("art-style", "realistic"));
    }

    /** Height for an asset drawn {@code w} wide, keeping its shape. */
    public int heightFor(String id, int w) {
        Asset a = asset(id);
        return a == null || a.w() <= 0 ? w : Math.max(1, Math.round(w * a.h() / (float) a.w()));
    }

    /** The texture for an asset in the player's art style, made on first use; null if it can't be had. */
    public Identifier texture(String id) {
        return texture(id, pixelMode());
    }

    public synchronized Identifier texture(String id, boolean pixel) {
        refresh();
        if (id == null || zip == null) {
            return null;
        }
        String key = id.toLowerCase(Locale.ROOT) + (pixel ? "#px" : "");
        Identifier have = textures.get(key);
        if (have != null || missing.containsKey(key)) {
            return have;
        }
        try {
            ZipEntry e = zip.getEntry("assets/pintland_log/textures/scrap/" + id.toLowerCase(Locale.ROOT) + ".png");
            if (e == null) {
                missing.put(key, true);
                return null;
            }
            BufferedImage src;
            try (InputStream in = zip.getInputStream(e)) {
                src = ImageIO.read(in);
            }
            BufferedImage img = pixel ? pixelate(src) : src;
            NativeImage ni = new NativeImage(img.getWidth(), img.getHeight(), false);
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    ni.setPixel(x, y, img.getRGB(x, y));
                }
            }
            Identifier tid = Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID, "dynamic/scrap_" + key.replace('#', '_').replace('-', '_'));
            DynamicTexture tex = new DynamicTexture(() -> "pintland_log scrap " + key, ni) {
                {
                    // realistic art is smoothly scaled; pixel art keeps hard texels like the rest of the game
                    FilterMode f = pixel ? FilterMode.NEAREST : FilterMode.LINEAR;
                    this.sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, f, f, false);
                }
            };
            Minecraft.getInstance().getTextureManager().register(tid, tex);
            textures.put(key, tid);
            return tid;
        } catch (IOException | RuntimeException ex) {
            LogClient.LOG.warn("Could not load scrapbook art {}: {}", id, ex.toString());
            missing.put(key, true);
            return null;
        }
    }

    /**
     * Reduce a picture to a coarse pixel grid: average each cell, keep alpha hard-edged, and pull
     * the colours onto a small palette so it reads like hand-made Minecraft art.
     */
    public static BufferedImage pixelate(BufferedImage src) {
        int longest = Math.max(src.getWidth(), src.getHeight());
        int target = Math.max(16, Math.min(96, Math.round(longest / 5f)));
        float f = longest / (float) target;
        int w = Math.max(1, Math.round(src.getWidth() / f)), h = Math.max(1, Math.round(src.getHeight() / f));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int x0 = (int) (x * f), x1 = Math.max(x0 + 1, (int) ((x + 1) * f)), y0 = (int) (y * f), y1 = Math.max(y0 + 1, (int) ((y + 1) * f));
                long a = 0, r = 0, g = 0, b = 0;
                int n = 0;
                for (int yy = y0; yy < Math.min(y1, src.getHeight()); yy++) {
                    for (int xx = x0; xx < Math.min(x1, src.getWidth()); xx++) {
                        int c = src.getRGB(xx, yy);
                        int ca = c >>> 24;
                        a += ca;
                        r += ((c >> 16) & 255) * ca;
                        g += ((c >> 8) & 255) * ca;
                        b += (c & 255) * ca;
                        n++;
                    }
                }
                if (n == 0 || a / n < 110) {
                    continue; // hard edge: mostly clear cells are clear
                }
                int rr = q((int) (r / Math.max(1, a))), gg = q((int) (g / Math.max(1, a))), bb = q((int) (b / Math.max(1, a)));
                out.setRGB(x, y, 0xFF000000 | rr << 16 | gg << 8 | bb);
            }
        }
        return out;
    }

    /** 12 levels per channel: enough for shading, coarse enough to look hand-picked. */
    private static int q(int v) {
        return Math.min(255, Math.round(Math.round(v / 255f * 11) * 255 / 11f));
    }

    /** 0.4 collectible stickers were drawn by hand; pages that still carry them show the real piece that replaced each. */
    private static final Map<String, String> LEGACY = Map.ofEntries(
            Map.entry("anchor", "na-39"), Map.entry("rum-bottle", "xt-01i"), Map.entry("tankard", "xt-18"), Map.entry("compass-rose", "na-22"),
            Map.entry("ship", "na-17"), Map.entry("parrot", "xs-15"), Map.entry("treasure-map", "na-35"), Map.entry("skull", "xp-05"),
            Map.entry("cannon", "xs-09c"), Map.entry("lighthouse", "na-43"), Map.entry("barrel", "xt-04a"), Map.entry("kraken", "xm-15"),
            Map.entry("crown", "xm-06"), Map.entry("aleforge", "xm-10"), Map.entry("hoegaarden", "xm-08"), Map.entry("golden-ducket", "cu-20"));

    /** The catalog piece for a sticker reference ("pintland_log:scrap/xm-15" or an old "pintland_log:gui/stickers/kraken"), or null. */
    public String stickerAsset(String ref) {
        if (ref == null) {
            return null;
        }
        String name = ref.substring(ref.lastIndexOf('/') + 1);
        String id = ref.contains("/stickers/") ? LEGACY.get(name) : ref.contains(":scrap/") ? name : null;
        return id != null && asset(id) != null ? id : null;
    }

    // ---- drawing --------------------------------------------------------------------------------------

    /** How one placed asset looks (all optional): see the arrangement block format in docs. */
    public record Look(int opacity, Integer tint, boolean flipX, boolean flipY, boolean shadow, String mask) {
        public static final Look PLAIN = new Look(100, null, false, false, false, null);
    }

    /** Draw an asset filling (0,0)-(w,h) in the current pose. Falls back to a soft placeholder. */
    public void draw(GuiGraphics g, String id, int w, int h, Look look) {
        Identifier tex = texture(id);
        int alpha = Math.max(0, Math.min(255, Math.round(look.opacity() * 2.55f)));
        int tint = look.tint() == null ? 0xFFFFFF : look.tint() & 0xFFFFFF;
        if (tex == null) {
            g.fill(0, 0, w, h, (alpha / 3) << 24 | 0xC8B48C);
            return;
        }
        if (look.shadow()) {
            g.blit(RenderPipelines.GUI_TEXTURED, tex, 2, 2, 0, 0, w, h, w, h, (alpha * 70 / 255) << 24);
        }
        int color = alpha << 24 | tint;
        if (look.flipX() || look.flipY()) {
            g.pose().pushMatrix();
            g.pose().translate(look.flipX() ? w : 0, look.flipY() ? h : 0);
            g.pose().scale(look.flipX() ? -1 : 1, look.flipY() ? -1 : 1);
            g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0, 0, w, h, w, h, color);
            g.pose().popMatrix();
        } else {
            g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0, 0, w, h, w, h, color);
        }
    }

    /** Read a placed block's look from its arrangement JSON. */
    public static Look look(JsonObject b) {
        // (see also stickerAsset for old sticker references)
        Integer tint = null;
        if (b.has("tint")) {
            tint = JournalStyle.parseColor(b.get("tint").getAsString(), 0xFFFFFFFF);
        }
        return new Look(b.has("opacity") ? b.get("opacity").getAsInt() : 100, tint, b.has("flipX") && b.get("flipX").getAsBoolean(),
                b.has("flipY") && b.get("flipY").getAsBoolean(), b.has("shadow") && b.get("shadow").getAsBoolean(),
                b.has("mask") ? b.get("mask").getAsString() : null);
    }
}
