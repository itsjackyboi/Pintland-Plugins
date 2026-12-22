package com.pintland.regiontool.api;

import java.util.Set;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Arenas were added, changed, switched on or off, deleted or restored. Fired on the main thread, when {@link ArenaService} already has the new ones. */
public final class ArenasChangedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Set<String> ids;

    public ArenasChangedEvent(Set<String> ids) {
        this.ids = Set.copyOf(ids);
    }

    /** Which ones. For an id that was deleted, {@link ArenaService#get} gives null now. */
    public Set<String> ids() {
        return ids;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
