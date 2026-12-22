package com.pintland.murdermystery;

import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

/** A thrown knife. Not a real projectile: those tell every game client who threw them. */
final class Knife {

    final UUID by;
    final ItemDisplay shown;
    final Vector direction;
    final Location at;
    double left;
    private float turn;

    Knife(UUID by, ItemDisplay shown, Location from, double range) {
        this.by = by;
        this.shown = shown;
        this.at = from;
        this.direction = from.getDirection();
        this.left = range;
    }

    /** Moves the picture along, spinning like a wheel in the direction it flies. */
    void show() {
        Location l = at.clone();
        l.setYaw(l.getYaw() + 90);
        l.setPitch(0);
        turn -= 0.9f;
        shown.setInterpolationDelay(0);
        shown.setInterpolationDuration(1);
        shown.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotateZ(turn), new Vector3f(0.7f), new Quaternionf()));
        shown.teleport(l);
    }
}
