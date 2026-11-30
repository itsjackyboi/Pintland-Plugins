package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.config.PintEconConfig;
import com.pintland.econ.money.Money;
import com.pintland.econ.toll.TollZone;
import com.pintland.econ.toll.WorldGuardBridge;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * /pintecon toll create <name> <town> <fee> [cooldownMinutes]          (uses your WorldEdit selection)
 * /pintecon toll link <name> <existingRegion> <town> <fee> [cooldownMinutes]   (region in your current world)
 * /pintecon toll remove <name>
 * /pintecon toll list
 */
final class TollCommands {

    static final String REGION_PREFIX = "pintecon_toll_";
    private static final List<String> SUBS = List.of("create", "link", "remove", "list");

    private final PintEconPlugin plugin;

    TollCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        if (!sub.equals("list") && plugin.worldGuard() == null) {
            Msg.error(sender, "WorldGuard/WorldEdit aren't available, so tolls are disabled.");
            return;
        }
        switch (sub) {
            case "create" -> create(sender, label, args);
            case "link" -> link(sender, label, args);
            case "remove" -> remove(sender, label, args);
            case "list" -> list(sender);
            default -> Msg.error(sender, "Usage: /" + label + " toll <create|link|remove|list>");
        }
    }

    private void create(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only a player can create a toll (it uses your WorldEdit selection).");
            return;
        }
        if (args.length < 4 || args.length > 5) {
            Msg.error(sender, "Usage: /" + label + " toll create <name> <town> <fee> [cooldownMinutes]");
            return;
        }
        Parsed p = parse(sender, args[1], args[2], args[3], args.length == 5 ? args[4] : null);
        if (p == null) {
            return;
        }
        String regionId = REGION_PREFIX + p.name;
        String world;
        try {
            world = plugin.worldGuard().createFromSelection(player, regionId, plugin.config().tollFullHeight());
        } catch (WorldGuardBridge.BridgeException e) {
            Msg.error(sender, e.getMessage());
            return;
        }
        save(sender, new TollZone(p.name, world, regionId, p.town, p.fee, p.cooldown, true), "created region " + regionId);
    }

    private void link(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only a player can link a toll (the region is looked up in your current world).");
            return;
        }
        if (args.length < 5 || args.length > 6) {
            Msg.error(sender, "Usage: /" + label + " toll link <name> <existingRegion> <town> <fee> [cooldownMinutes]");
            return;
        }
        Parsed p = parse(sender, args[1], args[3], args[4], args.length == 6 ? args[5] : null);
        if (p == null) {
            return;
        }
        String world = player.getWorld().getName();
        String regionId = args[2].toLowerCase(Locale.ROOT);
        if (!plugin.worldGuard().regionExists(world, regionId)) {
            Msg.error(sender, "No WorldGuard region '" + regionId + "' in world " + world + ".");
            return;
        }
        save(sender, new TollZone(p.name, world, regionId, p.town, p.fee, p.cooldown, false), "linked region " + regionId);
    }

    private void save(CommandSender sender, TollZone zone, String what) {
        boolean saved = plugin.tolls().put(zone);
        plugin.getLogger().info("[Toll] " + zone.name() + ": " + what + " in " + zone.world() + ", fee "
                + Money.plain(zone.fee()) + " -> " + zone.town() + ", cooldown " + zone.cooldownMinutes() + "m, by "
                + sender.getName());
        if (!saved) {
            Msg.error(sender, "Toll is active, but tolls.yml could not be saved. Check the console.");
            return;
        }
        Msg.ok(sender, "Toll '" + zone.name() + "' active: " + plugin.config().money(zone.fee()) + " to "
                + zone.town() + " on entry (" + what + ", cooldown " + zone.cooldownMinutes() + " min).");
    }

    private void remove(CommandSender sender, String label, String[] args) {
        if (args.length != 2) {
            Msg.error(sender, "Usage: /" + label + " toll remove <name>");
            return;
        }
        TollZone zone = plugin.tolls().get(args[1]);
        if (zone == null) {
            Msg.error(sender, "No toll named '" + args[1] + "'.");
            return;
        }
        if (zone.managed()) {
            try {
                plugin.worldGuard().removeRegion(zone.world(), zone.region());
            } catch (WorldGuardBridge.BridgeException e) {
                Msg.error(sender, e.getMessage() + " The toll was kept.");
                return;
            }
        }
        boolean saved = plugin.tolls().remove(zone.name());
        plugin.tollCooldowns().forgetToll(zone.name());
        plugin.getLogger().info("[Toll] REMOVED " + zone.name() + (zone.managed() ? " and its region " + zone.region() : "")
                + " by " + sender.getName());
        if (saved) {
            Msg.ok(sender, "Removed toll '" + zone.name() + "'" + (zone.managed()
                    ? " and its region." : ". The linked region " + zone.region() + " was left in place."));
        } else {
            Msg.error(sender, "Removed in memory, but tolls.yml could not be saved. Check the console.");
        }
    }

    private void list(CommandSender sender) {
        var all = plugin.tolls().all();
        if (all.isEmpty()) {
            Msg.info(sender, "No toll zones yet. Select an area with WorldEdit and use /pintecon toll create.");
            return;
        }
        Msg.header(sender, "Toll zones (" + all.size() + ")" + (plugin.tollsActive() ? ":" : " [INACTIVE]:"));
        for (TollZone z : all) {
            Msg.line(sender, z.name() + ":", Money.format(z.fee()) + " -> " + z.town() + ", region " + z.world()
                    + "/" + z.region() + (z.managed() ? "" : " (linked)") + ", cooldown " + z.cooldownMinutes() + "m");
        }
    }

    private record Parsed(String name, String town, long fee, int cooldown) {
    }

    private Parsed parse(CommandSender sender, String rawName, String rawTown, String rawFee, String rawCooldown) {
        String name = rawName.toLowerCase(Locale.ROOT);
        if (!PintEconConfig.ID.matcher(name).matches()) {
            Msg.error(sender, "Toll names must be 1-32 characters of a-z, 0-9, _.");
            return null;
        }
        if (plugin.tolls().get(name) != null) {
            Msg.error(sender, "A toll named '" + name + "' already exists. Remove it first.");
            return null;
        }
        String town = rawTown.toLowerCase(Locale.ROOT);
        if (!plugin.treasury().isTown(town)) {
            Msg.error(sender, "Unknown town '" + town + "'. Towns: " + plugin.config().towns().keySet());
            return null;
        }
        long fee = Money.parse(rawFee);
        if (fee <= 0) {
            Msg.error(sender, "'" + rawFee + "' is not a positive fee.");
            return null;
        }
        int cooldown = plugin.config().defaultTollCooldownMinutes();
        if (rawCooldown != null) {
            try {
                cooldown = Integer.parseInt(rawCooldown);
            } catch (NumberFormatException e) {
                cooldown = -1;
            }
            if (cooldown < 0) {
                Msg.error(sender, "'" + rawCooldown + "' must be a whole number of minutes (0 or more).");
                return null;
            }
        }
        return new Parsed(name, town, fee, cooldown);
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(SUBS.stream(), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        var towns = plugin.config().towns().keySet();
        if (sub.equals("remove") && args.length == 2) {
            return Msg.filter(plugin.tolls().all().stream().map(TollZone::name), args[1]);
        }
        if (sub.equals("create")) {
            return switch (args.length) {
                case 3 -> Msg.filter(towns.stream(), args[2]);
                case 4 -> Msg.filter(Stream.of("1", "2", "5"), args[3]);
                case 5 -> Msg.filter(Stream.of(String.valueOf(plugin.config().defaultTollCooldownMinutes())), args[4]);
                default -> List.of();
            };
        }
        if (sub.equals("link")) {
            return switch (args.length) {
                case 4 -> Msg.filter(towns.stream(), args[3]);
                case 5 -> Msg.filter(Stream.of("1", "2", "5"), args[4]);
                case 6 -> Msg.filter(Stream.of(String.valueOf(plugin.config().defaultTollCooldownMinutes())), args[5]);
                default -> List.of();
            };
        }
        return List.of();
    }
}
