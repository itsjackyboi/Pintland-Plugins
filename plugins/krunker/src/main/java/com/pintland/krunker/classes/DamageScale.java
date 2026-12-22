package com.pintland.krunker.classes;

/** Damage multipliers. {@code smash} is a mace hit while falling. */
public record DamageScale(double melee, double ranged, double smash) {

    public static final DamageScale NONE = new DamageScale(1, 1, 1);
}
