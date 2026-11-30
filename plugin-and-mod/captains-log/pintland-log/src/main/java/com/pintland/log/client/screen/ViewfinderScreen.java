package com.pintland.log.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pintland.log.client.Keys;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import com.pintland.log.client.custom.Sounds;
import com.pintland.log.common.PhotoStyle;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * The viewfinder: a camera mode over the live world (the player keeps walking and looking). Frame
 * lines show the shot; brackets snap around the ONE subject the camera has picked (the creature,
 * NPC or lore item nearest the centre and the camera, else the plant or tree under the centre),
 * with its name, so the player sees what the photo will be "of". Every key is rebindable.
 */
public final class ViewfinderScreen {
    private ViewfinderScreen() {}

    private static final int[] ZOOMS = {0, 60, 45, 30};
    private static boolean installed, active, grid = true, quick, flashOn;
    private static int shape, zoom, captureTicks = -1, savedFov, scanTick;
    private static String tab = "photos";
    private static Consumer<Shot> sketchTarget;
    private static final Set<KeyMapping> held = new HashSet<>();
    private static Subject current, pendingSubject;
    private static net.minecraft.world.item.ItemStack pendingHeld;
    private static float[] pendingFrame;

    /** A finished capture: the cropped pixels and what they're of. */
    public record Shot(int[] argb, int w, int h, JsonObject facts, String shape) {}

