package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.PlayArea;
import com.pintland.pubcrawl.Settings.Every;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/** What the drinks do to one player. */
final class Drunk {

    private static final int TRY_AGAIN = 10;

    private final Settings s;
    private final PlayArea area;
    private final Consumer<Player> talk;
    private Location last;
    private Vector motion = new Vector();
    private int sway, hiccup, wobble, stumble, lurch, chat;

    Drunk(Settings s, PlayArea area, Consumer<Player> talk) {
        this.s = s;
        this.area = area;
        this.talk = talk;
        sway = next(s.sway(), false);
        hiccup = next(s.hiccup(), false);
        wobble = next(s.wobble(), false) / 2; // the first time soon after the drink
        stumble = next(s.stumble(), false);
        chat = next(s.chat(), false) / 2;
    }

    /** How they moved in the last tick. */
    Vector motion() {
        return motion.clone();
    }

    /** Every tick, also when nothing may happen to them, to know how they move. */
    void follow(Player p) {
        Location now = p.getLocation();
        Vector moved = last == null || !now.getWorld().equals(last.getWorld()) ? new Vector() : now.toVector().subtract(last.toVector()).setY(0);
        motion = moved.lengthSquared() > 0.5 ? new Vector() : moved; // further than anyone walks: they were moved
        last = now;
    }

    /** @param drinks how many they've had */
    void tick(Player p, int drinks, boolean comfort) {
        boolean worse = drinks >= 5;
        double more = worse ? s.stronger() : 1;
        if (drinks >= 1 && --sway <= 0) {
            sway = sway(p, s.swayPush() * more) ? next(s.sway(), worse) : TRY_AGAIN;
        }
        if (drinks >= 2 && --hiccup <= 0) {
            boolean done = Push.push(p, motion(), new Vector(), s.hop() * (worse ? Math.sqrt(more) : 1), area);
            if (done) p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_BURP, 0.5f, 1.7f);
            hiccup = done ? next(s.hiccup(), worse) : TRY_AGAIN;
        }
        if (drinks >= 3 && --wobble <= 0) {
            wobble = next(s.wobble(), worse);
            if (comfort) trip(p, more);
            else effect(p, PotionEffectType.NAUSEA, (int) (s.wobbleTicks() * more), 0);
        }
        if (drinks >= 4 && --stumble <= 0) {
            stumble = next(s.stumble(), worse);
            trip(p, more);
        }
        if (lurch > 0 && --lurch == 0) {
            Vector way = motion.lengthSquared() > 0.0004 ? motion.clone() : p.getLocation().getDirection().setY(0);
            if (way.lengthSquared() > 0.0001) Push.push(p, motion(), way.normalize().multiply(s.lurch() * more), 0, area);
        }
        if (worse && --chat <= 0) {
            chat = next(s.chat(), false);
            talk.accept(p);
        }
    }

    private boolean sway(Player p, double strength) {
        double yaw = Math.toRadians(p.getLocation().getYaw());
        Vector side = new Vector(Math.cos(yaw), 0, Math.sin(yaw)).multiply(strength * ThreadLocalRandom.current().nextDouble(0.6, 1));
        if (ThreadLocalRandom.current().nextBoolean()) side.multiply(-1);
        return Push.push(p, motion(), side, 0, area) || Push.push(p, motion(), side.multiply(-1), 0, area);
    }

    private void trip(Player p, double more) {
        if (lurch > 0) return;
        effect(p, PotionEffectType.SLOWNESS, s.slowTicks(), 3);
        lurch = s.slowTicks();
    }

    private static void effect(Player p, PotionEffectType type, int ticks, int level) {
        p.addPotionEffect(new PotionEffect(type, ticks, level, false, false, false));
    }

    /** Takes away what's on them right now. */
    void clear(Player p) {
        lurch = 0;
        p.removePotionEffect(PotionEffectType.NAUSEA);
        p.removePotionEffect(PotionEffectType.SLOWNESS);
    }

    private int next(Every e, boolean sooner) {
        int t = ThreadLocalRandom.current().nextInt(e.from(), e.to() + 1);
        return sooner ? (int) (t / s.stronger()) : t;
    }
}
