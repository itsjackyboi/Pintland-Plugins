package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.MinigameTowns;
import com.pintland.minigameshub.kit.Texts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /pubcrawl: the comfort setting for everyone, and the pubs for admins. */
final class PubCommand implements TabExecutor {

    private static final int LONGEST_NAME = 32;

    private final Plugin plugin;
    private final PubList pubs;
    private final PubCrawl game;
    private final Comfort comfort;
    private final Texts texts;

    PubCommand(Plugin plugin, PubList pubs, PubCrawl game, Comfort comfort, Texts texts) {
        this.plugin = plugin;
        this.pubs = pubs;
        this.game = game;
        this.comfort = comfort;
        this.texts = texts;
    }

    static Component warn(String line) {
        return Component.text(line, NamedTextColor.RED);
    }

    private static Component ok(String line) {
        return Component.text(line, NamedTextColor.GREEN);
    }

    private static Component info(String line) {
        return Component.text(line, NamedTextColor.GRAY);
    }

    @Override
    public boolean onCommand(CommandSender to, Command command, String label, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (what.equals("comfort")) {
            if (to instanceof Player p) texts.send(p, comfort.toggle(p) ? "comfort-on" : "comfort-off");
            else to.sendMessage(warn("Only for players."));
            return true;
        }
        if (!to.hasPermission(PubList.ADMIN)) {
            to.sendMessage(info("/pubcrawl comfort swaps the wobbly view for a few more stumbles."));
            return true;
        }
        String name = args.length < 3 ? "" : String.join(" ", Arrays.copyOfRange(args, 2, args.length)).trim();
        switch (what) {
            case "add" -> add(to, args, name);
            case "list" -> list(to, args.length > 1 ? args[1] : null);
            case "remove", "tp" -> {
                Pub pub = args.length < 3 ? null : pubs.get(args[1], name);
                if (pub == null) to.sendMessage(warn(args.length < 3 ? "/pubcrawl " + what + " <town> <name>"
                        : "There's no pub called " + name + " in " + args[1] + ". See /pubcrawl list."));
                else if (what.equals("tp")) visit(to, pub);
                else if (pubs.remove(pub)) to.sendMessage(ok("Removed " + pub.name() + "."));
                else to.sendMessage(warn("Removed for now, but pubs.yml couldn't be saved. See the console."));
            }
            default -> {
                to.sendMessage(info("/pubcrawl add <town> <name>: save a pub where you stand"));
                to.sendMessage(info("/pubcrawl list [town], /pubcrawl remove <town> <name>, /pubcrawl tp <town> <name>"));
                to.sendMessage(info("/pubcrawl comfort: no wobbly view for you, some more stumbles instead"));
            }
        }
        return true;
    }

    private void add(CommandSender to, String[] args, String name) {
        if (!(to instanceof Player p)) {
            to.sendMessage(warn("Stand in the pub and use it there."));
            return;
        }
        if (name.isEmpty()) {
            to.sendMessage(warn("/pubcrawl add <town> <name>"));
            return;
        }
        MinigameTown town = town(args[1]);
        if (town == null) {
            to.sendMessage(warn("There's no town '" + args[1] + "'. Towns: " + String.join(", ", towns().stream().map(MinigameTown::id).toList())));
            return;
        }
        if (name.length() > LONGEST_NAME) {
            to.sendMessage(warn("That name is too long (" + LONGEST_NAME + " letters at most)."));
            return;
        }
        Location at = p.getLocation();
        if (!at.getWorld().equals(town.world()) || !town.bounds().contains(at.toVector())) {
            to.sendMessage(warn("You're not in " + town.displayName() + "."));
            return;
        }
        String why = Pub.problem(at);
        if (why != null) {
            to.sendMessage(warn("Not here: " + why + "."));
            return;
        }
        Pub pub = Pub.at(town.id(), name, at);
        double apart = 2 * game.settings().reach() + 1;
        for (Pub o : pubs.in(town.id())) {
            Location l = o.location();
            if (!o.key().equals(pub.key()) && l != null && l.getWorld().equals(at.getWorld()) && l.distance(at) < apart) {
                to.sendMessage(warn("That's too close to " + o.name() + "."));
                return;
            }
        }
        boolean moved = pubs.get(town.id(), name) != null;
        if (!pubs.put(pub)) {
            to.sendMessage(warn("It works for now, but pubs.yml couldn't be saved. See the console."));
            return;
        }
        int count = pubs.in(town.id()).size(), need = game.settings().fewestPubs();
        to.sendMessage(ok((moved ? "Moved " : "Added ") + name + ". " + town.displayName() + " has " + count + (count == 1 ? " pub" : " pubs")
                + (count < need ? ", and needs " + need + " for a race." : ".")));
        tellIfLeftOut(to, town, pub);
    }