    /** What the camera is pointed at, and where it sits on screen (GUI pixels, or null). */
    record Subject(JsonObject json, String label, AABB box, String npcName) {}

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID, "viewfinder"), (g, tick) -> render(g));
        ClientTickEvents.END_CLIENT_TICK.register(ViewfinderScreen::tick);
    }

    public static void open(String forTab) {
        install();
        tab = forTab == null || "search".equals(forTab) || "trash".equals(forTab) ? "photos" : forTab;
        sketchTarget = null;
        quick = false;
        start();
    }

    /**
     * Quick snap: the viewfinder opens, the shoot key takes the picture and it goes straight to
     * the Gallery as an instant photo, with a small "Saved to Gallery" pop-up. No screens.
     */
    public static void openQuick() {
        install();
        tab = "photos";
        sketchTarget = null;
        quick = true;
        start();
    }

    public static void openForSketch(Consumer<Shot> target) {
        install();
        sketchTarget = target;
        quick = false;
        start();
    }

    private static void start() {
        Minecraft mc = Minecraft.getInstance();
        active = true;
        zoom = 0;
        savedFov = mc.options.fov().get();
        held.clear();
        held.add(Keys.shoot); // ignore the key that opened it until released
        current = null;
        mc.setScreen(null);
    }

    /** Flash on or off (development autopilot; players use the flash key). */
    public static void setFlash(boolean on) {
        flashOn = on;
    }

    /** Take the shot now (development autopilot). */
    public static void shootNow() {
        if (active) {
            shutter(Minecraft.getInstance());
        }
    }

    public static boolean active() {
        return active;
    }

    private static void stop() {
        active = false;
        Minecraft.getInstance().options.fov().set(savedFov);
    }

    private static boolean pressed(KeyMapping m) {
        if (Keys.down(m)) {
            return held.add(m);
        }
        held.remove(m);
        return false;
    }

    private static void tick(Minecraft mc) {
        if (captureTicks >= 0) {
            if (--captureTicks == 0) {
                capture(mc);
            }
            return;
        }
        if (!active) {
            return;
        }
        if (mc.screen != null || mc.player == null) {
            stop();
            return;
        }
        if (pressed(Keys.putAway) || com.mojang.blaze3d.platform.InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_ESCAPE)) {
            stop();
            return;
        }
        if (pressed(Keys.zoomIn) && zoom < ZOOMS.length - 1) {
            zoom++;
            mc.options.fov().set(ZOOMS[zoom]);
        }
        if (pressed(Keys.zoomOut) && zoom > 0) {
            zoom--;
            mc.options.fov().set(zoom == 0 ? savedFov : ZOOMS[zoom]);
        }
        if (pressed(Keys.shapeNext)) {
            shape = (shape + 1) % PhotoStyle.SHAPES.length;
        }
        if (pressed(Keys.shapePrev)) {
            shape = (shape + PhotoStyle.SHAPES.length - 1) % PhotoStyle.SHAPES.length;
        }
        if (pressed(Keys.grid)) {
            grid = !grid;
        }
        if (pressed(Keys.flash)) {
            flashOn = !flashOn;
        }
        if (++scanTick % 4 == 0) {
            int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
            current = subject(mc, frameFrac(sw, sh));
        }
        boolean shoot = pressed(Keys.shoot);
        while (PintlandLogClient.cameraKey != null && PintlandLogClient.cameraKey.consumeClick()) {
            shoot = true;
        }
        if (shoot) {
            shutter(mc);
        }
    }

    private static int[] frame(int sw, int sh) {
        double ar = PhotoStyle.aspect(PhotoStyle.SHAPES[shape]);
        int fh = (int) (sh * 0.72), fw = (int) (fh * ar);
        if (fw > sw * 0.86) {
            fw = (int) (sw * 0.86);
            fh = (int) (fw / ar);
        }
        int x0 = (sw - fw) / 2, y0 = (sh - fh) / 2;
        return new int[] {x0, y0, x0 + fw, y0 + fh};
    }

    private static float[] frameFrac(int sw, int sh) {
        int[] f = frame(sw, sh);
        return new float[] {f[0] / (float) sw, f[1] / (float) sh, f[2] / (float) sw, f[3] / (float) sh};
    }

    private static void render(GuiGraphics g) {
        if (!active || captureTicks >= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int sw = g.guiWidth(), sh = g.guiHeight();
        int[] f = frame(sw, sh);
        int dim = 0x90000000;
        g.fill(0, 0, sw, f[1], dim);
        g.fill(0, f[3], sw, sh, dim);
        g.fill(0, f[1], f[0], f[3], dim);
        g.fill(f[2], f[1], sw, f[3], dim);
        corners(g, f[0], f[1], f[2], f[3], 12, 0xE0F4F1EA);
        if (grid) {
            for (int i = 1; i < 3; i++) {
                int x = f[0] + (f[2] - f[0]) * i / 3, y = f[1] + (f[3] - f[1]) * i / 3;
                g.fill(x, f[1], x + 1, f[3], 0x40FFFFFF);
                g.fill(f[0], y, f[2], y + 1, 0x40FFFFFF);
            }
        }
        if (heldArtifact(current) && mc.player != null) { // shown where it will be in the picture
            float[] pl = com.pintland.log.client.custom.HeldArt.placement(f[2] - f[0], f[3] - f[1]);
            float sc = pl[2] / 16f;
            g.pose().pushMatrix();
            g.pose().translate(f[0] + pl[0], f[1] + pl[1]);
            g.pose().rotate((float) Math.toRadians(pl[3]));
            g.pose().scale(sc, sc);
            g.renderItem(mc.player.getMainHandItem(), -8, -8);
            g.pose().popMatrix();
        }
        // the scanning indicator: brackets around the subject, pulsing gently, with its name
        if (current != null) {
            int[] r = current.box() == null ? null : project(mc, current.box(), sw, sh);
            int pulse = (int) (Math.sin(System.currentTimeMillis() / 180.0) * 2);
            int c = 0xF0FFE080;
            if (r != null) {
                corners(g, r[0] - pulse, r[1] - pulse, r[2] + pulse, r[3] + pulse, 6, c);
                g.drawCenteredString(mc.font, current.label(), (r[0] + r[2]) / 2, Math.max(f[1] + 2, r[1] - 12), c);
            } else {
                g.drawCenteredString(mc.font, current.label(), sw / 2, f[3] - 14, c);
            }
        } else {
            g.drawCenteredString(mc.font, "scanning...", sw / 2, f[3] - 14, 0x90FFFFFF);
        }
        String what = sketchTarget != null ? "Sketch from life" : quick ? "Quick snap (to the Gallery)" : "Camera";
        what += flashOn ? "  |  flash ON" : "";
        g.drawCenteredString(mc.font, what + "  |  " + PhotoStyle.SHAPES[shape] + "  |  zoom " + (zoom == 0 ? "1x" : ZOOMS[zoom] + " fov"), sw / 2, f[1] - 12, 0xFFF4F1EA);
        g.drawCenteredString(mc.font, Keys.name(Keys.shoot) + ": shoot   " + Keys.name(Keys.zoomIn) + "/" + Keys.name(Keys.zoomOut) + ": zoom   "
                + Keys.name(Keys.shapePrev) + "/" + Keys.name(Keys.shapeNext) + ": shape   " + Keys.name(Keys.grid) + ": grid   "
                + Keys.name(Keys.flash) + ": flash   "
                + Keys.name(Keys.putAway) + ": put away", sw / 2, f[3] + 4, 0xFFE0C890);
    }

    private static void corners(GuiGraphics g, int x0, int y0, int x1, int y1, int len, int c) {
        g.fill(x0, y0, x0 + len, y0 + 1, c);
        g.fill(x0, y0, x0 + 1, y0 + len, c);
        g.fill(x1 - len, y0, x1, y0 + 1, c);
        g.fill(x1 - 1, y0, x1, y0 + len, c);
        g.fill(x0, y1 - 1, x0 + len, y1, c);
        g.fill(x0, y1 - len, x0 + 1, y1, c);
        g.fill(x1 - len, y1 - 1, x1, y1, c);
        g.fill(x1 - 1, y1 - len, x1, y1, c);
    }

    // ---- what the camera sees ----------------------------------------------------------------

    private record View(Vec3 eye, Vec3 fwd, Vec3 up, Vec3 right, double tanH, double tanV) {}

    private static View view(Minecraft mc) {
        Player me = mc.player;
        double vfov = Math.toRadians(mc.options.fov().get());
        double aspect = mc.getWindow().getWidth() / (double) Math.max(1, mc.getWindow().getHeight());
        double tanV = Math.tan(vfov / 2);
        Vec3 fwd = Vec3.directionFromRotation(me.getXRot(), me.getYRot()), up = Vec3.directionFromRotation(me.getXRot() - 90, me.getYRot());
        return new View(me.getEyePosition(), fwd, up, fwd.cross(up).normalize(), tanV * aspect, tanV);
    }

    /** Normalized screen position (-1..1) of a world point, or null if behind the camera. */
    private static double[] toScreen(View v, Vec3 p) {
        Vec3 to = p.subtract(v.eye());
        double z = to.dot(v.fwd());
        if (z <= 0.3) {
            return null;
        }
        return new double[] {to.dot(v.right()) / (z * v.tanH()), to.dot(v.up()) / (z * v.tanV()), z};
    }

    /** A box's outline on screen, in GUI pixels. */
    private static int[] project(Minecraft mc, AABB b, int sw, int sh) {
        View v = view(mc);
        double minX = 9, minY = 9, maxX = -9, maxY = -9;
        for (int i = 0; i < 8; i++) {
            Vec3 c = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
            double[] s = toScreen(v, c);
            if (s == null) {
                return null;
            }
            minX = Math.min(minX, s[0]);
            maxX = Math.max(maxX, s[0]);
            minY = Math.min(minY, s[1]);
            maxY = Math.max(maxY, s[1]);
        }
        return new int[] {(int) ((minX + 1) / 2 * sw), (int) ((1 - maxY) / 2 * sh), (int) ((maxX + 1) / 2 * sw), (int) ((1 - minY) / 2 * sh)};
    }

    private static boolean hasLore(ItemStack s) {
        var lore = s == null || s.isEmpty() ? null : s.get(DataComponents.LORE);
        return lore != null && !lore.lines().isEmpty();
    }

    /**
     * The one subject: among creatures, NPCs and lore items inside the frame with line of sight,
     * the one closest to the centre (weighted by distance, so the near one wins over the far one).
     * With none, a held lore item; else the plant or tree under the centre of the frame.
     */
    static Subject subject(Minecraft mc, float[] fr) {
        Player me = mc.player;
        if (me == null || mc.level == null) {
            return null;
        }
        View v = view(mc);
        double fx0 = fr[0] * 2 - 1, fx1 = fr[2] * 2 - 1, fy0 = 1 - fr[3] * 2, fy1 = 1 - fr[1] * 2;
        double cx = (fx0 + fx1) / 2, cy = (fy0 + fy1) / 2, halfW = (fx1 - fx0) / 2, halfH = (fy1 - fy0) / 2;
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        boolean holdingLore = hasLore(me.getMainHandItem());
        for (Entity e : mc.level.entitiesForRendering()) {
            boolean candidate = e instanceof Mob || e instanceof Player || e instanceof ItemEntity ie && hasLore(ie.getItem())
                    || e instanceof ItemFrame frame && hasLore(frame.getItem());
            if (e == me || !candidate || e.distanceToSqr(me) > 48 * 48) {
                continue;
            }
            double[] s = toScreen(v, e.getBoundingBox().getCenter());
            if (s == null || s[0] < fx0 || s[0] > fx1 || s[1] < fy0 || s[1] > fy1 || !me.hasLineOfSight(e)) {
                continue;
            }
            double off = Math.hypot((s[0] - cx) / halfW, (s[1] - cy) / halfH); // 0 centre, 1 edge
            if (off > 0.75) {
                continue; // too far off to the side to be the subject
            }
            if (holdingLore && (off > 0.3 || s[2] > 12)) {
                continue; // holding a storied item up to the lens: only something dead centre and close beats it
            }
            double score = off * 2 + s[2] / 16.0;
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        if (best != null) {
            JsonObject j = new JsonObject();
            String label;
            String npc = null;
            if (best instanceof ItemEntity ie) {
                j.addProperty("kind", "artifact");
                j.addProperty("source", "entity");
                label = "Artifact: " + ie.getItem().getHoverName().getString();
            } else if (best instanceof ItemFrame frame) {
                j.addProperty("kind", "artifact");
                j.addProperty("source", "entity");
                label = "Artifact: " + frame.getItem().getHoverName().getString();
            } else if (best instanceof Player p) {
                boolean listed = mc.getConnection() != null && mc.getConnection().getPlayerInfo(p.getUUID()) != null;
                if (listed && p.getUUID().version() == 4) {
                    return new Subject(null, p.getName().getString(), best.getBoundingBox(), null); // a real player: no notes
                }
                j.addProperty("kind", "npc");
                npc = best.getName().getString();
                label = npc;
            } else {
                j.addProperty("kind", best instanceof Enemy ? "hostile" : "animal");
                label = best.getType().getDescription().getString();
            }
            j.addProperty("id", BuiltInRegistries.ENTITY_TYPE.getKey(best.getType()).toString());
            j.addProperty("uuid", best.getUUID().toString());
            return new Subject(j, label, best.getBoundingBox(), npc);
        }
        if (hasLore(me.getMainHandItem())) {
            JsonObject j = new JsonObject();
            j.addProperty("kind", "artifact");
            j.addProperty("source", "held");
            j.addProperty("id", BuiltInRegistries.ITEM.getKey(me.getMainHandItem().getItem()).toString());
            return new Subject(j, "Artifact: " + me.getMainHandItem().getHoverName().getString(), null, null);
        }
        Vec3 dir = v.fwd().add(v.right().scale(cx * v.tanH())).add(v.up().scale(cy * v.tanV())).normalize();
        BlockHitResult hit = mc.level.clip(new ClipContext(v.eye(), v.eye().add(dir.scale(48)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, me));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        String key = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        String kind = state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) ? "tree" : plant(state, key) ? "plant" : null;
        if (kind == null) {
            return null;
        }
        String id = "tree".equals(kind) ? key.replace("stripped_", "").replace("_log", "").replace("_leaves", "").replace("_wood", "")
                .replace("_stem", "").replace("_hyphae", "").replace("nether_wart_block", "crimson").replace("warped_wart_block", "warped") : key;
        JsonObject j = new JsonObject();
        j.addProperty("kind", kind);
        j.addProperty("id", id);
        String label = state.getBlock().getName().getString();
        return new Subject(j, "tree".equals(kind) ? label.replace(" Log", "").replace(" Leaves", "") + " tree" : label, new AABB(pos), null);
    }

    private static boolean plant(BlockState s, String key) {
        if (s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.CROPS)) {
            return true;
        }
        for (String part : new String[] {"fungus", "roots", "sprouts", "wart", "vines", "chorus", "mushroom", "grass", "fern", "bush",
                "kelp", "seagrass", "pickle", "lily", "lichen", "dripleaf", "bamboo", "cactus", "cane", "berry", "petals", "moss",
                "blossom", "pumpkin", "melon", "cocoa", "litter", "eyeblossom"}) {
            if (key.contains(part)) {
                return true;
            }
        }
        return false;
    }

    // ---- the shot -----------------------------------------------------------------------------

    private static void shutter(Minecraft mc) {
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        pendingFrame = frameFrac(sw, sh);
        pendingSubject = subject(mc, pendingFrame);
        pendingHeld = heldArtifact(pendingSubject) && mc.player != null ? mc.player.getMainHandItem().copy() : null;
        mc.options.hideGui = true;
        captureTicks = 3;
        Sounds.click();
    }

    private static void capture(Minecraft mc) {
        captureTicks = -1;
        float[] fr = pendingFrame;
        Subject subj = pendingSubject;
        JsonObject facts = new JsonObject();
        JsonArray subjects = new JsonArray();
        if (subj != null && subj.json() != null) {
            subjects.add(subj.json());
            if (subj.npcName() != null) {
                facts.addProperty("npcName", subj.npcName());
            }
        }
        facts.add("subjects", subjects);
        if (mc.level != null && mc.player != null) {
            mc.level.getBiome(mc.player.blockPosition()).unwrapKey().ifPresent(k -> facts.addProperty("biome", pretty(k.identifier().getPath())));
        }
        String shp = PhotoStyle.SHAPES[shape];
        Consumer<Shot> target = sketchTarget;
        String forTab = tab;
        boolean quickShot = quick, flash = flashOn;
        net.minecraft.world.item.ItemStack held = pendingHeld;
        Screenshot.takeScreenshot(mc.getMainRenderTarget(), img -> {
            int iw = img.getWidth(), ih = img.getHeight();
            int x0 = (int) (fr[0] * iw), y0 = (int) (fr[1] * ih), x1 = (int) (fr[2] * iw), y1 = (int) (fr[3] * ih);
            int cw = Math.max(1, x1 - x0), ch = Math.max(1, y1 - y0);
            int[] all = img.getPixels();
            int[] crop = new int[cw * ch];
            for (int y = 0; y < ch; y++) {
                System.arraycopy(all, (y0 + y) * iw + x0, crop, y * cw, cw);
            }
            img.close();
            mc.execute(() -> {
                if (held != null) { // the hand is hidden with the HUD: put the item back in front of the lens
                    com.pintland.log.client.custom.HeldArt.composite(crop, cw, ch, held);
                }
                mc.options.hideGui = false;
                stop();
                // Night and caves are far darker than a camera would record: expose for them.
                int[] exposed = com.pintland.log.common.Exposure.apply(crop, cw, ch, flash);
                if (flash) {
                    facts.addProperty("flash", true);
                }
                Shot shot = new Shot(exposed, cw, ch, facts, shp);
                if (quickShot) {
                    saveQuick(shot);
                } else if (target != null) {
                    target.accept(shot);
                } else {
                    mc.setScreen(new PhotoScreen(shot, forTab));
                }
            });
        });
    }

    /** A quick snap: developed as an instant photo with the default look, straight into the Gallery. */
    private static void saveQuick(Shot shot) {
        PhotoStyle.Result r = PhotoStyle.render("instant", PhotoStyle.Params.defaults("instant"), shot.argb(), shot.w(), shot.h(), shot.shape(), 256);
        JsonObject meta = shot.facts() == null ? new JsonObject() : shot.facts().deepCopy();
        meta.addProperty("photoStyle", "instant");
        meta.addProperty("quickSnap", true);
        com.pintland.log.client.custom.Pictures.Saved s = com.pintland.log.client.custom.Pictures.toGallery(r.w(), r.h(), r.argb(), null, meta);
        afterUpload(s.id, shot);
    }

    private static boolean heldArtifact(Subject s) {
        return s != null && s.json() != null && "artifact".equals(s.json().has("kind") ? s.json().get("kind").getAsString() : "")
                && "held".equals(s.json().has("source") ? s.json().get("source").getAsString() : "");
    }

    /** After a picture of an NPC is saved, listen for what they say next. */
    public static void afterUpload(String imageId, Shot shot) {
        if (shot != null && shot.facts() != null && shot.facts().has("npcName")) {
            LogClient.get().watchNpc(imageId, shot.facts().get("npcName").getAsString());
        }
    }

    static String pretty(String key) {
        StringBuilder sb = new StringBuilder();
        for (String part : key.split("_")) {
            if (!part.isEmpty()) {
                sb.append(sb.isEmpty() ? "" : " ").append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return sb.toString();
    }
}
