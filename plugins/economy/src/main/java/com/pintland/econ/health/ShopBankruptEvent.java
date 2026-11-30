package com.pintland.econ.health;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Fired (main thread) when a shop's till and its town's treasury are both empty. */
public final class ShopBankruptEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String section;
    private final String town;
    private final boolean revertedFromPlayer;

    public ShopBankruptEvent(String section, String town, boolean revertedFromPlayer) {
        this.section = section;
        this.town = town;
        this.revertedFromPlayer = revertedFromPlayer;
    }

    public String getSection() {
        return section;
    }

    public String getTown() {
        return town;
    }

    /** True if a player owned this shop and it has just reverted to its town. */
    public boolean wasRevertedFromPlayer() {
        return revertedFromPlayer;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