    private void tellIfLeftOut(CommandSender to, MinigameTown town, Pub pub) {
        if (pubs.problem(pub) == null && !pubs.usable(town).contains(pub)) {
            to.sendMessage(warn("It's too far from the other pubs to be in the same race: the play area is a square inside the town."));
        }
    }

    private void list(CommandSender to, String only) {
        List<Pub> all = only == null ? pubs.all() : pubs.in(only);
        if (all.isEmpty()) {
            to.sendMessage(info("No pubs yet. Stand in one and use /pubcrawl add <town> <name>."));
            return;
        }
        for (String id : all.stream().map(Pub::town).distinct().sorted().toList()) {
            MinigameTown town = town(id);
            to.sendMessage(Component.text(town == null ? id + " (not in the hub's list of towns)" : town.displayName() + " (" + id + ")", NamedTextColor.GOLD));
            List<Pub> here = pubs.in(id);
            for (Pub p : here) if (p.location() != null) pubs.check(p);
            List<Pub> usable = town == null ? List.of() : pubs.usable(town);
            for (Pub p : here) {
                String why = pubs.problem(p);
                if (why == null && town != null && !usable.contains(p)) why = "too far from the others, or outside the town";
                Component line = Component.text("  " + p.name(), NamedTextColor.WHITE)
                        .append(info("  " + Math.round(p.x()) + " " + Math.round(p.y()) + " " + Math.round(p.z())));
                to.sendMessage(why == null ? line : line.append(warn("  skipped: " + why)));
            }
            int need = game.settings().fewestPubs();
            if (town != null && usable.size() < need) to.sendMessage(warn("  Not offered: a race needs " + need + " pubs that can be used."));
        }
    }

    private void visit(CommandSender to, Pub pub) {
        if (!(to instanceof Player p)) {
            to.sendMessage(warn("Only for players."));
        } else if (game.isRacing(p)) {
            to.sendMessage(warn("Not during a race."));
        } else if (pub.location() == null) {
            to.sendMessage(warn("Its world isn't loaded."));
        } else {
            p.teleportAsync(pub.location());
        }
    }

    private List<MinigameTown> towns() {
        MinigameTowns towns = plugin.getServer().getServicesManager().load(MinigameTowns.class);
        return towns == null ? List.of() : towns.all();
    }

    private MinigameTown town(String id) {
        for (MinigameTown t : towns()) if (t.id().equalsIgnoreCase(id)) return t;
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender to, Command command, String label, String[] args) {
        boolean admin = to.hasPermission(PubList.ADMIN);
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.add("comfort");
            if (admin) options.addAll(List.of("add", "list", "remove", "tp"));
        } else if (admin && args.length == 2 && !args[0].equalsIgnoreCase("comfort")) {
            towns().forEach(t -> options.add(t.id()));
        } else if (admin && args.length == 3 && !args[0].equalsIgnoreCase("list")) {
            pubs.in(args[1]).forEach(p -> options.add(p.name()));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
