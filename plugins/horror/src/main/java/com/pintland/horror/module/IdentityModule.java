package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.roster.RosterEntry;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

/**
 * Hidden identities: name tags off for every tagged player (a scoreboard team with name tag
 * visibility NEVER) and, for tagged viewers, everyone else unlisted from the tab list.
 *
 * <p>A player can only be on one team per scoreboard, so joining ours takes them off any team the
 * existing game put them on. The previous team is remembered and restored when effects stop, but
 * while effects are on, the game's own team colours, prefixes and friendly-fire rules do not apply
 * to them. That is why this module is off by default.
 */
public final class IdentityModule extends ListenerModule {

    private static final String TEAM = "horror_hidden";

    /** Entry name to the team it was on before (absent if it had none). */
    private final Map<String, String> previousTeams = new HashMap<>();
    private Team team;

    public IdentityModule(HorrorPlugin plugin) {
        super(plugin);
    }

    @Override
    public String key() {
        return "hidden-identities";
    }

    private Scoreboard board() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }

    @Override
    protected void onStart() {
        Team existing = board().getTeam(TEAM);
        team = existing != null ? existing : board().registerNewTeam(TEAM);
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        for (Player p : Bukkit.getOnlinePlayers()) {
            hide(p);
        }
        // Players can drop off the team if the game reassigns them; keep them on it.
        every(40, () -> Bukkit.getOnlinePlayers().forEach(this::hideName));
    }

    @Override
    protected void onStop() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (viewer != other) {
                    viewer.listPlayer(other);
                }
            }
        }
        if (team != null) {
            for (String entry : team.getEntries()) {
                team.removeEntry(entry);
                String before = previousTeams.get(entry);
                Team old = before == null ? null : board().getTeam(before);
                if (old != null) {
                    old.addEntry(entry);
                }
            }
            team.unregister();
            team = null;
        }
        previousTeams.clear();
    }

    private void hide(Player p) {
        hideName(p);
        boolean viewerTagged = plugin.roster().isTagged(p.getUniqueId());
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == p) {
                continue;
            }
            if (viewerTagged) {
                p.unlistPlayer(other);
            }
            if (plugin.roster().isTagged(other.getUniqueId())) {
                other.unlistPlayer(p);
            }
        }
    }

    private void hideName(Player p) {
        RosterEntry e = plugin.roster().get(p.getUniqueId());
        if (team == null || e == null || team.hasEntry(p.getName())) {
            return;
        }
        Team current = board().getEntryTeam(p.getName());
        if (current != null && !previousTeams.containsKey(p.getName())) {
            previousTeams.put(p.getName(), current.getName());
        }
        team.addEntry(p.getName());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        hide(event.getPlayer());
    }
}
