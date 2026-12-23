package com.pintland.lastorders.match;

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

import java.util.List;

/**
 * One player's sidebar. The toolkit's is the same for everybody, and here it shows your own class and gadget. The hub
 * gives players back their own board afterwards.
 */
final class Board {

    private final Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
    private final Objective objective;
    private List<Component> last = List.of();

    Board(Component title) {
        objective = board.registerNewObjective("lastorders", Criteria.DUMMY, title);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        team("attackers", NamedTextColor.RED);
        team("defenders", NamedTextColor.AQUA);
    }

    private void team(String name, NamedTextColor colour) {
        Team t = board.registerNewTeam(name);
        t.color(colour);
        // The other team never sees a name, not even through a wall. Nobody shoves anybody off the keg.
        t.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.FOR_OWN_TEAM);
        t.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
    }

    void show(Player p) {
        p.setScoreboard(board);
    }

    void side(Player p, String team) {
        board.getTeam(team).addEntry(p.getName());
    }

    void lines(List<Component> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (i < last.size() && last.size() == lines.size() && last.get(i).equals(lines.get(i))) continue;
            Score s = objective.getScore("line" + i);
            s.setScore(lines.size() - i);
            s.customName(lines.get(i));
        }
        for (int i = lines.size(); i < last.size(); i++) board.resetScores("line" + i);
        last = List.copyOf(lines);
    }
}
