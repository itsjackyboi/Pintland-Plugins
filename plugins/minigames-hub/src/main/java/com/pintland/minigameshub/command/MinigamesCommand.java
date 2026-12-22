package com.pintland.minigameshub.command;

import com.pintland.minigameshub.MinigamesHubPlugin;
import com.pintland.minigameshub.area.TownShape;
import com.pintland.minigameshub.config.Settings;
import com.pintland.minigameshub.games.GameRegistry;
import com.pintland.minigameshub.games.GamesMenu;
import com.pintland.minigameshub.session.Session;
import com.pintland.minigameshub.stats.StatsStore;
import com.pintland.minigameshub.world.Arenas;
import com.pintland.minigameshub.world.City;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

public final class MinigamesCommand implements TabExecutor {

    private static final List<String> PLAYER = List.of("help", "start", "join", "leave", "vote", "stats", "history", "status");
    private static final List<String> ADMIN = List.of("stop", "skip", "next", "games", "test", "towns", "cities",
            "sethub", "clearhub", "round", "reload");

    private final MinigamesHubPlugin plugin;

    public MinigamesCommand(MinigamesHubPlugin plugin) {
        this.plugin = plugin;
    }

    private Session session() {
        return plugin.session();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && !sender.hasPermission("minigames.admin")) {
            error(sender, "You don't have permission for that.");
            return true;
        }
        if (PLAYER.contains(sub) && !sub.equals("help") && !sender.hasPermission("minigames.play")) {
            error(sender, "You don't have permission for that.");
            return true;
        }
        switch (sub) {
            case "join" -> {
                Player p = player(sender);
                if (p != null) session().join(p);
            }
            case "leave" -> {
                Player p = player(sender);
                if (p != null) session().leave(p);
            }
            case "vote" -> {
                Player p = player(sender);
                if (p == null) return true;
                if (!session().isMember(p.getUniqueId())) {
                    plugin.settings().messages().send(p, "not-joined");
                } else if (!session().openMenu(p)) {
                    plugin.settings().messages().send(p, "no-vote");
                }
            }
            case "stats" -> session().sendStandings(sender, args.length > 1 && args[1].equalsIgnoreCase("all") ? 100 : 10);
            case "history" -> history(sender);
            case "status" -> {
                info(sender, "Status:");
                session().status().forEach(sender::sendMessage);
            }
            case "start" -> session().start(sender);
            case "stop" -> session().stop(sender);
            case "skip" -> {
                if (session().skip()) info(sender, "Skipped. A new vote opens shortly.");
                else error(sender, "There's no vote or match to skip.");
            }
            case "next" -> next(sender, args);
            case "games" -> {
                if (sender instanceof Player p) p.openInventory(new GamesMenu(plugin).getInventory());
                else games(sender);
            }
            case "test" -> {
                Player p = player(sender);
                if (p == null) return true;
                String problem = args.length < 2 ? "Usage: /minigames test <game> [town|wild]"
                        : session().test(p, args[1], args.length > 2 ? args[2] : null);
                if (problem != null) error(p, problem);
            }
            case "towns", "cities" -> cities(sender);
            case "sethub" -> {
                Player p = player(sender);
                if (p == null) return true;
                plugin.saveHub(p.getLocation());
                info(sender, "Hub set. Players come back here after every game.");
            }
            case "clearhub" -> {
                plugin.saveHub(null);
                info(sender, "Hub cleared. Players go back to where they were before the session.");
            }
            case "round" -> round(sender, args);
            case "reload" -> {
                plugin.reloadSettings();
                plugin.session().reloaded();
                info(sender, "Config reloaded.");
            }
            default -> help(sender, label);
        }
        return true;
    }

    private void next(CommandSender sender, String[] args) {
        if (args.length < 2) {
            String f = session().forcedNext();
            info(sender, f == null ? "Usage: /minigames next <game|clear>. The next game skips the vote." : "Next game is forced to " + f + ".");
            return;
        }
        if (args[1].equalsIgnoreCase("clear")) {
            session().forceNext(null);
            info(sender, "The next game is voted on again.");
            return;
        }
        GameRegistry.Installed g = plugin.games().get(args[1]);
        if (g == null) {
            error(sender, "No game with id '" + args[1] + "'. See /minigames games.");
            return;
        }
        session().forceNext(g.id());
        info(sender, g.name() + " will be the next game (no vote).");
    }

    private void games(CommandSender sender) {
        List<GameRegistry.Installed> games = plugin.games().installed();
        info(sender, games.isEmpty() ? "No games are installed. A game plugin adds itself when it loads." : "Installed games:");
        for (GameRegistry.Installed g : games) {
            String why = session().whyNot(g, Math.max(g.minPlayers(), plugin.settings().minPlayers()));
            if (plugin.games().offReason(g.id()) != null) why = plugin.games().offReason(g.id());
            sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(g.name(), NamedTextColor.WHITE))
                    .append(Component.text(" (" + g.id() + ", from " + g.plugin().getName() + ") ", NamedTextColor.GRAY))
                    .append(why == null ? Component.text("ready", NamedTextColor.GREEN) : Component.text(why, NamedTextColor.RED)));
        }
        for (GameRegistry.Refused r : plugin.games().refused()) {
            sender.sendMessage(Component.text(" - " + r.what() + " from " + r.plugin().getName() + " was refused: " + r.why(), NamedTextColor.RED));
        }
    }

    /** The drawn play areas: which are on, for which games, and what stands in the way. */
    private void playAreas(CommandSender sender, List<City> areas) {
        info(sender, "Play areas, drawn with the Region Tool (the towns in config.yml aren't used):");
        for (City c : areas) {
            String size = (int) c.bounds().getWidthX() + "x" + (int) c.bounds().getWidthZ() + ", " + c.columns() + " blocks of ground";
            Component state;
            if (!c.enabled()) state = Component.text("switched off", NamedTextColor.GRAY);
            else if (!c.usable()) state = Component.text("its world isn't loaded", NamedTextColor.RED);
            else if (c.ticked() == null) state = Component.text(size + ", every game it's big enough for", NamedTextColor.GREEN);
            else if (c.ticked().isEmpty()) state = Component.text("no game is ticked", NamedTextColor.YELLOW);
            else state = Component.text(size + ", for " + String.join(", ", new TreeSet<>(c.ticked())), NamedTextColor.GREEN);
            sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(c.displayName(), NamedTextColor.WHITE))
                    .append(Component.text(" (" + c.id() + (c.town() == null ? "" : c.fullTown() ? ", all of " + c.town() : ", in " + c.town()) + ") ", NamedTextColor.GRAY))
                    .append(state));
        }
    }

    private void cities(CommandSender sender) {
        List<City> drawn = Arenas.all(plugin.getLogger());
        if (drawn != null) {
            playAreas(sender, drawn);
            return;
        }
        List<Settings.CityConfig> configured = plugin.settings().cities();
        if (configured.isEmpty()) {
            error(sender, "No towns in config.yml.");
            return;
        }
        if (!plugin.regions().available()) error(sender, "WorldGuard isn't installed, so no town can be used.");
        info(sender, "Towns:");
        for (Settings.CityConfig c : configured) {
            City city = City.resolve(c, plugin.regions());
            sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(c.name(), NamedTextColor.WHITE))
                    .append(Component.text(" (" + c.id() + ", region " + c.region() + " in " + c.world() + ") ", NamedTextColor.GRAY))
                    .append(city != null ? Component.text(room(city), NamedTextColor.GREEN) : Component.text("region not found", NamedTextColor.RED)));
        }
    }

    private static String room(City city) {
        TownShape.Square sq = city.square(3000);
        return (int) city.bounds().getWidthX() + "x" + (int) city.bounds().getWidthZ() + ", play area up to "
                + (sq == null ? "nothing" : sq.size() + "x" + sq.size()) + ", height " + (int) city.bounds().getMinY() + " to "
                + ((int) city.bounds().getMaxY() - 1);
    }

    private void round(CommandSender sender, String[] args) {
        String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (what) {
            case "end" -> {
                if (plugin.stats().gamesPlayed() == 0) {
                    error(sender, "No games have finished in this round yet.");
                } else if (!session().endRound()) {
                    error(sender, "Wait for the current game to finish (or skip it) first.");
                }
            }
            case "reset" -> {
                plugin.stats().resetRound();
                info(sender, "Round " + plugin.stats().round() + " was reset to 0 games.");
            }
            default -> info(sender, "Round " + plugin.stats().round() + ": " + plugin.stats().gamesPlayed() + "/"
                    + plugin.settings().gamesPerRound() + " games. /minigames round end = crown the champion now, "
                    + "/minigames round reset = throw this round's games away.");
        }
    }

    private void history(CommandSender sender) {
        List<StatsStore.RoundSummary> h = plugin.stats().history();
        if (h.isEmpty()) {
            info(sender, "No round has finished yet.");
            return;
        }
        info(sender, "Past rounds:");
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd");
        for (int i = h.size() - 1; i >= Math.max(0, h.size() - 10); i--) {
            StatsStore.RoundSummary s = h.get(i);
            String champ = s.champions().isEmpty() ? "nobody" : String.join(", ", s.champions()) + " (" + s.wins() + "W)";
            String kills = s.topKillers().isEmpty() ? "-" : String.join(", ", s.topKillers()) + " (" + s.kills() + ")";
            String deaths = s.mostDeaths().isEmpty() ? "-" : String.join(", ", s.mostDeaths()) + " (" + s.deaths() + ")";
            sender.sendMessage(Component.text(" Round " + s.round() + " ", NamedTextColor.GOLD)
                    .append(Component.text(date.format(new Date(s.finished())) + " ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("Champion: " + champ, NamedTextColor.WHITE))
                    .append(Component.text(" · Kills: " + kills + " · Deaths: " + deaths, NamedTextColor.GRAY)));
        }
    }

    private void help(CommandSender sender, String label) {
        info(sender, "Commands:");
        line(sender, label, "start", "start a session of minigames");
        line(sender, label, "join | leave", "join or leave, also in the middle of a match");
        line(sender, label, "vote", "reopen the vote");
        line(sender, label, "stats [all]", "this round's standings");
        line(sender, label, "history", "past round champions");
        line(sender, label, "status", "what's happening now");
        if (!sender.hasPermission("minigames.admin")) return;
        line(sender, label, "stop", "end the session");
        line(sender, label, "skip", "cancel the current vote or match (not recorded)");
        line(sender, label, "games", "see every installed game and switch them on or off");
        line(sender, label, "test <game> [town|wild]", "try a game on your own");
        line(sender, label, "next <game|clear>", "make the next game skip the vote");
        line(sender, label, "towns", "check the towns in config.yml");
        line(sender, label, "sethub | clearhub", "where players return after each game");
        line(sender, label, "round [end|reset]", "crown the champion now, or wipe this round");
        line(sender, label, "reload", "reload config.yml");
    }

    private static void line(CommandSender to, String label, String cmd, String what) {
        to.sendMessage(Component.text(" /" + label + " " + cmd, NamedTextColor.WHITE)
                .append(Component.text(" - " + what, NamedTextColor.GRAY)));
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player p) return p;
        error(sender, "Only players can do that.");
        return null;
    }

    private void info(CommandSender to, String text) {
        to.sendMessage(plugin.settings().messages().get("prefix").append(Component.text(text, NamedTextColor.GRAY)));
    }

    private void error(CommandSender to, String text) {
        to.sendMessage(plugin.settings().messages().get("prefix").append(Component.text(text, NamedTextColor.RED)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(PLAYER);
            if (sender.hasPermission("minigames.admin")) options.addAll(ADMIN);
        } else if (args.length == 2 && sender.hasPermission("minigames.admin")) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "next" -> {
                    options.add("clear");
                    for (GameRegistry.Installed g : plugin.games().installed()) options.add(g.id());
                }
                case "test" -> {
                    for (GameRegistry.Installed g : plugin.games().installed()) options.add(g.id());
                }
                case "round" -> options.addAll(List.of("end", "reset"));
                default -> {}
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("test") && sender.hasPermission("minigames.admin")) {
            options.add("wild");
            for (City c : session().towns()) options.add(c.id());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("stats")) {
            options.add("all");
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(last)).toList();
    }
}
