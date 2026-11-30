package com.pintland.molehunt.player;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Makes roster players anonymous: shared skin, no nametag, hidden from the tab list. Collision stays on.
 * Every change here is undone by {@link #remove}. Only roster players are ever passed in.
 */
public final class Disguise {

    public static final String TEAM = "molehunt_hidden";
    private static final String TEXTURES = "textures";

    /** Each player's own skin, captured the first time we replace it. Empty = they had none. */
    private final Map<UUID, Optional<ProfileProperty>> originalSkins = new HashMap<>();
    private ProfileProperty sharedSkin;

    public void setSharedSkin(ProfileProperty skin) {
        this.sharedSkin = skin;
    }

    /** Name of the main-scoreboard team the player is in right now, or null. */
    public static String currentTeam(Player p) {
        Team t = main().getEntryTeam(p.getName());
        return t == null ? null : t.getName();
    }

    /** Skin + hidden-nametag team. Call {@link #hideFromTab} afterwards: the skin refresh re-lists the player. */
    public void apply(Player p) {
        team().addEntry(p.getName());
        if (sharedSkin == null) return;
        PlayerProfile profile = p.getPlayerProfile();
        ProfileProperty own = profile.getProperties().stream()
                .filter(prop -> prop.getName().equals(TEXTURES)).findFirst().orElse(null);
        originalSkins.putIfAbsent(p.getUniqueId(), Optional.ofNullable(own));
        if (own != null && own.getValue().equals(sharedSkin.getValue())) return;
        profile.setProperty(sharedSkin);
        // Paper hides and re-shows the player for every viewer and refreshes the player's own view.
        p.setPlayerProfile(profile);
    }

    /** Hides the player from everyone's tab list, including their own. */
    public static void hideFromTab(Player p) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            viewer.unlistPlayer(p);
        }
    }

    /** Undoes {@link #apply} and {@link #hideFromTab} for an online player. */
    public void remove(Player p) {
        Optional<ProfileProperty> original = originalSkins.remove(p.getUniqueId());
        if (original != null) {
            PlayerProfile profile = p.getPlayerProfile();
            profile.removeProperty(TEXTURES);
            original.ifPresent(profile::setProperty);
            p.setPlayerProfile(profile);
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            viewer.listPlayer(p);
        }
    }

    /** Puts a name back in the team it was in before the game, if that team still exists. */
    public static void restoreTeam(String name, String previousTeam) {
        Team own = main().getTeam(TEAM);
        if (own != null) own.removeEntry(name);
        if (previousTeam == null) return;
        Team prev = main().getTeam(previousTeam);
        if (prev != null) prev.addEntry(name);
    }

    /** Removes the hidden-nametag team. Also cleans up a team left behind by a crash. */
    public void clear() {
        originalSkins.clear();
        sharedSkin = null;
        Team t = main().getTeam(TEAM);
        if (t != null) t.unregister();
    }

    private static Team team() {
        Scoreboard board = main();
        Team t = board.getTeam(TEAM);
        if (t == null) {
            t = board.registerNewTeam(TEAM);
            t.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        }
        return t;
    }

    private static Scoreboard main() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }
}
