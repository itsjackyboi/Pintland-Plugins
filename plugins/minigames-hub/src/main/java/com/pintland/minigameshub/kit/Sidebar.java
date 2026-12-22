package com.pintland.minigameshub.kit;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.Collection;
import java.util.List;

/** The score list on the right of the screen, the same for everyone in the match. */
public final class Sidebar {

    private final Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
    private final Objective objective;
    private int shown;

    Sidebar(Component title) {
        objective = board.registerNewObjective("minigame", Criteria.DUMMY, title);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        // Match players bump into each other, not into people passing by.
        team("players", null);
    }

    /** Put it on a player's screen. The minigames hub gives them back their own afterwards. */
    public void show(Player p) {
        if (board.getEntryTeam(p.getName()) == null) board.getTeam("players").addEntry(p.getName());
        p.setScoreboard(board);
    }

    /** The lines from top to bottom, 15 at most. */
    public void lines(List<Component> lines) {
        int n = Math.min(15, lines.size());
        for (int i = 0; i < n; i++) {
            Score s = objective.getScore("line" + i);
            s.setScore(n - i);
            s.customName(lines.get(i));
        }
        for (int i = n; i < shown; i++) board.resetScores("line" + i);
        shown = n;
    }

    /** Colours these players' name tags. */
    public void colour(String name, NamedTextColor colour, Collection<Player> players) {
        Team t = team(name, colour);
        for (Player p : players) t.addEntry(p.getName());
    }

    private Team team(String name, NamedTextColor colour) {
        Team t = board.getTeam(name) != null ? board.getTeam(name) : board.registerNewTeam(name);
        t.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.FOR_OWN_TEAM);
        if (colour != null) t.color(colour);
        return t;
    }
}
