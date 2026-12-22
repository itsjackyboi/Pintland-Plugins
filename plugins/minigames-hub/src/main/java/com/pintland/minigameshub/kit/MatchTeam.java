package com.pintland.minigameshub.kit;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** One side in a team game. */
public record MatchTeam(String name, NamedTextColor colour, Set<UUID> members) {

    static final List<NamedTextColor> COLOURS = List.of(NamedTextColor.RED, NamedTextColor.BLUE, NamedTextColor.GREEN,
            NamedTextColor.YELLOW, NamedTextColor.LIGHT_PURPLE, NamedTextColor.AQUA, NamedTextColor.GOLD, NamedTextColor.WHITE);

    MatchTeam(NamedTextColor colour) {
        this(Character.toUpperCase(colour.toString().charAt(0)) + colour.toString().substring(1).replace('_', ' '), colour,
                new LinkedHashSet<>());
    }

    public boolean has(Player p) {
        return members.contains(p.getUniqueId());
    }

    public List<Player> online() {
        return members.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
    }
}
