package com.pintland.minigameshub.rules;

import com.pintland.minigameshub.area.Shape;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Shows the edge of a drawn play area as rows of red dots, to each player for the part close to them. A world border can
 * only be a square, so it can't follow an outline; it stays around the whole area.
 */
final class EdgeView {

    private static final int NEAR = 11, OVERHEAD = 5;
    private static final Particle.DustOptions DOT = new Particle.DustOptions(Color.fromRGB(255, 60, 60), 0.9f);
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final Rules rules;

    EdgeView(Rules rules) {
        this.rules = rules;
    }

    void tick() {
        RuleSet s = rules.set();
        if (s == null || !s.edge || s.area == null || s.area.shape() == null) return;
        for (UUID id : s.in) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !p.isDead() && p.getWorld().equals(s.area.world())) show(p, s.area.shape());
        }
    }

    private static void show(Player p, Shape shape) {
        Location at = p.getLocation();
        int px = at.getBlockX(), py = at.getBlockY(), pz = at.getBlockZ();
        Location dot = at.clone();
        for (int x = px - NEAR; x <= px + NEAR; x++) {
            for (int z = pz - NEAR; z <= pz + NEAR; z++) {
                int far = (x - px) * (x - px) + (z - pz) * (z - pz);
                if (far > NEAR * NEAR) continue;
                for (int y = py; y <= py + 2; y += 2) { // knee-high and overhead: a row at eye level would spoil the aim
                    if (!shape.feet(x, y, z)) continue;
                    for (int[] side : SIDES) {
                        if (shape.feet(x + side[0], y, z + side[1])) continue;
                        // Just inside the face between the two blocks.
                        for (double along = -0.25; along <= 0.25; along += 0.5) {
                            dot.set(x + 0.5 + side[0] * 0.45 + side[1] * along, y + 0.5, z + 0.5 + side[1] * 0.45 + side[0] * along);
                            p.spawnParticle(Particle.DUST, dot, 1, 0, 0, 0, 0, DOT);
                        }
                    }
                }
                if (far > 9) continue;
                // A ceiling: the highest a player's feet may get.
                for (int y = py; y < py + OVERHEAD; y++) {
                    if (!shape.feet(x, y, z) || shape.feet(x, y + 1, z)) continue;
                    dot.set(x + 0.5, y + 1, z + 0.5);
                    p.spawnParticle(Particle.DUST, dot, 1, 0, 0, 0, 0, DOT);
                    break;
                }
            }
        }
    }
}
