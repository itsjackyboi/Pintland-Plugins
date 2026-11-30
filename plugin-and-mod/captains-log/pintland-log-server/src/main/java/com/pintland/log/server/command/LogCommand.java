package com.pintland.log.server.command;

import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/**
 * /log: opens the book (a written book for players without the mod), saves quotes, GM notes,
 * and admin tools: reload, status, stats, identity, backup, restore and purge.
 */
public final class LogCommand implements TabExecutor {

    private static final String PREFIX = "§6[Log] §r";
    private final PintlandLogPlugin plugin;

    public LogCommand(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            return openBook(sender);
        }
        switch (args[0].toLowerCase()) {
            case "reload" -> {
                if (!admin(sender)) {
                    return true;
                }
                try {
                    plugin.reloadEverything();
                    Bukkit.getOnlinePlayers().forEach(plugin.channel()::pushConfig);
                    sender.sendMessage(PREFIX + "Reloaded. Sent the new layout to " + plugin.channel().moddedCount()
                            + " player(s) with the mod.");
                } catch (Exception e) {
                    sender.sendMessage(PREFIX + "§cReload failed: " + e.getMessage() + ". The old settings stay in use.");
                }
            }
            case "status" -> {
                if (!admin(sender)) {
                    return true;
                }
                sender.sendMessage(PREFIX + "Database: " + plugin.database().file());
                sender.sendMessage(PREFIX + "Date source: " + plugin.dates().name() + " (" + plugin.dates().now().text() + ")");
                sender.sendMessage(PREFIX + "First visits: " + (plugin.firstVisitActive() ? "on (WorldGuard)" : "off (WorldGuard not found)"));
                sender.sendMessage(PREFIX + "Players with the mod online: " + plugin.channel().moddedCount());
                sender.sendMessage(PREFIX + "Asset bundle: " + (plugin.bundle().size() / 1024) + " KB, " + abbreviate(plugin.bundle().hash()));
            }
            case "stats" -> {
                if (!admin(sender)) {
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage(PREFIX + "Usage: /log stats <player>");
                    return true;
                }
                @SuppressWarnings("deprecation")
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
                UUID id = target.getUniqueId();
                plugin.database().submit(() -> plugin.repository().stats(LogRepository.Owner.player(id.toString())))
                        .thenAccept(s -> Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(PREFIX + args[1]
                                + ": " + s.items() + " items (" + s.hidden() + " in Trash), " + s.revisions()
                                + " revisions, " + (s.bytes() / 1024) + " KB")));
            }
            case "write" -> {
                if (!sender.hasPermission("pintland.log.gm")) {
                    sender.sendMessage(PREFIX + "§cYou need pintland.log.gm for that.");
                    return true;
                }
                gmWrite(sender, args);
            }
            case "quote" -> quote(sender, args);
            case "backup" -> {
                if (admin(sender)) {
                    sender.sendMessage(PREFIX + "Backing up...");
                    plugin.backups().backupNow().whenComplete((path, err) -> Bukkit.getScheduler().runTask(plugin, () ->
                            sender.sendMessage(PREFIX + (err == null ? "Saved " + path.getFileName() : "§cBackup failed: " + err.getMessage()))));
                }
            }
            case "restore" -> {
                if (admin(sender)) {
                    restore(sender, args);
                }
            }
            case "purge" -> {
                if (admin(sender)) {
                    purge(sender, args);
                }
            }
            case "event" -> {
                if (sender.hasPermission("pintland.log.gm")) {
                    loreEvent(sender, args);
                } else {
                    sender.sendMessage(PREFIX + "§cYou need pintland.log.gm for that.");
                }
            }
            case "draw" -> {
                if (sender instanceof Player p) {
                    p.sendMessage(PREFIX + plugin.fieldGuide().draw(p));
                }
            }
            case "press" -> {
                if (sender instanceof Player p) {
                    p.sendMessage(PREFIX + plugin.fieldGuide().press(p));
                }
            }
            case "waypoints" -> waypoints(sender, args);
            case "trigger" -> {
                if (sender.hasPermission("pintland.log.gm")) {
                    trigger(sender, args);
                } else {
                    sender.sendMessage(PREFIX + "§cYou need pintland.log.gm for that.");
                }
            }
            case "crew" -> crew(sender, args);
            case "sticker" -> {
                if (sender.hasPermission("pintland.log.gm") && args.length >= 4 && "give".equalsIgnoreCase(args[1])) {
                    Player t = Bukkit.getPlayerExact(args[2]);
                    sender.sendMessage(PREFIX + (t == null ? "§c" + args[2] + " isn't online." : plugin.stickers().give(t, args[3])));
                } else {
                    sender.sendMessage(PREFIX + "Usage: /log sticker give <player> <sticker>  Stickers: " + String.join(", ", plugin.stickers().catalog().keySet()));
                }
            }
            case "review" -> {
                if (admin(sender)) {
                    review(sender, args);
                }
            }
            case "cosmetics" -> {
                if (admin(sender)) {
                    cosmetics(sender, args);
                }
            }
            case "reward" -> {
                if (sender.hasPermission("pintland.log.gm")) {
                    reward(sender, args);
                } else {
                    sender.sendMessage(PREFIX + "§cYou need pintland.log.gm for that.");
                }
            }
            case "export" -> export(sender, args);
            case "identity" -> {
                if (admin(sender)) {
                    identity(sender, args);
                }
            }
            default -> sender.sendMessage(PREFIX + "Unknown subcommand. Try /log, /log quote, /log write, /log status, /log reload, /log stats, /log identity, /log backup, /log restore, /log purge.");
        }
        return true;
    }

    /**
     * /log identity list
     * /log identity set <player> <king|new>   (for vanilla players, or fixing a mistake)
     * /log identity reset <player>            (lets them choose again; their pages go to the Trash)
     */
    private void identity(CommandSender sender, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase() : "list";
        switch (sub) {
            case "list" -> {
                sender.sendMessage(PREFIX + "Liquor Kings:");
                plugin.database().submit(() -> plugin.repository().takenProfiles()).thenAccept(taken ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            for (var p : plugin.profiles().all()) {
                                sender.sendMessage("  §f" + p.id() + " §7" + p.name() + " (" + p.playedBy() + ")"
                                        + (taken.contains(p.id()) ? " §cclaimed" : " §aavailable"));
                            }
                            sender.sendMessage("  §fnew §7a new sailor with a blank journal");
                        }));
            }
            case "set" -> {
                if (args.length < 4) {
                    sender.sendMessage(PREFIX + "Usage: /log identity set <player> <king id|new>");
                    return;
                }
                @SuppressWarnings("deprecation") OfflinePlayer target = Bukkit.getOfflinePlayer(args[2]);
                String by = sender instanceof Player p ? "admin:" + p.getUniqueId() : "console";
                plugin.identity().claim(target.getUniqueId(), args[3].toLowerCase(), by).thenAccept(r ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            sender.sendMessage(PREFIX + (r.ok() ? args[2] + " is now " + plugin.identity().describe(r.profileId()) + "."
                                    : "§c" + r.error()));
                            Player online = target.getPlayer();
                            if (r.ok() && online != null) {
                                plugin.identity().sendState(online);
                            }
                        }));
            }
            case "reset" -> {
                if (args.length < 3) {
                    sender.sendMessage(PREFIX + "Usage: /log identity reset <player>");
                    return;
                }
                @SuppressWarnings("deprecation") OfflinePlayer target = Bukkit.getOfflinePlayer(args[2]);
                String by = sender instanceof Player p ? "admin:" + p.getUniqueId() : "console";
                plugin.identity().reset(target.getUniqueId(), by).thenAccept(old ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (old.isEmpty()) {
                                sender.sendMessage(PREFIX + args[2] + " has not chosen anyone yet.");
                                return;
                            }
                            sender.sendMessage(PREFIX + args[2] + " was " + plugin.identity().describe(old.get())
                                    + ". They can choose again; their starting pages are in their Trash, nothing was deleted.");
                            Player online = target.getPlayer();
                            if (online != null) {
                                plugin.identity().sendState(online);
                            }
                        }));
            }
            default -> sender.sendMessage(PREFIX + "Usage: /log identity [list | set <player> <king|new> | reset <player>]");
        }
    }

    private boolean openBook(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(PREFIX + "Only players have a log.");
            return true;
        }
        if (plugin.channel().open(p, "log")) {
            return true;
        }
        // Without the mod: a read-only written book of the latest entries and journal pages.
        LogRepository.Owner owner = LogRepository.Owner.player(p.getUniqueId().toString());
        plugin.database().submit(() -> {
            List<LogRepository.ItemView> all = new java.util.ArrayList<>(plugin.repository().list(owner, "log", 0, 40));
            all.addAll(plugin.repository().list(owner, "journal", 0, 40, true));
            return all;
        }).thenAccept(items -> Bukkit.getScheduler().runTask(plugin, () -> p.openBook(VanillaBook.build(p.getName(), items))));
        return true;
    }

    // ---- GM notes ----------------------------------------------------------------------------

    /** /log write <player|all|radius <n>> <text> */
    private void gmWrite(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(PREFIX + "Usage: /log write <player|all|radius <n>> <text>");
            return;
        }
        String target = args[1].toLowerCase();
        int textFrom = 2;
        java.util.List<OfflinePlayer> targets = new java.util.ArrayList<>();
        if (target.equals("all")) {
            targets.addAll(java.util.Arrays.asList(Bukkit.getOfflinePlayers()));
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (targets.stream().noneMatch(t -> t.getUniqueId().equals(online.getUniqueId()))) {
                    targets.add(online);
                }
            }
        } else if (target.equals("radius")) {
            if (!(sender instanceof Player gm) || args.length < 4) {
                sender.sendMessage(PREFIX + "Usage (in game): /log write radius <blocks> <text>");
                return;
            }
            double r;
            try {
                r = Double.parseDouble(args[2]);
            } catch (NumberFormatException e) {
                sender.sendMessage(PREFIX + "§cThat radius is not a number.");
                return;
            }
            for (Player near : gm.getWorld().getPlayers()) {
                if (near.getLocation().distance(gm.getLocation()) <= r) {
                    targets.add(near);
                }
            }
            textFrom = 3;
        } else {
            @SuppressWarnings("deprecation") OfflinePlayer one = Bukkit.getOfflinePlayer(args[1]);
            targets.add(one);
        }
        String text = String.join(" ", java.util.Arrays.copyOfRange(args, textFrom, args.length));
        com.google.gson.JsonObject meta = new com.google.gson.JsonObject();
        meta.addProperty("from", sender.getName());
        for (OfflinePlayer t : targets) {
            Player online = t.getPlayer();
            plugin.entries().write(t.getUniqueId(), t.getName() == null ? "sailor" : t.getName(),
                    online == null ? null : online.getLocation(), "gm", java.util.Map.of("text", text),
                    online == null ? null : plugin.regionAt(online.getLocation()), meta.toString(), null, null);
        }
        sender.sendMessage(PREFIX + "Written into " + targets.size() + " log(s).");
    }

    // ---- quotes --------------------------------------------------------------------------------

    /** /log quote shows clickable recent lines; /log quote save <id> saves one. */
    private void quote(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(PREFIX + "Only players can save quotes.");
            return;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("save")) {
            p.sendMessage(PREFIX + (plugin.quotes().save(p, args[2]) ? "Saved to your Quotes." : "§cThat line is too old to save now."));
            return;
        }
        var lines = plugin.quotes().recentFor(p);
        if (lines.isEmpty()) {
            p.sendMessage(PREFIX + "Nobody has said anything worth writing down yet.");
            return;
        }
        p.sendMessage(PREFIX + "Click a line to save it word for word:");
        for (var l : lines) {
            p.sendMessage(net.kyori.adventure.text.Component.text("  " + l.who() + ": ", net.kyori.adventure.text.format.NamedTextColor.GRAY)
                    .append(net.kyori.adventure.text.Component.text(l.text(), net.kyori.adventure.text.format.NamedTextColor.WHITE))
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/log quote save " + l.id()))
                    .hoverEvent(net.kyori.adventure.text.Component.text("Save this to your Quotes")));
        }
    }

    // ---- admin: restore and purge ---------------------------------------------------------------

    private record PendingPurge(String itemId, String owner, long expires) {}
    private final java.util.Map<String, PendingPurge> pendingPurges = new java.util.concurrent.ConcurrentHashMap<>();

    /** /log restore <player> <itemId>, or /log restore <player> tossed to list what they tossed. */
    private void restore(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(PREFIX + "Usage: /log restore <player> <itemId>  (or: /log restore <player> tossed)");
            return;
        }
        if ("tossed".equalsIgnoreCase(args[2])) {
            @SuppressWarnings("deprecation") OfflinePlayer who = Bukkit.getOfflinePlayer(args[1]);
            var owner = com.pintland.log.server.db.LogRepository.Owner.player(who.getUniqueId().toString());
            plugin.database().submit(() -> plugin.repository().list(owner, com.pintland.log.common.Protocol.TAB_TOSSED, 0, 15))
                    .whenComplete((list, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                        if (err != null || list.isEmpty()) {
                            sender.sendMessage(PREFIX + args[1] + " has not tossed anything.");
                            return;
                        }
                        sender.sendMessage(PREFIX + args[1] + "'s tossed inbox entries (newest first):");
                        for (var v : list) {
                            String t = v.text() == null ? v.type() : v.text().replace((char) 10, ' ');
                            sender.sendMessage("  " + v.id() + "  " + (t.length() > 50 ? t.substring(0, 47) + "..." : t));
                        }
                    }));
            return;
        }
        @SuppressWarnings("deprecation") OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
        String owner = target.getUniqueId().toString();
        String itemId = args[2];
        plugin.database().submit(() -> {
            var item = plugin.repository().get(itemId);
            if (item.isEmpty() || !item.get().owner().id().equals(owner)) {
                return "§cNo item " + itemId + " in " + args[1] + "'s log.";
            }
            if (com.pintland.log.common.Protocol.TAB_TOSSED.equals(item.get().tab())) {
                plugin.repository().move(itemId, item.get().owner(), com.pintland.log.common.Protocol.TAB_INBOX, "admin", System.currentTimeMillis());
                return "Put back in " + args[1] + "'s review inbox (they'll see it next time they open the book).";
            }
            return plugin.repository().restoreAny(itemId) ? "Restored from " + args[1] + "'s Trash." : "That item was not in the Trash.";
        }).whenComplete((msg, err) -> Bukkit.getScheduler().runTask(plugin, () ->
                sender.sendMessage(PREFIX + (err == null ? msg : "§c" + err.getMessage()))));
    }

    /**
     * /log purge <player> <itemId> shows what would be destroyed and a code;
     * /log purge confirm <code> (within 60 seconds) destroys it. The only permanent delete.
     */
    private void purge(CommandSender sender, String[] args) {
        if (args.length >= 3 && args[1].equalsIgnoreCase("confirm")) {
            PendingPurge pending = pendingPurges.remove(args[2]);
            if (pending == null || pending.expires() < System.currentTimeMillis()) {
                sender.sendMessage(PREFIX + "§cThat code is wrong or has expired. Nothing was deleted.");
                return;
            }
            String admin = sender instanceof Player p ? p.getUniqueId().toString() : "console";
            plugin.database().submit(() -> plugin.repository().purge(pending.itemId(), admin, System.currentTimeMillis()))
                    .whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(PREFIX
                            + (err == null && ok ? "Permanently deleted " + pending.itemId() + ". Logged in the purge audit." : "§cNothing was deleted."))));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(PREFIX + "Usage: /log purge <player> <itemId>, then /log purge confirm <code>");
            return;
        }
        @SuppressWarnings("deprecation") OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
        String owner = target.getUniqueId().toString();
        String itemId = args[2];
        plugin.database().submit(() -> new Object[] {plugin.repository().get(itemId), plugin.repository().revisions(itemId).size()})
                .whenComplete((r, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    @SuppressWarnings("unchecked") var item = (java.util.Optional<LogRepository.ItemView>) r[0];
                    if (err != null || item.isEmpty() || !item.get().owner().id().equals(owner)) {
                        sender.sendMessage(PREFIX + "§cNo item " + itemId + " in " + args[1] + "'s log.");
                        return;
                    }
                    String code = Integer.toString(1000 + new java.util.Random().nextInt(9000));
                    pendingPurges.put(code, new PendingPurge(itemId, owner, System.currentTimeMillis() + 60_000));
                    String text = item.get().text() == null ? "(not text)" : item.get().text();
                    sender.sendMessage(PREFIX + "§cThis permanently deletes, with all " + r[1] + " revision(s):");
                    sender.sendMessage("  §7" + item.get().tab() + " / " + item.get().type() + ": §f" + text.substring(0, Math.min(120, text.length())));
                    sender.sendMessage(PREFIX + "It cannot be undone. Type §f/log purge confirm " + code + "§r within 60 seconds.");
                }));
    }

    // ---- lore events: route maps for Concepts -------------------------------------------------

    /**
     * /log event start <id> [title words...] [players a,b,c | radius <n>]
     * /log event stop <id>
     * /log event route add <id> <label words...>   (stand at the stop)
     * /log event render <id> [player...]
     */
    private void loreEvent(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(PREFIX + "Usage: /log event start|stop|render <id> ... or /log event route add <id> <label>");
            return;
        }
        String sub = args[1].toLowerCase();
        java.util.function.Consumer<String> report = msg -> sender.sendMessage(PREFIX + msg);
        switch (sub) {
            case "start" -> {
                String id = args[2].toLowerCase();
                java.util.Set<java.util.UUID> players = new java.util.HashSet<>();
                double radius = 0;
                java.util.List<String> titleWords = new java.util.ArrayList<>();
                for (int i = 3; i < args.length; i++) {
                    if (args[i].equalsIgnoreCase("radius") && i + 1 < args.length) {
                        try {
                            radius = Double.parseDouble(args[++i]);
                        } catch (NumberFormatException e) {
                            report.accept("§cThat radius is not a number.");
                            return;
                        }
                    } else if (args[i].equalsIgnoreCase("players") && i + 1 < args.length) {
                        for (String name : args[++i].split(",")) {
                            @SuppressWarnings("deprecation") OfflinePlayer op = Bukkit.getOfflinePlayer(name.strip());
                            players.add(op.getUniqueId());
                        }
                    } else {
                        titleWords.add(args[i]);
                    }
                }
                String title = titleWords.isEmpty() ? id : String.join(" ", titleWords);
                plugin.lore().start(id, title, players, radius, sender instanceof Player p ? p : null);
                report.accept("Recording \"" + title + "\" (" + (players.isEmpty() ? radius > 0 ? "everyone within " + (int) radius + " blocks of you" : "everyone online" : players.size() + " players") + "). Stop with /log event stop " + id);
            }
            case "stop" -> {
                plugin.lore().stop(args[2].toLowerCase(), report);
                report.accept("Stopped recording " + args[2] + ". Drawing the charts...");
            }
            case "render" -> {
                java.util.Set<java.util.UUID> to = null;
                if (args.length > 3) {
                    to = new java.util.HashSet<>();
                    for (int i = 3; i < args.length; i++) {
                        @SuppressWarnings("deprecation") OfflinePlayer op = Bukkit.getOfflinePlayer(args[i]);
                        to.add(op.getUniqueId());
                    }
                }
                plugin.lore().render(args[2].toLowerCase(), to, report);
            }
            case "route" -> {
                if (!(sender instanceof Player gm) || args.length < 5 || !args[2].equalsIgnoreCase("add")) {
                    report.accept("Usage (in game, standing at the stop): /log event route add <id> <label>");
                    return;
                }
                String label = String.join(" ", java.util.Arrays.copyOfRange(args, 4, args.length));
                plugin.lore().addStop(args[3].toLowerCase(), label, gm);
                report.accept("Added stop \"" + label + "\" to " + args[3] + " here.");
            }
            default -> report.accept("Usage: /log event start|stop|render <id> ... or /log event route add <id> <label>");
        }
    }

    // ---- waypoints ------------------------------------------------------------------------------

    /**
     * /log waypoints <eventId> [xaero]              your own stops for a lore event
     * /log waypoints <eventId> <player|all> [xaero] GMs: send them to a player or every participant online
     * "xaero" sends Xaero's Minimap share lines even when the player's Captain's Log mod hasn't
     * reported Xaero (or they have no Captain's Log mod at all).
     */
    /**
     * /log review [approve|deny <id>]: pictures new sailors uploaded and want to share. Listing
     * shows each with a click-to-run approve and deny. Denying only stops the sharing; the picture
     * stays in its owner's book.
     */
    private void review(CommandSender sender, String[] args) {
        if (args.length >= 3 && ("approve".equalsIgnoreCase(args[1]) || "deny".equalsIgnoreCase(args[1]))) {
            String id = args[2];
            String verdict = "approve".equalsIgnoreCase(args[1]) ? "approved" : "denied";
            plugin.database().submit(() -> {
                plugin.repository().setMetaFlag(id, "review", verdict);
                return null;
            }).whenComplete((v, err) -> Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(PREFIX
                    + (err != null ? "§cCould not update " + id : "Picture " + verdict + ". " + ("approved".equals(verdict)
                    ? "Its owner can share it now." : "It stays in its owner's book, unshared.")))));
            return;
        }
        plugin.database().submit(() -> plugin.repository().pendingReviews()).whenComplete((list, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || list.isEmpty()) {
                sender.sendMessage(PREFIX + "No pictures are waiting for review.");
                return;
            }
            sender.sendMessage(PREFIX + list.size() + " picture(s) waiting. Export the owner's log to see one, or approve by id:");
            for (var v : list) {
                String who = Bukkit.getOfflinePlayer(java.util.UUID.fromString(v.owner().id())).getName();
                sender.sendMessage("  " + v.id() + " by " + who + "  /log review approve " + v.id() + "  |  /log review deny " + v.id());
            }
        }));
    }

    /** /log trigger <event> <player> [text...]: fire a custom event (GMs, command blocks, other plugins). */
    private void trigger(CommandSender sender, String[] args) {
        if (args.length < 3) {
            String known = plugin.customEvents() == null ? "" : String.join(", ",
                    plugin.customEvents().all().stream().map(e -> e.key().substring(7)).toList());
            sender.sendMessage(PREFIX + "Usage: /log trigger <event> <player> [text]" + (known.isEmpty() ? "" : "  Events: " + known));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            sender.sendMessage(PREFIX + "§c" + args[2] + " isn't online.");
            return;
        }
        String text = args.length > 3 ? String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)) : "";
        sender.sendMessage(PREFIX + plugin.customListener().trigger(args[1], target, text));
    }

    private void waypoints(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(PREFIX + "Usage: /log waypoints <event id> [player|all] [xaero]");
            return;
        }
        String id = args[1].toLowerCase();
        boolean xaero = false;
        String who = null;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("xaero")) {
                xaero = true;
            } else {
                who = args[i];
            }
        }
        java.util.function.Consumer<String> report = msg -> sender.sendMessage(PREFIX + msg);
        if (who == null) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage(PREFIX + "Usage from the console: /log waypoints <event id> <player|all> [xaero]");
                return;
            }
            plugin.lore().sendWaypoints(p, id, xaero, report);
            return;
        }
        if (!sender.hasPermission("pintland.log.gm")) {
            sender.sendMessage(PREFIX + "§cSending waypoints to others needs pintland.log.gm.");
            return;
        }
        if (who.equalsIgnoreCase("all")) {
            boolean force = xaero;
            plugin.database().submit(() -> plugin.scrapbook().participants(id)).thenAccept(uuids ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        int n = 0;
                        for (String u : uuids) {
                            Player p = Bukkit.getPlayer(java.util.UUID.fromString(u));
                            if (p != null) {
                                plugin.lore().sendWaypoints(p, id, force, msg -> { });
                                n++;
                            }
                        }
                        sender.sendMessage(PREFIX + "Offered the route to " + n + " participant(s) online.");
                    }));
            return;
        }
        Player target = Bukkit.getPlayerExact(who);
        if (target == null) {
            sender.sendMessage(PREFIX + "§c" + who + " isn't online.");
            return;
        }
        plugin.lore().sendWaypoints(target, id, xaero, report);
    }

    // ---- crews --------------------------------------------------------------------------------

    /** /log crew create <name> | invite <crewId> <player> | join <crewId> | leave <crewId> | list */
    private void crew(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(PREFIX + "Only players can crew a ship.");
            return;
        }
        String sub = args.length > 1 ? args[1].toLowerCase() : "list";
        String a2 = args.length > 2 ? args[2] : null, a3 = args.length > 3 ? args[3] : null;
        switch (sub) {
            case "create" -> plugin.crews().handle(p, new com.pintland.log.common.Messages.CrewAction("create", null,
                    args.length > 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)) : null, null));
            case "invite" -> plugin.crews().handle(p, new com.pintland.log.common.Messages.CrewAction("invite", a2, null, a3));
            case "join" -> plugin.crews().handle(p, new com.pintland.log.common.Messages.CrewAction("join", a2, null, null));
            case "leave" -> plugin.crews().handle(p, new com.pintland.log.common.Messages.CrewAction("leave", a2, null, null));
            default -> plugin.database().submit(() -> plugin.crews().state(p.getUniqueId().toString())).thenAccept(st ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (st.crews().isEmpty()) {
                            p.sendMessage(PREFIX + "No crews yet. /log crew create <name>");
                        }
                        for (var c : st.crews()) {
                            p.sendMessage(PREFIX + (c.invited() ? "§eInvited: " : "") + c.name() + " §7(" + c.id() + "): " + String.join(", ", c.members()));
                        }
                    }));
        }
    }

    // ---- cosmetics approval and rewards ---------------------------------------------------------

    /** /log cosmetics pending | approve <id> | deny <id> */
    private void cosmetics(CommandSender sender, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase() : "pending";
        String by = sender instanceof Player p ? p.getUniqueId().toString() : "console";
        long now = System.currentTimeMillis();
        switch (sub) {
            case "approve", "deny" -> {
                if (args.length < 3) {
                    sender.sendMessage(PREFIX + "Usage: /log cosmetics " + sub + " <id>");
                    return;
                }
                String status = sub.equals("approve") ? "public" : "denied";
                plugin.database().submit(() -> {
                    plugin.scrapbook().setCosmeticStatus(args[2], status, by, now);
                    return null;
                }).thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(PREFIX + "Design " + args[2] + " is now " + status + ".")));
            }
            default -> plugin.database().submit(() -> plugin.scrapbook().pendingCosmetics()).thenAccept(list ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        sender.sendMessage(PREFIX + list.size() + " design(s) waiting:");
                        for (var c : list) {
                            String author = Bukkit.getOfflinePlayer(java.util.UUID.fromString(c.author())).getName();
                            sender.sendMessage("  §f" + c.id() + " §7" + c.kind() + " \"" + c.name() + "\" by " + author
                                    + "  (/log cosmetics approve " + c.id() + ")");
                        }
                    }));
        }
    }

    /** /log reward <player|event:<id>> <cosmeticId>: hand out an approved design. */
    private void reward(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(PREFIX + "Usage: /log reward <player | event:<id>> <cosmetic id>");
            return;
        }
        String by = sender instanceof Player p ? p.getUniqueId().toString() : "console";
        String cosmetic = args[2];
        long now = System.currentTimeMillis();
        String target = args[1];
        java.util.UUID single = null;
        if (!target.startsWith("event:")) {
            @SuppressWarnings("deprecation") OfflinePlayer op = Bukkit.getOfflinePlayer(target);
            single = op.getUniqueId();
        }
        java.util.UUID one = single;
        plugin.database().submit(() -> {
            if (plugin.scrapbook().cosmetic(cosmetic).isEmpty()) {
                return -1;
            }
            java.util.Collection<String> to = one != null ? java.util.List.of(one.toString())
                    : plugin.scrapbook().participants(target.substring(6));
            for (String u : to) {
                plugin.scrapbook().grantCosmetic(cosmetic, u, by, now);
            }
            return to.size();
        }).thenAccept(n -> Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(PREFIX
                + (n < 0 ? "§cNo design with id " + cosmetic + "." : "Rewarded " + n + " player(s) with design " + cosmetic + "."))));
    }

    // ---- export -------------------------------------------------------------------------------

    /** /log export (yourself), /log export <player>, /log export all (admins). */
    private void export(CommandSender sender, String[] args) {
        java.util.List<OfflinePlayer> who = new java.util.ArrayList<>();
        if (args.length < 2) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage(PREFIX + "Usage: /log export <player|all>");
                return;
            }
            who.add(p);
        } else {
            if (!sender.hasPermission("pintland.log.admin")) {
                sender.sendMessage(PREFIX + "§cExporting other logs needs pintland.log.admin.");
                return;
            }
            if (args[1].equalsIgnoreCase("all")) {
                who.addAll(java.util.Arrays.asList(Bukkit.getOfflinePlayers()));
            } else {
                @SuppressWarnings("deprecation") OfflinePlayer op = Bukkit.getOfflinePlayer(args[1]);
                who.add(op);
            }
        }
        sender.sendMessage(PREFIX + "Exporting " + who.size() + " log(s) to plugins/PintlandLog/exports/ ...");
        for (OfflinePlayer o : who) {
            String name = o.getName() == null ? o.getUniqueId().toString().substring(0, 8) : o.getName();
            plugin.exports().export(o.getUniqueId(), name).whenComplete((r, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (err != null) {
                    sender.sendMessage(PREFIX + "§cExport of " + name + " failed: " + err.getMessage());
                    return;
                }
                sender.sendMessage(PREFIX + "Saved " + r.file().getFileName());
                if (sender instanceof Player p && p.getUniqueId().equals(o.getUniqueId()) && plugin.channel().isModded(p)) {
                    plugin.blobs().sendBlob(p, null, 0, "zip", r.zip(), r.file().getFileName().toString());
                }
            }));
        }
    }

    private static boolean admin(CommandSender sender) {
        if (sender.hasPermission("pintland.log.admin")) {
            return true;
        }
        sender.sendMessage(PREFIX + "§cYou need pintland.log.admin for that.");
        return false;
    }

    private static String abbreviate(String hash) {
        return hash.isEmpty() ? "none" : hash.substring(0, Math.min(10, hash.length()));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("pintland.log.admin")) {
            return List.of("quote", "draw", "press", "waypoints", "trigger", "review", "sticker", "crew", "export", "write", "event", "reward", "cosmetics", "reload", "status", "stats", "identity", "backup", "restore", "purge").stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        }
        if (args.length == 2 && "trigger".equalsIgnoreCase(args[0]) && plugin.customEvents() != null) {
            return plugin.customEvents().all().stream().map(e -> e.key().substring(7)).filter(s -> s.startsWith(args[1].toLowerCase())).toList();
        }
        if (args.length == 2 && "identity".equalsIgnoreCase(args[0]) && sender.hasPermission("pintland.log.admin")) {
            return List.of("list", "set", "reset").stream().filter(s -> s.startsWith(args[1].toLowerCase())).toList();
        }
        if (args.length == 4 && "identity".equalsIgnoreCase(args[0]) && "set".equalsIgnoreCase(args[1])) {
            List<String> ids = new java.util.ArrayList<>(plugin.profiles().all().stream().map(p -> p.id()).toList());
            ids.add("new");
            return ids.stream().filter(s -> s.startsWith(args[3].toLowerCase())).toList();
        }
        return null;
    }
}
