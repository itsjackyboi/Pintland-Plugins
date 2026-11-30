package com.pintland.horror.effects;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.profile.PlayerTextures;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * The still, humanoid figure used by illusions and ambush scares. It is a Mannequin (added to
 * Paper in 1.21.9) that is invisible by default and shown to exactly one player with showEntity,
 * so no packet library is needed and nobody else can ever see it.
 */
public final class Figures implements Listener {

    /** Scoreboard tag on every figure, so leftovers from a crash are removed when their chunk loads. */
    private static final String TAG = "pintland_horror_figure";
    /** Directions tried on each side of the player's view when looking for a spot. */
    private static final int FAN_STEPS = 5;

    private final JavaPlugin plugin;
    private final Set<Mannequin> alive = new HashSet<>();

    public Figures(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Spawns a figure at `at`, facing `viewer`, visible to them alone. */
    public Mannequin spawn(Player viewer, Location at) {
        Location spot = at.clone();
        Vector toViewer = viewer.getLocation().toVector().subtract(spot.toVector());
        spot.setDirection(toViewer.lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : toViewer);
        spot.setPitch(0);
        ResolvableProfile profile = profile();
        Mannequin m = spot.getWorld().spawn(spot, Mannequin.class, e -> {
            // Runs before the entity is added to the world, so it is never visible to anyone else.
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.addScoreboardTag(TAG);
            e.setAI(false);
            e.setGravity(false);
            e.setSilent(true);
            e.setInvulnerable(true);
            e.setCollidable(false);
            e.setImmovable(true);
            e.setDescription(null);
            if (profile != null) {
                e.setProfile(profile);
            }
        });
        viewer.showEntity(plugin, m);
        alive.add(m);
        return m;
    }

    /**
     * The figure's look. skin-texture is a skin PNG inside the resource pack (1.21.9+ can skin a
     * mannequin straight from the pack, no skin upload needed); skin-name borrows a player's skin
     * instead. Null for the default mannequin skin.
     */
    private ResolvableProfile profile() {
        String texture = plugin.getConfig().getString("illusions.figure.skin-texture", "").trim();
        if (!texture.isEmpty()) {
            Key key = Key.key(texture);
            PlayerTextures.SkinModel model = "slim".equalsIgnoreCase(plugin.getConfig().getString("illusions.figure.skin-model", "classic"))
                    ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC;
            return ResolvableProfile.resolvableProfile().skinPatch(patch -> patch.body(key).model(model)).build();
        }
        String name = plugin.getConfig().getString("illusions.figure.skin-name", "").trim();
        return name.isEmpty() ? null : ResolvableProfile.resolvableProfile().name(name).build();
    }

    public void remove(Entity figure) {
        alive.remove(figure);
        if (figure.isValid()) {
            figure.remove();
        }
    }

    public void removeAll() {
        for (Mannequin m : Set.copyOf(alive)) {
            remove(m);
        }
    }

    /**
     * A standing spot at or just below `at`: the first surface going down, within a few blocks, with
     * room to stand on it. Anything with a collision box up to a full block tall counts as floor, so
     * carpet, slabs and stairs work, and the figure stands on top of it rather than floating or sunk
     * into it. Null if there is none (the figure would float or be stuck in a wall).
     */
    public static Location standingSpot(Location at) {
        Block b = at.getBlock();
        for (int dy = 1; dy >= -4; dy--) {
            Block floor = b.getRelative(0, dy, 0);
            if (floor.isPassable() || floor.isLiquid()) {
                continue;
            }
            double top = floor.getBoundingBox().getMaxY();
            if (top > floor.getY() + 1.0) {
                continue; // fences and walls are not floors
            }
            Block feet = floor.getRelative(0, 1, 0);
            Block head = feet.getRelative(0, 1, 0);
            if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()) {
                return floor.getLocation().add(0.5, top - floor.getY(), 0.5);
            }
        }
        return null;
    }

    /**
     * A spot for a distant figure, for hallways as much as open ground. Tries directions across the
     * player's view plus the straight axis nearest their view (the way a hallway usually runs, even
     * when the player is not looking dead along it), and takes the farthest spot within min..max that
     * the player can actually see. Null if there is no such spot.
     */
    public static Location spotAhead(Player p, double min, double max, double viewAngleDegrees) {
        Location eye = p.getEyeLocation();
        Vector look = eye.getDirection().setY(0);
        if (look.lengthSquared() < 1e-6) {
            return null;
        }
        look.normalize();
        Location best = null;
        double bestDistance = -1;
        for (Vector dir : directions(look, viewAngleDegrees)) {
            RayTraceResult hit = p.getWorld().rayTraceBlocks(eye, dir, max, FluidCollisionMode.NEVER, true);
            double reach = hit == null ? ThreadLocalRandom.current().nextDouble(min, max)
                    : hit.getHitPosition().distance(eye.toVector()) - 1.0;
            for (double d = reach; d >= min; d -= 1.0) { // walk back if the very end has no floor
                Location spot = standingSpot(eye.clone().add(dir.clone().multiply(d)).subtract(0, 1, 0));
                if (spot == null) {
                    continue;
                }
                double distance = spot.distance(p.getLocation());
                if (distance >= min - 1 && distance > bestDistance && canSee(p, spot)) {
                    best = spot;
                    bestDistance = distance;
                }
                break;
            }
        }
        return best;
    }

    /**
     * A spot for a figure right in front of the player: about `distance` blocks ahead, or closer, or
     * off to one side if a wall is in the way. Null if the player is boxed in.
     */
    public static Location spotClose(Player p, double distance, double viewAngleDegrees) {
        Vector look = p.getLocation().getDirection().setY(0);
        if (look.lengthSquared() < 1e-6) {
            return null;
        }
        look.normalize();
        for (double d : new double[] {distance, distance * 0.75, distance + 1, distance * 0.5}) {
            for (Vector dir : directions(look, viewAngleDegrees)) {
                Location spot = standingSpot(p.getLocation().add(dir.clone().multiply(d)));
                if (spot != null && spot.distance(p.getLocation()) >= 1.0 && canSee(p, spot)) {
                    return spot;
                }
            }
        }
        return null;
    }

    /** The view direction first, then fanning out to each side, then the nearest straight axis if in view. */
    private static List<Vector> directions(Vector look, double viewAngleDegrees) {
        List<Vector> out = new ArrayList<>();
        out.add(look.clone());
        for (int step = 1; step <= FAN_STEPS; step++) {
            double angle = Math.toRadians(viewAngleDegrees * step / FAN_STEPS);
            out.add(look.clone().rotateAroundY(angle));
            out.add(look.clone().rotateAroundY(-angle));
        }
        Vector axis = Math.abs(look.getX()) > Math.abs(look.getZ())
                ? new Vector(Math.signum(look.getX()), 0, 0) : new Vector(0, 0, Math.signum(look.getZ()));
        if (axis.dot(look) >= Math.cos(Math.toRadians(viewAngleDegrees))) {
            out.add(axis);
        }
        return out;
    }

    /** True if nothing solid is between the player's eyes and where the figure's head would be. */
    private static boolean canSee(Player p, Location spot) {
        Location eye = p.getEyeLocation();
        Vector to = spot.clone().add(0, 1.6, 0).toVector().subtract(eye.toVector());
        double length = to.length();
        return length < 1e-6 || p.getWorld().rayTraceBlocks(eye, to.normalize(), length, FluidCollisionMode.NEVER, true) == null;
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            if (e.getScoreboardTags().contains(TAG)) {
                e.remove();
            }
        }
    }
}
