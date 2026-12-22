package com.pintland.krunker.rules;

/** Something a player can walk into. */
public sealed interface Objective {

    record Tag(int id) implements Objective {}

    /** The flag that belongs to {@code owner}, wherever it is right now. */
    record Flag(Side.Team owner) implements Objective {}

    /** The base of {@code owner}, where that team brings captured flags. */
    record Base(Side.Team owner) implements Objective {}
}
