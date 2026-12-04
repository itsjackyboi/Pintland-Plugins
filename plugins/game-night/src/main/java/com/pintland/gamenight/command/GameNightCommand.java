package com.pintland.gamenight.command;

import com.pintland.gamenight.GameNightPlugin;
import com.pintland.gamenight.api.GameNightGame;
import com.pintland.gamenight.config.Settings;
import com.pintland.gamenight.session.Session;
import com.pintland.gamenight.stats.StatsStore;
import com.pintland.gamenight.world.City;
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

public final class GameNightCommand implements TabExecutor {

    private static final List<String> PLAYER = List.of("help", "join", "leave", "vote", "stats", "history", "status");
    private static final List<String> ADMIN = List.of("start", "stop", "skip", "next", "games", "cities",
            "sethub", "clearhub", "round", "reload");

    private final GameNightPlugin plugin;

    public GameNightCommand(GameNightPlugin plugin) {
        this.plugin = plugin;
    }

    private Session session() {
        return plugin.session();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && !sender.hasPermission("gamenight.admin")) {
            error(sender, "You don't have permission for that.");
            return true;
        }
        if (PLAYER.contains(sub) && !sub.equals("help") && !sender.hasPermission("gamenight.play")) {
            error(sender, "You don't have permission for that.");
            return true;
        }
        switch (sub) {
            case "join" -> {
                Player p = player(sender);
                if (p == null) return true;
                session().join(p);
                if (!session().active()) info(p, "Game Night hasn't started yet. You'll be in it when it does.");
            }
            case "leave" -> {
                Player p = player(sender);
                if (p != null) session().leave(p);
            }
            case "vote" -> {
                Player p = player(sender);
                if (p == null) return true;
                if (!session().queued(p.getUniqueId())) {
                    plugin.settings().messages().send(p, "not-joined");
                } else if (!session().openMenu(p)) {
                    plugin.settings().messages().send(p, "no-vote");
                }
            }
            case "stats" -> session().sendStandings(sender, args.length > 1 && args[1].equalsIgnoreCase("all") ? 100 : 10);
            case "history" -> history(sender);
            case "status" -> {
                info(sender, "Game Night status:");
                session().status().forEach(sender::sendMessage);
            }
            case "start" -> session().start(sender);
            case "stop" -> session().stop(sender);
            case "skip" -> {
                if (session().stopMatch("an admin skipped it", true)) return true;
                if (session().skipPending()) info(sender, "Skipped. A new vote opens shortly.");
                else error(sender, "There's no vote or match to skip.");
            }
            case "next" -> next(sender, args);
            case "games" -> games(sender);
            case "cities" -> cities(sender);
            case "sethub" -> {
                Player p = player(sender);
                if (p == null) return true;
                plugin.saveHub(p.getLocation());
                info(sender, "Hub set. Players come back here after every game.");
            }
            case "clearhub" -> {
                plugin.saveHub(null);
                info(sender, "Hub cleared. Players go back to where they were when each game was picked.");
            }
            case "round" -> round(sender, args);
            case "reload" -> {
                plugin.reloadSettings();
                info(sender, "Config reloaded.");
            }
            default -> help(sender, label);
        }
        return true;
    }

    private void next(CommandSender sender, String[] args) {
        if (args.length < 2) {
            String f = session().forcedNext();
            info(sender, f == null ? "Usage: /gn next <game|clear>. The next game skips the vote." : "Next game is forced to " + f + ".");
            return;
        }
        if (args[1].equalsIgnoreCase("clear")) {
            session().forceNext(null);
            info(sender, "The next game is voted on again.");
            return;
        }
        GameNightGame g = session().game(args[1]);
        if (g == null) {
            error(sender, "No game with id '" + args[1] + "'. See /gn games.");
            return;
        }
        session().forceNext(Session.id(g));
        info(sender, Session.name(g) + " will be the next game (no vote).");
    }

    private void games(CommandSender sender) {
        List<GameNightGame> games = session().games();
        if (games.isEmpty()) {
            error(sender, "No games are installed. Game plugins register themselves when they load.");
            return;
        }
        int players = Math.max(session().onlineQueue().size(), plugin.settings().minPlayers());
        info(sender, "Installed games (checked for " + players + " players):");
        for (GameNightGame g : games) {
            String why = session().whyNot(g, players);
            sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(Session.name(g), NamedTextColor.WHITE))
                    .append(Component.text(" (" + Session.id(g) + ") ", NamedTextColor.GRAY))
                    .append(why == null ? Component.text("ready", NamedTextColor.GREEN) : Component.text(why, NamedTextColor.RED)));
        }
    }

    private void cities(CommandSender sender) {
        List<Settings.CityConfig> configured = plugin.settings().cities();
        if (configured.isEmpty()) {
            error(sender, "No cities in config.yml.");
            return;
        }
        if (!plugin.regions().available()) error(sender, "WorldGuard isn't installed, so no city can be used.");
        info(sender, "Cities:");
        for (Settings.CityConfig c : configured) {
            City city = City.resolve(c, plugin.regions());
            sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(c.name(), NamedTextColor.WHITE))
                    .append(Component.text(" (" + c.id() + ", region " + c.region() + " in " + c.world() + ") ", NamedTextColor.GRAY))
                    .append(city != null
                            ? Component.text((int) city.bounds().getWidthX() + "x" + (int) city.bounds().getWidthZ(), NamedTextColor.GREEN)
                            : Component.text("region not found", NamedTextColor.RED)));
        }
    }

    private void round(CommandSender sender, String[] args) {
        String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (what) {
            case "end" -> {
                if (plugin.stats().gamesPlayed() == 0) {
                    error(sender, "No games have finished in this round yet.");
                } else if (!session().canEndRound()) {
                    error(sender, "Wait for the current game to finish (or /gn skip it) first.");
                } else {
                    session().startFinale();
                }
            }
            case "reset" -> {
                plugin.stats().resetRound();
                info(sender, "Round " + plugin.stats().round() + " was reset to 0 games.");
            }
            default -> info(sender, "Round " + plugin.stats().round() + ": " + plugin.stats().gamesPlayed() + "/"
                    + plugin.settings().gamesPerRound() + " games. /gn round end = crown the champion now, "
                    + "/gn round reset = throw this round's games away.");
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
        line(sender, label, "join", "join the queue for Game Night");
        line(sender, label, "leave", "leave the queue");
        line(sender, label, "vote", "reopen the vote menu");
        line(sender, label, "stats [all]", "this round's standings");
        line(sender, label, "history", "past round champions");
        line(sender, label, "status", "what's happening now");
        if (!sender.hasPermission("gamenight.admin")) return;
        line(sender, label, "start | stop", "start or end the session");
        line(sender, label, "skip", "cancel the current vote or match (not recorded)");
        line(sender, label, "next <game|clear>", "make the next game skip the vote");
        line(sender, label, "games | cities", "check installed games and city regions");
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
            if (sender.hasPermission("gamenight.admin")) options.addAll(ADMIN);
        } else if (args.length == 2 && sender.hasPermission("gamenight.admin")) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "next" -> {
                    options.add("clear");
                    for (GameNightGame g : session().games()) options.add(Session.id(g));
                }
                case "round" -> options.addAll(List.of("end", "reset"));
                default -> {}
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("stats")) {
            options.add("all");
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(last)).toList();
    }
}
