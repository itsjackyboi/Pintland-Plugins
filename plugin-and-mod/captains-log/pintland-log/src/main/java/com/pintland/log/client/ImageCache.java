package com.pintland.log.client;

import com.pintland.log.common.Chunks;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.ProtocolException;
import com.pintland.log.common.Sketch;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Pictures in the book: sketches and charts fetched from the server once per revision, and
 * player-made cosmetics. Turned into GPU textures on the render thread. Also receives export
 * zips (a blob with a file name) and saves them to .minecraft/pintland-log/exports/.
 */
public final class ImageCache {

    private static final ImageCache INSTANCE = new ImageCache();

    public static ImageCache get() {
        return INSTANCE;
    }

    private record Pending(Messages.BlobMeta meta, Chunks.Assembler assembler) {}

    private final Map<String, Identifier> textures = new HashMap<>();   // "itemId@rev" or "cosmetic:id"
    private final Set<String> requested = new HashSet<>();
    private final Map<String, Pending> pending = new HashMap<>();        // by sha1
    private final Map<String, byte[]> sketchBytes = new HashMap<>();     // itemId -> latest sketch body (for editing)

    /** The texture for an item revision, or null while it is being fetched. */
    public Identifier texture(String itemId, int rev) {
        String key = itemId + "@" + rev;
        Identifier id = textures.get(key);
        if (id == null && requested.add(key)) {
            LogClient.get().send(com.pintland.log.common.Envelope.json(Protocol.BLOB_REQUEST, new Messages.BlobRequest(itemId, rev)));
        }
        return id;
    }

    /** A player-made cosmetic's texture, or null while it is being fetched. */
    public Identifier cosmetic(String cosmeticId) {
        String key = "cosmetic:" + cosmeticId;
        Identifier id = textures.get(key);
        if (id == null && requested.add(key)) {
            LogClient.get().send(com.pintland.log.common.Envelope.json(Protocol.COSMETIC_ACTION,
                    new Messages.CosmeticAction("image", cosmeticId, null, null, null, null)));
        }
        return id;
    }

    /** The decoded sketch for an item, once fetched (for opening it in the canvas). */
    public Sketch sketch(String itemId) {
        byte[] b = sketchBytes.get(itemId);
        try {
            return b == null ? null : Sketch.decode(b);
        } catch (ProtocolException e) {
            return null;
        }
    }

    public void onMeta(Messages.BlobMeta meta) {
        pending.put(meta.sha1(), new Pending(meta, new Chunks.Assembler(meta.sha1(), meta.total())));
    }

    public void onChunk(Chunks.Chunk chunk) throws ProtocolException {
        Pending p = pending.get(chunk.sha1());
        if (p == null || !p.assembler().add(chunk)) {
            return;
        }
        pending.remove(chunk.sha1());
        byte[] bytes = p.assembler().result();
        Messages.BlobMeta m = p.meta();
        if (m.itemId() == null && m.name() != null) {
            saveExport(m.name(), bytes);
            return;
        }
        if (Sketch.FORMAT.equals(m.format()) || Sketch.FORMAT2.equals(m.format())) {
            sketchBytes.put(m.itemId(), bytes);
        }
        Minecraft.getInstance().execute(() -> register(m.itemId() + "@" + m.rev(), m.format(), bytes));
        if (m.rev() > 0) {
            // also answer requests for "the newest" of this item
            Minecraft.getInstance().execute(() -> register(m.itemId() + "@0", m.format(), bytes));
        }
    }

    public void onCosmetic(Messages.Cosmetic c) {
        if (c.png() == null) {
            return;
        }
        byte[] png = Base64.getDecoder().decode(c.png());
        Minecraft.getInstance().execute(() -> register("cosmetic:" + c.id(), "png", png));
    }

