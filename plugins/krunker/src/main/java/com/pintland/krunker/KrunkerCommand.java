package com.pintland.krunker;

import com.pintland.krunker.place.TownSpots;
import com.pintland.krunker.rules.ModeCatalog;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Style;
import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.MinigameTowns;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import static com.pintland.minigameshub.kit.Texts.tag;

/** /krunker class, and for admins: test, reload, setup. */
final class KrunkerCommand implements TabExecutor {

    private static final String ADMIN = "krunker.admin";

    private final KrunkerPlugin plugin;

    KrunkerCommand(KrunkerPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission(ADMIN);
        if (what.equals("class")) {
            if (!(sender instanceof Player p) || !plugin.game().openClasses(p)) say(sender, "no-class-now");
        } else if (!admin) {
            say(sender, "help");
        } else if (what.equals("reload")) {
            List<String> problems = plugin.reload();
            plugin.register();
            say(sender, "reloaded");
            for (String problem : problems) plugin.texts().send(sender, "class-problem", tag("problem", problem));
        } else if (what.equals("test") && a.length >= 3 && sender instanceof Player p) {
            ModeType mode = ModeCatalog.byId(a[1]);
            Style style = a[2].equalsIgnoreCase("normal") ? Style.NORMAL : a[2].equalsIgnoreCase("enhanced") ? Style.ENHANCED : null;
            if (mode == null || style == null) say(sender, "help-admin");
            else plugin.game().test(p, mode, style, a.length > 3 ? a[3] : null);
        } else if (what.equals("setup") && a.length >= 2 && sender instanceof Player p) {
            setup(p, a);
        } else {
            say(sender, "help-admin");
        }
        return true;
    }

    private void say(CommandSender to, String key) {
        plugin.texts().send(to, key);
    }

    private static MinigameTowns towns() {
        return Bukkit.getServicesManager().load(MinigameTowns.class);
    }

    private void setup(Player p, String[] a) {
        MinigameTown town = towns() == null ? null : towns().get(a[1]);
        if (town == null) {
            plugin.texts().send(p, "setup-no-town", tag("town", a[1]));
            return;
        }
        String what = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
        try {
            if (what.equals("clear")) {
                plugin.spots().clear(town.id());
            } else if (!what.isEmpty()) {
                TownSpots.Kind kind;
                try {
                    kind = TownSpots.Kind.valueOf(what.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    say(p, "help-admin");
                    return;
                }
                Location at = p.getLocation();
                if (!at.getWorld().equals(town.world()) || !town.bounds().contains(at.toVector())) {
                    plugin.texts().send(p, "setup-outside", tag("town", town.displayName()));
                    return;
                }
                plugin.spots().add(town.id(), kind, at);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save spots.yml", e);
            say(p, "setup-failed");
            return;
        }
        TownSpots.Saved s = plugin.spots().get(town.id());
        plugin.texts().send(p, "setup-status", tag("town", town.displayName()), tag("spawns", s.spawns().size()),
                tag("red", s.red() == null ? "-" : "✔"), tag("blue", s.blue() == null ? "-" : "✔"), tag("zones", s.zones().size()));
        for (String kind : List.of("spawn", "red", "blue", "zone", "clear")) {
            // MiniMessage tags can't go inside a click command, so the click is added here.
            p.sendMessage(plugin.texts().get("setup-" + kind).clickEvent(
                    net.kyori.adventure.text.event.ClickEvent.runCommand("/krunker setup " + town.id() + " " + kind)));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] a) {
        List<String> all = new ArrayList<>();
        boolean admin = sender.hasPermission(ADMIN);
        if (a.length == 1) {
            all.add("class");
            if (admin) all.addAll(List.of("test", "reload", "setup"));
        } else if (admin && a[0].equalsIgnoreCase("test")) {
            if (a.length == 2) ModeCatalog.ALL.forEach(m -> all.add(m.id()));
            if (a.length == 3) all.addAll(List.of("normal", "enhanced"));
            if (a.length == 4) {
                all.add("wild");
                townIds(all);
            }
        } else if (admin && a[0].equalsIgnoreCase("setup")) {
            if (a.length == 2) townIds(all);
            if (a.length == 3) all.addAll(List.of("spawn", "red", "blue", "zone", "clear"));
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        all.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(typed));
        return all;
    }

    private static void townIds(List<String> to) {
        if (towns() != null) for (MinigameTown t : towns().all()) to.add(t.id());
    }
}
