package com.pintland.horror.session;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired the moment a survivor is caught, before the catch scare plays. Modules that react to a
 * catch (the scream, sanity loss) listen for this instead of depending on the catch module.
 */
public final class SurvivorCaughtEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player victim;
    private final Player killer;
    private final Location location;

    public SurvivorCaughtEvent(Player victim, Player killer, Location location) {
        this.victim = victim;
        this.killer = killer;
        this.location = location;
    }

    public Player victim() {
        return victim;
    }

    public Player killer() {
        return killer;
    }

    /** Where the survivor was standing when caught. */
    public Location location() {
        return location;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
