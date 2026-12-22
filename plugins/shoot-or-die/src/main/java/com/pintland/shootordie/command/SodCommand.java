package com.pintland.shootordie.command;

import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.arena.Arena;
import com.pintland.shootordie.arena.Pos;
import com.pintland.shootordie.config.Messages;
import com.pintland.shootordie.game.GameState;
import com.pintland.shootordie.game.LeaveMode;
import com.pintland.shootordie.game.Match;
import com.pintland.shootordie.game.SupportItem;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.pintland.shootordie.config.Messages.text;

public final class SodCommand implements TabExecutor {

    private static final String ADMIN = "shootordie.admin";
    private static final String PLAY = "shootordie.play";
    private static final List<String> PLAYER_SUBS = List.of("help", "join", "leave", "list", "vote");
    private static final List<String> ADMIN_SUBS = List.of("create", "delete", "info", "setlobby", "setcenter",
            "addspawn", "clearspawns", "setborder", "start", "stop", "reload");

    private final ShootOrDiePlugin plugin;

    public SodCommand(ShootOrDiePlugin plugin) {
        this.plugin = plugin;
    }

    private Messages m() {
        return plugin.messages();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = ADMIN_SUBS.contains(sub);
        if (admin && !sender.hasPermission(ADMIN)) {
            m().send(sender, "no-permission");
            return true;
        }
        if (!admin && !sender.hasPermission(PLAY) && !sender.hasPermission(ADMIN)) {
            m().send(sender, "no-permission");
            return true;
        }
        switch (sub) {
            case "join" -> join(sender, args);
            case "leave" -> leave(sender);
            case "list" -> list(sender);
            case "vote" -> vote(sender, args);
            case "create" -> create(sender, args);
            case "delete" -> delete(sender, args);
            case "info" -> info(sender, args);
            case "setlobby", "setcenter", "addspawn" -> setPoint(sender, sub, args);
            case "clearspawns" -> clearSpawns(sender, args);
            case "setborder" -> setBorder(sender, args);
            case "start" -> start(sender, args);
            case "stop" -> stop(sender, args);
            case "reload" -> reload(sender);
            default -> help(sender);
        }
        return true;
    }

