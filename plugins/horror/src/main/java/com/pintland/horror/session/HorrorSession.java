package com.pintland.horror.session;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.config.Messages;
import com.pintland.horror.roster.Role;
import com.pintland.horror.roster.RosterEntry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import com.pintland.horror.module.EndModule;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

/** Whether effects are on, and everything that only exists while they are. */
public final class HorrorSession implements Listener {

    private final HorrorPlugin plugin;
    private boolean active;
    private boolean ending;
    private long startedAt;
    private final Set<UUID> caught = new HashSet<>();
    private final Map<UUID, PlayerState> states = new HashMap<>();
    private BukkitTask threatTask;

    public HorrorSession(HorrorPlugin plugin) {
        this.plugin = plugin;
    }

    /** Switches effects on. Returns false if they were already on. */
    public boolean start(CommandSender admin) {
        if (active) {
            return false;
        }
        active = true;
        startedAt = System.currentTimeMillis();
        caught.clear();
        states.clear();

        Messages msg = plugin.messages();
        List<String> offline = new ArrayList<>();
        int survivors = 0;
        int killers = 0;
        for (RosterEntry e : plugin.roster().all()) {
            Player p = Bukkit.getPlayer(e.uuid());
            if (p == null) {
                offline.add(e.name());
                continue;
            }
            if (e.role() == Role.PLAYER) {
                survivors++;
                continue;
            }
            killers++;
        }

        startThreatTask();
        plugin.modules().startAll();
        msg.send(admin, "command.effects-on", Messages.tag("survivors", survivors), Messages.tag("killers", killers));
        boolean regen = !plugin.modules().isEnabled("no-natural-regen");
        msg.send(admin, "command.effects-on-regen", Messages.text("state",
                msg.raw(regen ? "command.regen-state-on" : "command.regen-state-off")));
        if (plugin.getConfig().getBoolean("modules.resource-pack", true) && !plugin.packs().missing().isEmpty()) {
            msg.send(admin, "command.effects-on-nopack", Messages.tag("names", String.join(", ", plugin.packs().missing())));
        }
        if (!offline.isEmpty()) {
            msg.send(admin, "command.effects-on-offline", Messages.tag("names", String.join(", ", offline)));
        }
        if (plugin.modules().isRunning("ambush-scares") && !plugin.traps().all().isEmpty()) {
            msg.send(admin, "command.effects-on-traps", Messages.tag("live", plugin.ambushModule().armedCount()),
                    Messages.tag("total", plugin.traps().all().size()));
        }
        return true;
    }

    /** Switches effects off. Returns false if they were already off. */
    public boolean stop() {
        if (!active) {
            return false;
        }
        plugin.modules().stopAll();
        if (threatTask != null) {
            threatTask.cancel();
            threatTask = null;
        }
        active = false;
        ending = false;
        caught.clear();
        states.clear();
        Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
        return true;
    }

    /** Re-applies config.yml to a running session: restarts the threat task and every module. */
    public void reload() {
        if (!active) {
            return;
        }
        plugin.modules().stopAll();
        threatTask.cancel();
        startThreatTask();
        plugin.modules().startAll();
    }

    private void startThreatTask() {
        int period = Math.max(1, plugin.getConfig().getInt("static.update-ticks", 5));
        plugin.threats().update(this);
        threatTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.threats().update(this), period, period);
    }

    public boolean isActive() {
        return active;
    }

    /** True while an end title is showing; no more catches happen. */
    public boolean isEnding() {
        return ending;
    }

    /** Ends the run: shows the end title (when that module is on), then switches effects off. */
    public void end(EndModule.Outcome outcome) {
        if (!active || ending) {
            return;
        }
        ending = true;
        if (plugin.modules().isRunning("end-titles")) {
            plugin.endModule().show(outcome);
        } else {
            stop();
        }
    }

    /**
     * The loss: every tagged survivor who is still online has been caught. Survivors who have
     * logged out do not count, so a disconnect can never keep a run alive forever.
     */
    public void checkLoss() {
        if (!active || ending || caught.isEmpty()) {
            return;
        }
        for (Player p : plugin.roster().online(Role.PLAYER)) {
            if (!caught.contains(p.getUniqueId())) {
                return;
            }
        }
        end(EndModule.Outcome.LOSS);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (active && plugin.roster().isSurvivor(event.getPlayer().getUniqueId())) {
            // Run after the player has actually left the online list.
            Bukkit.getScheduler().runTask(plugin, this::checkLoss);
        }
    }

    /** Wall-clock time effects went on (0 when off). */
    public long startedAtMillis() {
        return active ? startedAt : 0;
    }

    public long elapsedMillis() {
        return active ? System.currentTimeMillis() - startedAt : 0;
    }

    public PlayerState state(UUID uuid) {
        return states.computeIfAbsent(uuid, u -> new PlayerState(plugin.sanityRules().tuning().start()));
    }

    /** State for a player only if they already have some; does not create it. */
    public PlayerState peek(UUID uuid) {
        return states.get(uuid);
    }

    public boolean isCaught(UUID uuid) {
        return caught.contains(uuid);
    }

    public void markCaught(UUID uuid) {
        caught.add(uuid);
    }

    /** Tagged survivors who are online, not caught, alive and not spectating. */
    public List<Player> livingSurvivors() {
        List<Player> out = new ArrayList<>();
        for (Player p : plugin.roster().online(Role.PLAYER)) {
            if (!caught.contains(p.getUniqueId()) && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR) {
                out.add(p);
            }
        }
        return out;
    }

    /** Tagged killers who are online, alive and not spectating. */
    public List<Player> activeKillers() {
        List<Player> out = new ArrayList<>();
        for (Player p : plugin.roster().online(Role.KILLER)) {
            if (!p.isDead() && p.getGameMode() != GameMode.SPECTATOR) {
                out.add(p);
            }
        }
        return out;
    }
}
