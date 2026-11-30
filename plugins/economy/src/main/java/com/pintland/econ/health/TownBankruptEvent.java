package com.pintland.econ.health;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired (main thread) when a town goes bankrupt - the hook for canon events. Other plugins
 * can listen for it; GMs without code can use canon.on-town-bankrupt commands instead.
 */
public final class TownBankruptEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String town;
    private final String reason;

    public TownBankruptEvent(String town, String reason) {
        this.town = town;
        this.reason = reason;
    }

    public String getTown() {
        return town;
    }

    public String getReason() {
        return reason;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
