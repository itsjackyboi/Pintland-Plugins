package com.pintland.hungergames.border;

import com.pintland.hungergames.config.Messages;
import com.pintland.hungergames.config.Settings;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The roster's personal border. Each roster player gets a virtual border (Player#setWorldBorder) that
 * looks and collides like the vanilla one. The real world border is never touched, so nobody else is
 * affected. The server doesn't tick virtual borders, so the size timeline and the damage are worked out here.
 */
public final class GameBorder {

    /** One shrink phase, as absolute seconds since the game started. */
    private record Step(int warnAt, int startAt, int endAt, double from, double to) {}

    private static final DamageSource DAMAGE = DamageSource.builder(DamageType.OUTSIDE_BORDER).build();

    private final double centerX;
    private final double centerZ;
    private final double startSize;
    private final Settings.Shrink cfg;
    private final List<Step> steps = new ArrayList<>();
    private int elapsed;

    public GameBorder(Location center, double startSize, Settings.Shrink cfg) {
        this.centerX = center.getBlockX() + 0.5;
        this.centerZ = center.getBlockZ() + 0.5;
        this.startSize = startSize;
        this.cfg = cfg;
        if (!cfg.enabled()) return;
        int t = 0;
        double size = startSize;
        for (Settings.Phase p : cfg.phases()) {
            int start = t + p.waitSeconds();
            int end = start + p.durationSeconds();
            double to = Math.min(size, Math.max(cfg.minimumSize(), p.targetSize())); // never grows
            steps.add(new Step(Math.max(t, start - 60), start, end, size, to));
            t = end;
            size = to;
        }
    }

    public double centerX() {
        return centerX;
    }

    public double centerZ() {
        return centerZ;
    }

    public int elapsed() {
        return elapsed;
    }

    public double size() {
        double size = startSize;
        for (Step s : steps) {
            if (elapsed < s.startAt) break;
            if (elapsed >= s.endAt) {
                size = s.to;
            } else {
                double progress = (double) (elapsed - s.startAt) / (s.endAt - s.startAt);
                return s.from + (s.to - s.from) * progress;
            }
        }
        return size;
    }

    /** Sends the player a border matching the timeline right now, including any shrink in progress. */
    public void apply(Player p) {
        WorldBorder b = Bukkit.createWorldBorder();
        b.setCenter(centerX, centerZ);
        b.setDamageBuffer(cfg.damageBuffer());
        b.setDamageAmount(cfg.damagePerSecond());
        b.setWarningDistance(cfg.warningDistance());
        b.setSize(size());
        Step active = active();
        if (active != null) {
            b.changeSize(active.to, (active.endAt - elapsed) * 20L);
        }
        p.setWorldBorder(b);
    }

    /**
     * Runs once a second: announcements, phase starts and border damage.
     *
     * @param roster  every online roster player (announcements go to all of them)
     * @param world   the start world (border and damage only apply there)
     * @param alive   living roster players (the only ones who take damage)
     */
    public void tick(Collection<Player> roster, World world, Collection<Player> alive, Messages messages) {
        elapsed++;
        Audience everyone = Audience.audience(roster);
        for (Step s : steps) {
            String size = format(s.to);
            if (elapsed == s.warnAt && s.startAt > s.warnAt) {
                messages.send(everyone, "phase-warning", Placeholder.unparsed("size", size),
                        Placeholder.unparsed("seconds", String.valueOf(s.startAt - s.warnAt)));
            }
            if (elapsed == s.startAt) {
                messages.send(everyone, "phase-start", Placeholder.unparsed("size", size),
                        Placeholder.unparsed("seconds", String.valueOf(s.endAt - s.startAt)));
                for (Player p : roster) {
                    if (p.getWorld().equals(world)) apply(p);
                }
            }
            if (elapsed == s.endAt) {
                messages.send(everyone, "phase-end", Placeholder.unparsed("size", size));
            }
        }
        damage(world, alive);
    }

    /** Same formula as vanilla: damage per block past the buffer, at least 1. */
    private void damage(World world, Collection<Player> alive) {
        if (cfg.damagePerSecond() <= 0) return;
        double half = size() / 2;
        for (Player p : alive) {
            if (!p.getWorld().equals(world) || p.isDead()) continue;
            if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) continue;
            Location l = p.getLocation();
            double beyond = Math.max(Math.abs(l.getX() - centerX), Math.abs(l.getZ() - centerZ)) - half;
            double over = beyond - cfg.damageBuffer();
            if (over > 0) {
                p.damage(Math.max(1, Math.floor(over * cfg.damagePerSecond())), DAMAGE);
            }
        }
    }

    /** One line for /hg status. */
    public String phaseStatus() {
        if (steps.isEmpty()) return "shrinking disabled";
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            String n = "phase " + (i + 1) + "/" + steps.size();
            if (elapsed < s.startAt) {
                return n + " waiting, shrinks to " + format(s.to) + " in " + clock(s.startAt - elapsed);
            }
            if (elapsed < s.endAt) {
                String next = i + 1 < steps.size()
                        ? ", next phase in " + clock(steps.get(i + 1).startAt - elapsed) : "";
                return n + " shrinking to " + format(s.to) + ", done in " + clock(s.endAt - elapsed) + next;
            }
        }
        return "final size reached";
    }

    private Step active() {
        for (Step s : steps) {
            if (elapsed >= s.startAt && elapsed < s.endAt) return s;
        }
        return null;
    }

    public static String format(double size) {
        return String.valueOf(Math.round(size));
    }

    private static String clock(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
