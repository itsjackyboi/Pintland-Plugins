package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.config.Messages;
import com.pintland.horror.roster.Role;
import com.pintland.horror.session.SurvivorCaughtEvent;
import com.pintland.horror.util.Sounds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;

/**
 * Being caught should be felt by everyone still playing: a muffled scream at the spot for every
 * remaining survivor (sanity loss for those nearby is in SanityModule), and the dead get one
 * ability, a knock the living can hear.
 */
public final class LossModule extends ListenerModule {

    private final Sounds sounds;
    private final Map<UUID, Long> lastKnock = new HashMap<>();
    private int lastLine = -1;

    public LossModule(HorrorPlugin plugin, Sounds sounds) {
        super(plugin);
        this.sounds = sounds;
    }

    @Override
    public String key() {
        return "loss-effects";
    }

    @Override
    protected void onStop() {
        lastKnock.clear();
    }

    @EventHandler
    public void onCatch(SurvivorCaughtEvent event) {
        for (Player p : plugin.session().livingSurvivors()) {
            if (p != event.victim() && p.getWorld().equals(event.location().getWorld())) {
                screamFor(p, event.location());
            }
        }
        ConfigurationSection announce = plugin.getConfig().getConfigurationSection("loss.announce");
        if (announce != null && announce.getBoolean("enabled", true)) {
            String victim = event.victim().getName();
            later(announce.getInt("delay-ticks", 60), () -> announce(victim));
        }
        UUID ghost = event.victim().getUniqueId();
        later(plugin.getConfig().getInt("catch.sequence-ticks", 40) + 20L, () -> {
            Player p = Bukkit.getPlayer(ghost);
            if (p != null && plugin.session().isCaught(ghost)) {
                plugin.messages().actionBar(p, "ghost.hint");
            }
        });
    }

    /**
     * The catch announcement in chat: one random line from catch-announce.lines (never the same one
     * twice in a row), then how many survivors are left. Sent once the victim's scare is over, so it
     * lands in the quiet after the scream rather than on top of it.
     */
    private void announce(String victim) {
        if (!plugin.session().isActive()) {
            return;
        }
        List<String> lines = plugin.messages().rawList("catch-announce.lines");
        if (lines.isEmpty()) {
            return;
        }
        int pick = ThreadLocalRandom.current().nextInt(lines.size());
        if (pick == lastLine && lines.size() > 1) {
            pick = (pick + 1 + ThreadLocalRandom.current().nextInt(lines.size() - 1)) % lines.size();
        }
        lastLine = pick;

        int left = plugin.session().livingSurvivors().size();
        List<String> words = plugin.messages().rawList("catch-announce.number-words");
        String count = left < words.size() ? words.get(left) : String.valueOf(left);
        String countKey = left == 0 ? "catch-announce.none-remain"
                : left == 1 ? "catch-announce.one-remains" : "catch-announce.remaining";

        Component line = plugin.messages().parse(lines.get(pick), Messages.tag("player", victim));
        for (Audience to : announceAudience()) {
            to.sendMessage(line);
            plugin.messages().send(to, countKey, Messages.tag("count", count));
        }
    }

    /** loss.announce.audience: "everyone" on the server, or (default) tagged players plus admins. */
    private Set<Audience> announceAudience() {
        Set<Audience> out = new LinkedHashSet<>();
        if ("everyone".equalsIgnoreCase(plugin.getConfig().getString("loss.announce.audience", "tagged"))) {
            out.addAll(Bukkit.getOnlinePlayers());
        } else {
            out.addAll(plugin.roster().online(Role.PLAYER));
            out.addAll(plugin.roster().online(Role.KILLER));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission("horror.admin")) {
                    out.add(p);
                }
            }
        }
        out.add(Bukkit.getConsoleSender());
        return out;
    }

    /** A caught player's knock: plays at their spot for everyone still alive, on a cooldown. */
    public void knock(Player ghost) {
        long now = System.currentTimeMillis();
        long cooldown = (long) (plugin.getConfig().getDouble("loss.knock-cooldown-seconds", 45) * 1000);
        Long last = lastKnock.get(ghost.getUniqueId());
        if (last != null && now - last < cooldown) {
            long left = (cooldown - (now - last) + 999) / 1000;
            plugin.messages().actionBar(ghost, "ghost.cooldown", Messages.tag("seconds", left));
            return;
        }
        lastKnock.put(ghost.getUniqueId(), now);
        List<Player> living = new ArrayList<>(plugin.session().livingSurvivors());
        for (Player k : plugin.roster().online(Role.KILLER)) {
            living.add(k);
        }
        for (Player p : living) {
            if (p.getWorld().equals(ghost.getWorld())) {
                knockFor(p, ghost.getLocation());
            }
        }
        plugin.messages().actionBar(ghost, "ghost.knocked");
    }

    /** The muffled catch scream from `at`, as one listener hears it. */
    public void screamFor(Player listener, Location at) {
        sounds.playAt(listener, at, "catch-scream", plugin.getConfig().getDouble("loss.scream-volume", 4.0),
                plugin.getConfig().getDouble("loss.scream-pitch", 0.7));
    }

    /** The ghost knock from `at`, as one listener hears it. */
    public void knockFor(Player listener, Location at) {
        sounds.playAt(listener, at, "ghost-knock", plugin.getConfig().getDouble("loss.knock-volume", 1.5), 1.0);
    }
}
