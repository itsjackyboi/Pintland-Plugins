package com.pintland.titles.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.pintland.titles.common.Chunks;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Card images, kept by SHA-1 so each one downloads once ever. On disk in
 * {@code .minecraft/pintland_titles/cache/}, and as textures while connected.
 *
 * <p>Images are only ever created from bytes whose hash matches their name, so a damaged download
 * or file is simply fetched again.
 */
final class ImageCache {

    private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");
    private static final Duration KEEP = Duration.ofDays(30);
    static final int EMBER = 0xFF8A3A, AETHER = 0xE6D2FF;
    private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    /** A loaded image: its texture id, size and pixels (kept for making effect variants). */
    record Tex(Identifier id, int w, int h) {}

    private final Path folder = FabricLoader.getInstance().getGameDir().resolve("pintland_titles").resolve("cache");
    private final Map<String, Tex> loaded = new HashMap<>();
    private final Set<Identifier> registered = new HashSet<>();

    ImageCache() {
        prune();
    }

    boolean has(String sha1) {
        return loaded.containsKey(sha1);
    }

    Tex get(String sha1) {
        return loaded.get(sha1);
    }

    /** Loads an image from the disk cache if it is there. Returns true when it is now ready. */
    boolean loadFromDisk(String sha1) {
        if (loaded.containsKey(sha1)) return true;
        if (!SHA1.matcher(sha1).matches()) return false;
        Path f = folder.resolve(sha1 + ".png");
        if (!Files.isRegularFile(f)) return false;
        try {
            byte[] bytes = Files.readAllBytes(f);
            if (!Chunks.sha1Hex(bytes).equals(sha1)) {
                Files.deleteIfExists(f); // damaged: fetch it again
                return false;
            }
            Files.setLastModifiedTime(f, FileTime.from(Instant.now()));
            return register(sha1, bytes);
        } catch (IOException e) {
            TitlesClient.LOG.warn("Could not read cached card image {}", sha1, e);
            return false;
        }
    }

    /** Stores a freshly downloaded image (already checked against its hash by the assembler). */
    boolean store(String sha1, byte[] png) {
        try {
            Files.createDirectories(folder);
            Files.write(folder.resolve(sha1 + ".png"), png);
        } catch (IOException e) {
            TitlesClient.LOG.warn("Could not cache card image {} (it still shows this session)", sha1, e);
        }
        return register(sha1, png);
    }

    private boolean register(String sha1, byte[] png) {
        try {
            NativeImage img = NativeImage.read(png);
            Identifier id = Identifier.fromNamespaceAndPath(TitlesClient.MOD_ID, "card/" + sha1);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "pintland_titles card " + sha1, img));
            registered.add(id);
            loaded.put(sha1, new Tex(id, img.getWidth(), img.getHeight()));
            return true;
        } catch (IOException | RuntimeException e) {
            TitlesClient.LOG.warn("Card image {} is not a readable PNG", sha1, e);
            return false;
        }
    }

    /**
     * A copy of an image with only some 2x2 cells kept, in the editor's Bayer order (the spray
     * entrance). The pattern is anchored to the card canvas so every layer dissolves in step.
     */
    Tex dissolved(String sha1, int canvasX, int canvasY, int level) {
        return variant(sha1, "d" + level + "_" + Math.floorMod(canvasX, 8) + "_" + Math.floorMod(canvasY, 8), (x, y, argb) -> {
            int cx = Math.floorMod(canvasX + x, 8) / 2, cy = Math.floorMod(canvasY + y, 8) / 2;
            return BAYER[cx + cy * 4] < level ? argb : 0;
        });
    }

    /** A copy painted one colour: hot embers for the carve entrance, pale violet for the shimmer. */
    Tex glow(String sha1, int rgb) {
        return variant(sha1, "glow" + Integer.toHexString(rgb), (x, y, argb) -> (argb & 0xFF000000) | rgb);
    }

    private interface PixelMap {
        int apply(int x, int y, int argb);
    }

    private Tex variant(String sha1, String tag, PixelMap map) {
        String key = sha1 + "/" + tag;
        Tex done = loaded.get(key);
        if (done != null) return done;
        Tex base = loaded.get(sha1);
        if (base == null) return null;
        DynamicTexture src = (DynamicTexture) Minecraft.getInstance().getTextureManager().getTexture(base.id());
        NativeImage from = src.getPixels();
        if (from == null) return null;
        NativeImage out = new NativeImage(base.w(), base.h(), true);
        for (int y = 0; y < base.h(); y++) {
            for (int x = 0; x < base.w(); x++) {
                out.setPixel(x, y, map.apply(x, y, from.getPixel(x, y)));
            }
        }
        Identifier id = Identifier.fromNamespaceAndPath(TitlesClient.MOD_ID, "card/" + sha1 + "/" + tag);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "pintland_titles " + key, out));
        registered.add(id);
        Tex t = new Tex(id, base.w(), base.h());
        loaded.put(key, t);
        return t;
    }

    /** Frees every texture (on disconnect). The disk cache stays. */
    void releaseAll() {
        for (Identifier id : registered) {
            Minecraft.getInstance().getTextureManager().release(id);
        }
        registered.clear();
        loaded.clear();
    }

    /** Deletes cached images unused for a month (old dates and rumors pile up otherwise). */
    private void prune() {
        if (!Files.isDirectory(folder)) return;
        Instant cutoff = Instant.now().minus(KEEP);
        try (Stream<Path> s = Files.list(folder)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                if (n.endsWith(".png") && SHA1.matcher(n.substring(0, n.length() - 4)).matches()
                        && Files.getLastModifiedTime(p).toInstant().isBefore(cutoff)) {
                    Files.deleteIfExists(p);
                }
            }
        } catch (IOException e) {
            TitlesClient.LOG.debug("Could not tidy the card cache", e);
        }
    }
}
