package com.pintland.horror.roster;

import java.util.UUID;

/** One tagged player: a survivor ("player") or a killer. */
public final class RosterEntry {

    private final UUID uuid;
    private String name;
    private Role role;

    public RosterEntry(UUID uuid, String name, Role role) {
        this.uuid = uuid;
        this.name = name;
        this.role = role;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        this.name = name;
    }

    public Role role() {
        return role;
    }

    public void role(Role role) {
        this.role = role;
    }

    public boolean isKiller() {
        return role == Role.KILLER;
    }
}