    private void register(String key, String format, byte[] bytes) {
        try {
            NativeImage img;
            if (Sketch.FORMAT.equals(format) || Sketch.FORMAT2.equals(format)) {
                Sketch sk = Sketch.decode(bytes);
                int[] px = sk.raster();
                img = new NativeImage(sk.w, sk.h, true);
                for (int i = 0; i < px.length; i++) {
                    img.setPixel(i % sk.w, i / sk.w, px[i]);
                }
            } else {
                img = NativeImage.read(bytes);
            }
            Identifier id = Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID,
                    "dynamic/" + Integer.toHexString(key.hashCode()) + "_" + textures.size());
            Identifier old = textures.put(key, id);
            if (old != null) {
                Minecraft.getInstance().getTextureManager().release(old);
            }
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "pintland_log " + key, img));
        } catch (IOException | ProtocolException | RuntimeException e) {
            LogClient.LOG.warn("Could not show picture {}: {}", key, e.toString());
        }
    }

    /** A texture made on this computer (pressed flowers, previews). Replaces any older one. */
    public Identifier local(String key, NativeImage img) {
        Identifier id = Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID,
                "dynamic/local_" + Integer.toHexString(key.hashCode()) + "_" + textures.size());
        Identifier old = textures.put("local:" + key, id);
        if (old != null) {
            Minecraft.getInstance().getTextureManager().release(old);
        }
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "pintland_log " + key, img));
        return id;
    }

    /**
     * A photo cropped (zoom 100-300 %, pan -50..50 % of the spare room) and cut to a mask: circle,
     * oval, arch, stamp (perforated edge) or torn. Made once per setting from the picture's
     * pixels; the original is untouched. Returns the original if its pixels can't be read yet.
     */
    public Identifier masked(Identifier src, String key, String mask, int zoom, int panX, int panY) {
        String k = "mask:" + key + ":" + mask + ":" + zoom + ":" + panX + ":" + panY;
        Identifier have = textures.get("local:" + k);
        if (have != null) {
            return have;
        }
        if (!(Minecraft.getInstance().getTextureManager().getTexture(src) instanceof DynamicTexture dt) || dt.getPixels() == null) {
            return src;
        }
        NativeImage in = dt.getPixels();
        int w = in.getWidth(), h = in.getHeight();
        NativeImage out = new NativeImage(w, h, true);
        float z = Math.max(1f, zoom / 100f);
        float cw = w / z, ch = h / z;
        float ox = (w - cw) * (0.5f + panX / 100f), oy = (h - ch) * (0.5f + panY / 100f);
        java.util.Random r = new java.util.Random(key.hashCode());
        int[] torn = new int[Math.max(w, h) + 1];
        int t = 0;
        for (int i = 0; i < torn.length; i++) {
            t = Math.max(0, Math.min(6, t + r.nextInt(3) - 1));
            torn[i] = t + 1;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sx = Math.min(w - 1, Math.max(0, (int) (ox + x / z))), sy = Math.min(h - 1, Math.max(0, (int) (oy + y / z)));
                int c = in.getPixel(sx, sy);
                if (!inside(mask, x, y, w, h, torn)) {
                    c = 0;
                }
                out.setPixel(x, y, c);
            }
        }
        return local(k, out);
    }

    private static boolean inside(String mask, int x, int y, int w, int h, int[] torn) {
        if (mask == null) {
            return true;
        }
        double nx = (x + 0.5) / w * 2 - 1, ny = (y + 0.5) / h * 2 - 1;
        return switch (mask) {
            case "circle" -> {
                double s = Math.min(w, h) / 2.0, dx = x + 0.5 - w / 2.0, dy = y + 0.5 - h / 2.0;
                yield dx * dx + dy * dy <= s * s;
            }
            case "oval" -> nx * nx + ny * ny <= 1;
            case "arch" -> ny > 0 || nx * nx + (ny + 0.0) * (ny + 0.0) * 1.0 <= 1 && ny <= 0 && (nx * nx + ny * ny) <= 1;
            case "stamp" -> {
                int step = Math.max(6, Math.min(w, h) / 12), rr = step / 3;
                boolean edge = x < rr || y < rr || x >= w - rr || y >= h - rr;
                if (!edge) {
                    yield true;
                }
                int px = x < rr || x >= w - rr ? y : x;
                yield (px % step) < step - rr * 1.6;
            }
            case "torn" -> y >= torn[x % torn.length] && y < h - torn[(x * 7 + 3) % torn.length]
                    && x >= torn[y % torn.length] && x < w - torn[(y * 5 + 1) % torn.length];
            default -> true;
        };
    }

    public Identifier localIfPresent(String key) {
        return textures.get("local:" + key);
    }

    /** When this picture was first drawn on this computer (instant photos develop from then). */
    private final Map<String, Long> firstSeen = new HashMap<>();

    public long firstSeen(String itemId) {
        return firstSeen.computeIfAbsent(itemId, k -> System.currentTimeMillis());
    }

    /** Forget an item's pictures so the next draw fetches the new revision. */
    public void invalidate(String itemId) {
        textures.keySet().removeIf(k -> k.startsWith(itemId + "@"));
        requested.removeIf(k -> k.startsWith(itemId + "@"));
    }

    private void saveExport(String name, byte[] zip) {
        try {
            Path dir = FabricLoader.getInstance().getGameDir().resolve("pintland-log").resolve("exports");
            Files.createDirectories(dir);
            Path file = dir.resolve(name.replaceAll("[\\\\/:*?\"<>|]", "_"));
            Files.write(file, zip);
            LogClient.get().showNotice("Saved your log to .minecraft/pintland-log/exports/" + file.getFileName());
        } catch (IOException e) {
            LogClient.get().showNotice("Could not save the export: " + e.getMessage());
        }
    }
}
