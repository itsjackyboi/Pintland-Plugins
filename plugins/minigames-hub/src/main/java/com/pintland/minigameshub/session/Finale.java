package com.pintland.minigameshub.session;

import com.pintland.minigameshub.MinigamesHubPlugin;
import com.pintland.minigameshub.config.Messages;
import com.pintland.minigameshub.stats.StatsStore;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.ToIntFunction;
import java.util.logging.Level;

import static com.pintland.minigameshub.config.Messages.tag;

/** The end of a round: crowns the champion, names most kills and most deaths, and starts the next round. */
final class Finale {

    private Finale() {}

    static void run(MinigamesHubPlugin plugin, Collection<Player> watching) {
        StatsStore stats = plugin.stats();
        Messages m = plugin.settings().messages();
        List<StatsStore.Line> lines = stats.standings();
        List<StatsStore.Line> champions = new ArrayList<>();
        if (!lines.isEmpty() && lines.getFirst().wins() > 0) {
            StatsStore.Line best = lines.getFirst();
            for (StatsStore.Line l : lines) {
                if (l.wins() == best.wins() && l.kills() == best.kills() && l.deaths() == best.deaths()) champions.add(l);
            }
        }
        List<StatsStore.Line> killers = top(lines, StatsStore.Line::kills);
        List<StatsStore.Line> deaths = top(lines, StatsStore.Line::deaths);
        int round = stats.round(), games = stats.gamesPlayed();
        Set<UUID> participants = new LinkedHashSet<>();
        for (StatsStore.GameResult r : stats.games()) participants.addAll(r.players());
        stats.finishRound(champions, killers, deaths);

        String champNames = joinNames(champions);
        Component nobody = m.get("round-broadcast-nobody");
        var server = Bukkit.getServer();
        server.sendMessage(Component.empty());
        server.sendMessage(m.get("round-broadcast-header", tag("round", round), tag("games", games)));
        server.sendMessage(champions.isEmpty()
                ? m.get("round-broadcast-champion", tag("champions", nobody), tag("wins", 0))
                : m.get("round-broadcast-champion", tag("champions", champNames), tag("wins", champions.getFirst().wins())));
        server.sendMessage(m.get("round-broadcast-kills",
                killers.isEmpty() ? tag("players", nobody) : tag("players", joinNames(killers)),
                tag("count", killers.isEmpty() ? 0 : killers.getFirst().kills())));
        server.sendMessage(m.get("round-broadcast-deaths",
                deaths.isEmpty() ? tag("players", nobody) : tag("players", joinNames(deaths)),
                tag("count", deaths.isEmpty() ? 0 : deaths.getFirst().deaths())));
        server.sendMessage(Component.empty());

        Set<Player> audience = new LinkedHashSet<>(watching);
        for (UUID id : participants) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) audience.add(p);
        }
        Audience all = Audience.audience(audience);
        if (champions.isEmpty()) {
            m.title(all, "round-none-title", null, 10, 80, 20, tag("round", round));
        } else {
            m.title(all, "round-title", "round-subtitle", 10, 100, 20, tag("round", round), tag("champions", champNames));
        }
        for (Player p : audience) p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        fireworks(plugin, champions);
        for (StatsStore.Line c : champions) {
            for (String cmd : plugin.settings().championCommands()) {
                try {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{player}", c.name()));
                } catch (Throwable t) {
                    plugin.getLogger().log(Level.WARNING, "Champion command failed: " + cmd, t);
                }
            }
        }
        plugin.getLogger().info("Round " + round + " finished. Champion(s): " + (champions.isEmpty() ? "none" : champNames));
    }

    private static List<StatsStore.Line> top(List<StatsStore.Line> lines, ToIntFunction<StatsStore.Line> f) {
        int best = lines.stream().mapToInt(f).max().orElse(0);
        return best == 0 ? List.of() : lines.stream().filter(l -> f.applyAsInt(l) == best).toList();
    }

    private static String joinNames(List<StatsStore.Line> lines) {
        return String.join(", ", lines.stream().map(StatsStore.Line::name).toList());
    }

    /** Over each online champion (and the hub) for a few seconds. */
    private static void fireworks(MinigamesHubPlugin plugin, List<StatsStore.Line> champions) {
        List<UUID> ids = champions.stream().map(StatsStore.Line::id).toList();
        for (int i = 0; i < 6; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (UUID id : ids) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && !p.isDead()) firework(p.getLocation());
                }
                Location hub = plugin.settings().hub();
                if (hub != null && hub.isWorldLoaded()) firework(hub);
            }, i * 10L);
        }
    }

    private static void firework(Location at) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location l = at.clone().add(r.nextDouble(-2, 2), 1, r.nextDouble(-2, 2));
        Color[] colors = {Color.PURPLE, Color.AQUA, Color.LIME, Color.YELLOW, Color.ORANGE, Color.FUCHSIA};
        l.getWorld().spawn(l, Firework.class, fw -> {
            var meta = fw.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.values()[r.nextInt(FireworkEffect.Type.values().length)])
                    .withColor(colors[r.nextInt(colors.length)], colors[r.nextInt(colors.length)])
                    .withFade(Color.WHITE).trail(true).flicker(r.nextBoolean()).build());
            meta.setPower(1);
            fw.setFireworkMeta(meta);
        });
    }
}
