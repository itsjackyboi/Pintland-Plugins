package com.pintland.log.client.custom;

import com.mojang.blaze3d.platform.NativeImage;
import com.pintland.log.client.ImageCache;
import java.io.InputStream;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * Pressed flowers drawn from the item's own texture, read from the player's game resources (so
 * nothing of Mojang's is shipped). The 16x16 sprite is flattened into a specimen: half drained of
 * colour, warmed toward sepia, a touch translucent, darker at its edges where the sap dried,
 * squashed a little wider as if pressed, with a soft shadow. 24x20 pixels, drawn at 2 to 4x.
 */
public final class PressedArt {
    private PressedArt() {}

    /** Grey textures the game tints by biome: leaves, grass, ferns, vines, lily pads. */
    private static final Set<String> FOLIAGE = Set.of("short_grass", "tall_grass", "fern", "large_fern", "vine", "lily_pad",
            "oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "sugar_cane");
    private static final int W = 24, H = 20;

    /** The texture for this item, made once per game. Null if the game has no texture for it. */
    public static Identifier texture(String itemId) {
        Identifier cached = ImageCache.get().localIfPresent("pressed:" + itemId);
        if (cached != null) {
            return cached;
        }
        NativeImage src = read(itemId);
        if (src == null) {
            return null;
        }
        String path = Identifier.parse(itemId).getPath();
        int tint = path.equals("lily_pad") ? 0xFF208030 : path.equals("birch_leaves") ? 0xFF80A755
                : path.equals("spruce_leaves") ? 0xFF619961 : FOLIAGE.contains(path) || path.endsWith("_leaves") && !path.startsWith("cherry")
                && !path.startsWith("azalea") && !path.startsWith("flowering") && !path.startsWith("pale") ? 0xFF48B518 : 0;
        NativeImage out = new NativeImage(W, H, true);
        int sw = src.getWidth(), sh = Math.min(src.getHeight(), sw); // first frame of animated textures
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                // squash: 16 wide becomes 22 wide, 16 tall becomes 16 tall, offset for the shadow
                int sx = (x - 1) * sw / 22, sy = (y - 2) * sh / 16;
                int c = sx >= 0 && sy >= 0 && sx < sw && sy < sh ? src.getPixel(sx, sy) : 0;
                if ((c >>> 24) < 40) {
                    // shadow from the specimen one pixel up-left
                    int qx = (x - 2) * sw / 22, qy = (y - 3) * sh / 16;
                    int q = qx >= 0 && qy >= 0 && qx < sw && qy < sh ? src.getPixel(qx, qy) : 0;
                    out.setPixel(x, y, (q >>> 24) >= 40 ? 0x30402010 : 0);
                    continue;
                }
                if (tint != 0) {
                    c = multiply(c, tint);
                }
                out.setPixel(x, y, press(c, edge(src, sx, sy, sw, sh)));
            }
        }
        src.close();
        return ImageCache.get().local("pressed:" + itemId, out);
    }

    private static NativeImage read(String itemId) {
        Identifier id = Identifier.parse(itemId);
        for (String folder : new String[] {"item", "block"}) {
            Identifier file = Identifier.fromNamespaceAndPath(id.getNamespace(), "textures/" + folder + "/" + id.getPath() + ".png");
            Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(file);
            if (res.isPresent()) {
                try (InputStream in = res.get().open()) {
                    return NativeImage.read(in);
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static boolean edge(NativeImage img, int x, int y, int w, int h) {
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = x + d[0], ny = y + d[1];
            if (nx < 0 || ny < 0 || nx >= w || ny >= h || (img.getPixel(nx, ny) >>> 24) < 40) {
                return true;
            }
        }
        return false;
    }

    /** NativeImage pixels are ABGR on some versions; we only mix channels symmetrically, so order doesn't matter except for the sepia push. */
    static int press(int argb, boolean edge) {
        int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        int l = (r * 299 + g * 587 + b * 114) / 1000;
        r = (r + l) / 2 + 14;
        g = (g + l) / 2 + 6;
        b = (b + l) / 2 - 8;
        if (edge) {
            r = r * 3 / 4;
            g = g * 3 / 4;
            b = b * 3 / 4;
        }
        return (0xD8 << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int multiply(int a, int b) {
        int r = ((a >> 16) & 255) * ((b >> 16) & 255) / 255, g = ((a >> 8) & 255) * ((b >> 8) & 255) / 255, bl = (a & 255) * (b & 255) / 255;
        return (a & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
