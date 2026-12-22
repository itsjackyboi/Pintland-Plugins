package com.pintland.krunker.movement;

import com.pintland.krunker.combat.PlayArea;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * One player's double jump. It reads the jump key itself, so the player never gets permission to fly.
 * One jump per time in the air, on top of the cooldown. The server checks for ground under the player
 * itself instead of trusting the client.
 */
public final class DoubleJump {

    /** Strengths from config.yml. */
    public record Settings(double forward, double up) {}

    /** Ticks in the air before a press counts, so the first jump's own key press never does. */
    private static final int MIN_AIR_TICKS = 3;

    private boolean held;
    private boolean used;
    private int airTicks;
    private long readyAt;

    /** Call every tick. */
    public void tick(Player player) {
        if (grounded(player)) {
            airTicks = 0;
            used = false;
        } else {
            airTicks++;
        }
    }

    /** Call whenever the player's keys change. Returns true if they double jumped. */
    public boolean input(Player player, boolean jump, long now, int cooldown, boolean blocked, Settings settings, PlayArea area) {
        boolean pressed = jump && !held;
        held = jump;
        if (!pressed || blocked || used || now < readyAt || airTicks < MIN_AIR_TICKS || !canJump(player)) return false;
        if (grounded(player) || !area.allows(player.getLocation())) return false;
        used = true;
        readyAt = now + cooldown;
        // The height already fallen doesn't count for a mace slam; the fall after this jump does.
        player.setFallDistance(0);
        player.setVelocity(boost(player.getLocation(), settings));
        player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation(), 6, 0.2, 0.05, 0.2, 0.02);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_BREEZE_JUMP, SoundCategory.PLAYERS, 0.4f, 1.4f);
        return true;
    }

    static Vector boost(Location look, Settings settings) {
        double yaw = Math.toRadians(look.getYaw());
        return new Vector(-Math.sin(yaw) * settings.forward(), settings.up(), Math.cos(yaw) * settings.forward());
    }

    private static boolean canJump(Player p) {
        return p.getGameMode() != GameMode.SPECTATOR && !p.isDead() && !p.isInsideVehicle() && !p.isGliding()
                && !p.isFlying() && !p.isInWater() && !p.isInLava() && !p.isClimbing();
    }

    private static boolean grounded(Player player) {
        BoundingBox box = player.getBoundingBox();
        return player.getWorld().hasCollisionsIn(new BoundingBox(box.getMinX(), box.getMinY() - 0.08, box.getMinZ(),
                box.getMaxX(), box.getMinY() - 0.01, box.getMaxZ()));
    }

    public void reset() {
        used = false;
        airTicks = 0;
        readyAt = 0;
    }

    public long readyAt() {
        return readyAt;
    }
}
