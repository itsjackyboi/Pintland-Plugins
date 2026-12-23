package com.pintland.lastorders.match;

import com.pintland.lastorders.map.WalkMap;
import com.pintland.minigameshub.api.Spot;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.TextDisplay;


/** Where the keg is, and what it looks like there. There is always exactly one: carried, on the ground or planted. */
final class Keg {

    private static final float SIZE = 0.7f;

    private final Props props;
    private final WalkMap map;
    private final Component marker;
    private BlockDisplay body;
    private TextDisplay sign;
    private Member carrier;
    private Location spot;
    private String site;
    /** Just dropped it: they have to step away first, or it would jump right back. */
    private Member dropper;
    int fuse;

    Keg(Props props, WalkMap map, Component marker) {
        this.props = props;
        this.map = map;
        this.marker = marker;
    }

    private void clear() {
        if (body != null) body.remove();
        if (sign != null) sign.remove();
        body = null;
        sign = null;
        carrier = null;
        spot = null;
        site = null;
        dropper = null;
    }

    void give(Member m) {
        clear();
        carrier = m;
        body = props.block(back(m), Material.BARREL, 0.5f, 0.6f, 0.5f);
        body.setTeleportDuration(1);
        props.hideFrom(body, m); // it would be in the way of their own camera
    }

    /** On the ground, or the closest spot to it that can be walked to. */
    void drop(Location from, Member by, Iterable<Member> attackers) {
        Location at = reachable(from);
        clear();
        dropper = by;
        put(at);
        sign = props.text(at.clone().add(0, 1.3, 0), marker, 1.2f, true);
        props.onlyFor(sign, attackers);
    }

    private Location reachable(Location from) {
        int x = from.getBlockX(), y = (int) Math.floor(from.getY() + 0.1), z = from.getBlockZ();
        if (map.near(x, y, z) >= 0 && com.pintland.lastorders.map.Floor.within(from, 0.6)) return from.clone();
        int i = map.closest(from.getX(), from.getY(), from.getZ());
        return Spot.location(from.getWorld(), map.spot(i));
    }

    void plant(Location at, String site, int fuse) {
        clear();
        this.site = site;
        this.fuse = fuse;
        put(at.clone());
    }

    private void put(Location at) {
        spot = at;
        body = props.block(at.clone().add(0, SIZE / 2, 0), Material.BARREL, SIZE, SIZE, SIZE);
    }

    void tick() {
        if (carrier != null) {
            body.teleport(back(carrier));
        } else if (dropper != null && (!dropper.alive || far(dropper.player.getLocation(), 2))) {
            dropper = null;
        }
    }

    private boolean far(Location l, double d) {
        return !l.getWorld().equals(spot.getWorld()) || l.distanceSquared(spot) > d * d;
    }

    /** Behind the shoulders. */
    private static Location back(Member m) {
        Location l = m.player.getLocation();
        double yaw = Math.toRadians(m.player.getBodyYaw());
        l.add(Math.sin(yaw) * 0.42, m.player.isSneaking() ? 0.95 : 1.15, -Math.cos(yaw) * 0.42);
        l.setYaw(m.player.getBodyYaw());
        l.setPitch(0);
        return l;
    }

    /** Can this player pick it up now? */
    boolean within(Member m, double reach) {
        return carrier == null && site == null && spot != null && m != dropper && !far(m.player.getLocation(), reach);
    }

    boolean near(Location l, double reach) {
        return spot != null && !far(l, reach);
    }

    Member carrier() {
        return carrier;
    }

    boolean planted() {
        return site != null;
    }

    String site() {
        return site;
    }

    /** Where it is now. Never null during a round. */
    Location location() {
        return carrier != null ? carrier.player.getLocation() : spot;
    }

    void remove() {
        clear();
    }

}
