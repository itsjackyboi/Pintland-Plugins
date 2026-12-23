package com.pintland.minigameshub.rules;

import com.pintland.minigameshub.MinigamesHubPlugin;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import com.pintland.minigameshub.voice.MatchVoice;
import com.pintland.minigameshub.voice.SimpleVoiceChatHook;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.BoundingBox;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The shared rules every minigame gets without asking: they protect towns, bystanders, and players' own things.
 * {@link #begin} switches them on before a game starts and {@link #end} takes them off after it is over. There is
 * at most one match at a time.
 */
public final class Rules {

    private static final String TEAM = "gn_match";

    private final MinigamesHubPlugin plugin;
    private final PlayerSave saves;
    private final WorldChanges changes;
    private final Map<UUID, Long> warned = new HashMap<>();
    private volatile RuleSet set;
    private final MatchVoice voice;

    public Rules(MinigamesHubPlugin plugin) throws IOException {
        this.plugin = plugin;
        plugin.getDataFolder().mkdirs();
        this.saves = new PlayerSave(plugin.getDataFolder());
        this.changes = new WorldChanges(plugin);
        this.voice = voice();
        EdgeGuard edge = new EdgeGuard(this);
        var pm = plugin.getServer().getPluginManager();
        pm.registerEvents(new BlockGuard(this), plugin);
        pm.registerEvents(new PlayerGuard(this), plugin);
        pm.registerEvents(edge, plugin);
        PvpOverride.register(this);
        Bukkit.getScheduler().runTaskTimer(plugin, edge::tick, 1, 1);
        Bukkit.getScheduler().runTaskTimer(plugin, new EdgeView(this)::tick, 5, 5);
        removeTeam();
        if (changes.hasLeftovers()) {
            plugin.getLogger().warning("The server stopped in the middle of a match. Putting the world back.");
            changes.restoreAll();
        }
        // Someone may already be online after a plugin reload.
        Bukkit.getScheduler().runTask(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::giveBack));
    }

    MinigamesHubPlugin plugin() {
        return plugin;
    }

    public WorldChanges changes() {
        return changes;
    }

    /** The rules of the running match, or null. */
    RuleSet set() {
        return set;
    }

    /** The rules this player is under, or null if they aren't in a match. NPCs never are. */
    RuleSet of(Player p) {
        RuleSet s = set;
        return s != null && s.has(p) && !Who.npc(p) ? s : null;
    }

    public boolean playing(UUID id) {
        RuleSet s = set;
        return s != null && s.in.contains(id);
    }

    // ------------------------------------------------------------------ a match begins and ends

    public void begin(RuleSet rules) {
        if (set != null) throw new IllegalStateException("another match is still running");
        set = rules;
        if (rules.area != null) changes.allowPvp(rules.area.world());
    }

    /**
     * Puts a player under the rules. Their things are on disk before anything about them changes. False if that
     * failed: they are then left as they are.
     */
    public boolean enter(Player p, Location home) {
        RuleSet s = set;
        if (saves.has(p.getUniqueId()) && !giveBack(p)) return false; // never write over an older save
        try {
            saves.save(p, home);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save " + p.getName() + ", so they sit this one out", e);
            return false;
        }
        s.in.add(p.getUniqueId());
        s.boards.put(p.getUniqueId(), p.getScoreboard());
        PlayerSave.clear(p);
        joinTeam(p);
        return true;
    }

    /** Shows the edge. Games may replace it with their own personal border. */
    public void showEdge(Player p) {
        RuleSet s = set;
        if (s == null || !s.edge || s.area == null) return;
        BoundingBox b = s.area.bounds();
        WorldBorder border = Bukkit.createWorldBorder();
        border.setCenter(b.getCenterX(), b.getCenterZ());
        border.setSize(s.area.size());
        border.setWarningDistance(3);
        border.setDamageAmount(0);
        p.setWorldBorder(border);
    }

    public void live() {
        if (set != null) set.live = true;
    }

    /** Nobody can be hurt any more: the match is over and is about to be cleaned up. */
    public void over() {
        if (set != null) set.live = false;
    }

    public void pvp(boolean on) {
        if (set != null) set.pvp = on;
    }

    /** Takes one player out of the match and gives them everything back (or on their next join, if offline). */
    public void release(UUID id) {
        release(id, true);
    }

    /** @param name null = out of it */
    public void voiceGroup(UUID id, String name) {
        if (name == null) voice.remove(id, true);
        else if (plugin.settings().teamVoice()) voice.put(id, name);
    }

    private MatchVoice voice() {
        if (!plugin.getServer().getPluginManager().isPluginEnabled("voicechat")) return MatchVoice.NONE;
        try {
            return SimpleVoiceChatHook.register(plugin);
        } catch (LinkageError | RuntimeException e) {
            plugin.getLogger().warning("Simple Voice Chat can't be used, so teams have no voice groups: " + e);
            return MatchVoice.NONE;
        }
    }

    /** @param now false for someone who is just logging off: they get it all back when they next join */
    public void release(UUID id, boolean now) {
        RuleSet s = set;
        if (s == null || !s.in.remove(id)) return;
        s.lastInside.remove(id);
        voice.remove(id, now);
        Player p = Bukkit.getPlayer(id);
        if (p == null) return;
        leaveTeam(p);
        Scoreboard board = s.boards.remove(id);
        if (board != null && now) p.setScoreboard(board);
        p.setWorldBorder(null);
        if (now) giveBack(p);
    }

    /** Everyone out, the world back as it was, rules off. */
    public void end() {
        RuleSet s = set;
        if (s == null) return;
        for (UUID id : List.copyOf(s.in)) release(id);
        set = null;
        removeTeam();
        changes.restoreAll();
    }

    /** Server stop, after the last match was cleaned up. */
    public void close() {
        changes.close();
    }

    /** Restores a player who still has a save on disk. True if they have nothing left to get back. */
    public boolean giveBack(Player p) {
        if (!saves.has(p.getUniqueId()) || playing(p.getUniqueId())) return !saves.has(p.getUniqueId());
        if (p.isDead()) p.spigot().respawn();
        if (p.isDead()) return false; // PlayerGuard tries again when they respawn
        try {
            saves.restore(p);
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't give " + p.getName() + " their things back. They are safe in "
                    + "plugins/PintlandMinigamesHub/players/" + p.getUniqueId() + ".yml", e);
            plugin.settings().messages().send(p, "restore-failed");
            return false;
        }
    }

    public boolean hasSave(UUID id) {
        return saves.has(id);
    }

    // ------------------------------------------------------------------ what games may do

    public boolean teleport(Player p, Location to) {
        RuleSet s = of(p);
        if (s == null) return false;
        if (s.edge && !s.area.contains(to)) return false;
        s.moving.add(p.getUniqueId());
        try {
            p.leaveVehicle();
            boolean ok = p.teleport(to);
            p.setFallDistance(0);
            return ok;
        } finally {
            s.moving.remove(p.getUniqueId());
        }
    }

    public void openMenu(Player p, Inventory menu) {
        RuleSet s = of(p);
        if (s == null) return;
        s.menus.add(menu);
        p.openInventory(menu);
    }

    public <T extends Entity> T track(T entity) {
        changes.track(entity);
        return entity;
    }

    // ------------------------------------------------------------------ no bumping into bystanders

    /**
     * Pushing happens in the players' own game client, which only looks at teams. Match players share one that
     * bumps into itself and nobody else. Anyone who already has a team keeps it.
     */
    private void joinTeam(Player p) {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        if (board.getEntryTeam(p.getName()) != null) return;
        Team t = board.getTeam(TEAM);
        if (t == null) {
            t = board.registerNewTeam(TEAM);
            t.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.FOR_OWN_TEAM);
        }
        t.addEntry(p.getName());
    }

    private static void leaveTeam(Player p) {
        Team t = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(TEAM);
        if (t != null) t.removeEntry(p.getName());
    }

    private static void removeTeam() {
        Team t = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(TEAM);
        if (t != null) t.unregister();
    }

    // ------------------------------------------------------------------ messages

    /** An action bar line, at most once a second per player. */
    void warn(Player p, String key, TagResolver... tags) {
        long now = System.currentTimeMillis();
        Long last = warned.get(p.getUniqueId());
        if (last != null && now - last < 1000) return;
        warned.put(p.getUniqueId(), now);
        plugin.settings().messages().actionBar(p, key, tags);
    }

}