    private void help(CommandSender sender) {
        m().send(sender, "help");
        if (sender.hasPermission(ADMIN)) m().send(sender, "help-admin");
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player p) return p;
        m().send(sender, "players-only");
        return null;
    }

    private Arena arena(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /sod " + args[0] + " <arena>"));
            return null;
        }
        Arena a = plugin.arenas().arena(args[1]);
        if (a == null) m().send(sender, "unknown-arena", text("arena", args[1]));
        return a;
    }

    // ---------------------------------------------------------------- player commands

    private void join(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) return;
        Arena a = arena(sender, args);
        if (a == null) return;
        if (plugin.arenas().matchOf(p) != null) {
            m().send(p, "already-in-match");
            return;
        }
        String missing = a.missingSetup();
        if (missing != null) {
            m().send(p, "setup-incomplete", text("arena", a.name()), text("missing", missing));
            return;
        }
        Match match = plugin.arenas().match(a.name());
        if (match.state() != GameState.WAITING) {
            m().send(p, "match-running");
            return;
        }
        if (match.playerCount() >= plugin.settings().maxPlayers) {
            m().send(p, "arena-full");
            return;
        }
        match.join(p);
    }

    private void leave(CommandSender sender) {
        Player p = player(sender);
        if (p == null) return;
        Match match = plugin.arenas().matchOf(p);
        if (match == null) {
            m().send(p, "not-in-match");
            return;
        }
        if (match.hosted()) p.performCommand("minigames leave");
        else match.leave(p, LeaveMode.COMMAND);
    }

    private void list(CommandSender sender) {
        if (plugin.arenas().arenas().isEmpty()) {
            m().send(sender, "list-empty");
            return;
        }
        m().send(sender, "list-header");
        for (Arena a : plugin.arenas().arenas()) {
            Match match = plugin.arenas().match(a.name());
            m().send(sender, "list-entry", text("arena", a.name()),
                    Messages.comp("state", m().get("state-" + match.state().name().toLowerCase(Locale.ROOT))),
                    text("players", match.playerCount()), text("max", plugin.settings().maxPlayers));
        }
    }

    private void vote(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) return;
        Match match = plugin.arenas().matchOf(p);
        if (match == null) {
            m().send(p, "not-in-match");
            return;
        }
        if (args.length < 2) {
            if (match.isSpectator(p)) match.sendVoteMenu(p);
            else m().send(p, "vote-not-spectator");
            return;
        }
        SupportItem item = SupportItem.fromId(args[1]);
        if (item == null) {
            m().send(p, "vote-unknown-item", text("item", args[1]));
            return;
        }
        match.vote(p, item);
    }

    // ---------------------------------------------------------------- admin commands

    private void create(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) return;
        if (args.length < 2 || !args[1].matches("[A-Za-z0-9_-]{1,32}")) {
            sender.sendMessage(Component.text("Usage: /sod create <name>  (letters, numbers, _ and -)"));
            return;
        }
        if (plugin.arenas().arena(args[1]) != null) {
            m().send(sender, "arena-exists", text("arena", args[1]));
            return;
        }
        plugin.arenas().create(args[1], p.getWorld().getName());
        m().send(sender, "arena-created", text("arena", args[1]));
    }

    private boolean busy(CommandSender sender, Arena a) {
        Match match = plugin.arenas().match(a.name());
        if (match.state() != GameState.WAITING || match.playerCount() > 0) {
            m().send(sender, "arena-busy", text("arena", a.name()));
            return true;
        }
        return false;
    }

    private void delete(CommandSender sender, String[] args) {
        Arena a = arena(sender, args);
        if (a == null || busy(sender, a)) return;
        plugin.arenas().delete(a.name());
        m().send(sender, "arena-deleted", text("arena", a.name()));
    }

    private void info(CommandSender sender, String[] args) {
        Arena a = arena(sender, args);
        if (a == null) return;
        Match match = plugin.arenas().match(a.name());
        sender.sendMessage(Component.text("Arena " + a.name() + " (world " + a.worldName() + ")"));
        sender.sendMessage(Component.text(" state: " + match.state() + ", players: " + match.playerCount()));
        sender.sendMessage(Component.text(" lobby: " + fmt(a.lobby()) + ", center: " + fmt(a.center())));
        sender.sendMessage(Component.text(" spawns: " + a.spawns().size()));
        sender.sendMessage(Component.text(" border: " + (a.borderSize() == null
                ? "default " + plugin.settings().defaultBorderSize + " on center"
                : a.borderSize() + " at " + Math.round(a.borderX()) + ", " + Math.round(a.borderZ()))));
        String missing = a.missingSetup();
        sender.sendMessage(Component.text(missing == null ? " ready to play" : " missing: " + missing));
    }

    private static String fmt(Pos p) {
        return p == null ? "unset" : Math.round(p.x()) + ", " + Math.round(p.y()) + ", " + Math.round(p.z());
    }

    private void setPoint(CommandSender sender, String sub, String[] args) {
        Player p = player(sender);
        if (p == null) return;
        Arena a = arena(sender, args);
        if (a == null || busy(sender, a)) return;
        Location l = p.getLocation();
        switch (sub) {
            case "setlobby" -> {
                a.setLobby(Pos.of(l));
                m().send(p, "lobby-set", text("arena", a.name()));
            }
            case "setcenter" -> {
                // snap to the middle of the block so the beam/drop look centered
                Location c = new Location(l.getWorld(), l.getBlockX() + 0.5, l.getY(), l.getBlockZ() + 0.5, l.getYaw(), 0);
                a.setCenter(Pos.of(c));
                m().send(p, "center-set", text("arena", a.name()));
            }
            case "addspawn" -> {
                if (!l.getWorld().getName().equals(a.worldName())) {
                    m().send(p, "wrong-world", text("world", a.worldName()));
                    return;
                }
                a.addSpawn(Pos.of(l));
                m().send(p, "spawn-added", text("arena", a.name()), text("count", a.spawns().size()));
            }
            default -> {}
        }
        plugin.arenas().save();
    }

    private void clearSpawns(CommandSender sender, String[] args) {
        Arena a = arena(sender, args);
        if (a == null || busy(sender, a)) return;
        a.clearSpawns();
        plugin.arenas().save();
        m().send(sender, "spawns-cleared", text("arena", a.name()));
    }

    private void setBorder(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(Component.text("Usage: /sod setborder <arena> <size> [here]"));
            return;
        }
        Arena a = arena(sender, args);
        if (a == null || busy(sender, a)) return;
        double size;
        try {
            size = Double.parseDouble(args[2]);
        } catch (NumberFormatException e) {
            m().send(sender, "invalid-number", text("value", args[2]));
            return;
        }
        if (size < 4 || size > 10000) {
            m().send(sender, "invalid-number", text("value", args[2]));
            return;
        }
        double x, z;
        if (args.length >= 4 && args[3].equalsIgnoreCase("here")) {
            Player p = player(sender);
            if (p == null) return;
            if (!p.getWorld().getName().equals(a.worldName())) {
                m().send(p, "wrong-world", text("world", a.worldName()));
                return;
            }
            x = p.getLocation().getBlockX() + 0.5;
            z = p.getLocation().getBlockZ() + 0.5;
        } else {
            if (a.center() == null) {
                m().send(sender, "border-needs-center");
                return;
            }
            x = a.center().x();
            z = a.center().z();
        }
        a.setBorder(x, z, size);
        plugin.arenas().save();
        m().send(sender, "border-set", text("arena", a.name()), text("size", size), text("x", Math.round(x)), text("z", Math.round(z)));
        if (a.center() != null) {
            double half = size / 2;
            if (Math.abs(a.center().x() - x) > half - 1 || Math.abs(a.center().z() - z) > half - 1) {
                m().send(sender, "border-center-outside");
            }
        }
    }

    private void start(CommandSender sender, String[] args) {
        Arena a = arena(sender, args);
        if (a == null) return;
        Match match = plugin.arenas().match(a.name());
        String err = match.start(true);
        if (err != null) {
            m().send(sender, err, text("arena", a.name()), text("missing", String.valueOf(a.missingSetup())));
        } else {
            m().send(sender, "started", text("arena", a.name()));
        }
    }

    private void stop(CommandSender sender, String[] args) {
        Arena a = arena(sender, args);
        if (a == null) return;
        Match match = plugin.arenas().match(a.name());
        if (match.playerCount() == 0 && match.state() == GameState.WAITING) {
            m().send(sender, "not-running");
            return;
        }
        match.forceStop(true);
        m().send(sender, "stopped", text("arena", a.name()));
    }

    private void reload(CommandSender sender) {
        boolean arenasToo = !plugin.arenas().anyBusy();
        plugin.reloadAll(arenasToo);
        m().send(sender, arenasToo ? "reloaded" : "reloaded-config-only");
    }

    // ---------------------------------------------------------------- tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(PLAYER_SUBS);
            if (sender.hasPermission(ADMIN)) out.addAll(ADMIN_SUBS);
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("vote")) {
                for (SupportItem item : plugin.settings().enabledItems()) out.add(item.id);
            } else if (!sub.equals("leave") && !sub.equals("list") && !sub.equals("reload") && !sub.equals("help")
                    && !sub.equals("create")) {
                out.addAll(plugin.arenas().arenaNames());
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("setborder")) {
            out.addAll(List.of("40", "60", "80"));
        } else if (args.length == 4 && args[0].equalsIgnoreCase("setborder")) {
            out.add("here");
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
