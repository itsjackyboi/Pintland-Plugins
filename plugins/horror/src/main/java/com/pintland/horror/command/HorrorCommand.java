package com.pintland.horror.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.config.Messages;
import com.pintland.horror.module.AmbushModule;
import com.pintland.horror.module.EndModule;
import com.pintland.horror.roster.Role;
import com.pintland.horror.roster.RosterEntry;
import com.pintland.horror.session.PlayerState;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * /horror, registered through Brigadier. Every node has a requires() check, so anyone who fails it
 * never receives the node: typing it gives vanilla's unknown-command error and tab completion
 * shows nothing. All feedback goes to the sender only.
 *
 * requires() is checked when the server sends a player their command tree, so whenever a player's
 * roster or caught state changes we call Player#updateCommands() to resend it silently.
 */
public final class HorrorCommand {

    public static final String ADMIN = "horror.admin";

    private final HorrorPlugin plugin;

    public HorrorCommand(HorrorPlugin plugin) {
        this.plugin = plugin;
    }

    public void register() {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                event -> event.registrar().register(build(), "Horror effects", List.of()));
    }

    private LiteralCommandNode<CommandSourceStack> build() {
        return Commands.literal("horror")
                .requires(src -> isAdmin(src) || isGhost(src))
                .then(admin("add").then(Commands.argument("username", StringArgumentType.word())
                        .suggests(onlineNames())
                        .then(Commands.argument("role", StringArgumentType.word())
                                .suggests(words("player", "killer"))
                                .executes(this::add))))
                .then(admin("remove").then(Commands.argument("username", StringArgumentType.word())
                        .suggests(rosterNames())
                        .executes(this::remove)))
                .then(admin("roster").executes(this::roster))
                .then(admin("on").executes(this::effectsOn)
                        // /horror on regen <on|off>: choose regen and start in one go
                        .then(Commands.literal("regen")
                                .then(Commands.literal("on").executes(ctx -> {
                                    setRegen(sender(ctx), true);
                                    return effectsOn(ctx);
                                }))
                                .then(Commands.literal("off").executes(ctx -> {
                                    setRegen(sender(ctx), false);
                                    return effectsOn(ctx);
                                }))))
                .then(admin("regen").executes(ctx -> {
                    msg().send(sender(ctx), "command.regen-status", regenState());
                    return Command.SINGLE_SUCCESS;
                })
                        .then(Commands.literal("on").executes(ctx -> setRegen(sender(ctx), true)))
                        .then(Commands.literal("off").executes(ctx -> setRegen(sender(ctx), false))))
                .then(admin("off").executes(ctx -> {
                    msg().send(sender(ctx), plugin.session().stop() ? "command.effects-off" : "command.already-off");
                    return Command.SINGLE_SUCCESS;
                }))
                .then(admin("win").executes(ctx -> {
                    if (!plugin.session().isActive()) {
                        msg().send(sender(ctx), "command.already-off");
                        return 0;
                    }
                    plugin.session().end(EndModule.Outcome.WIN);
                    msg().send(sender(ctx), "command.win");
                    return Command.SINGLE_SUCCESS;
                }))
                .then(admin("addtrap").executes(this::addTrap))
                .then(admin("clear").executes(this::clear))
                .then(admin("reload").executes(ctx -> {
                    plugin.reload();
                    msg().send(sender(ctx), "command.reloaded");
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("knock").requires(this::isGhost).executes(ctx -> {
                    if (sender(ctx) instanceof Player ghost && plugin.modules().isRunning("loss-effects")) {
                        plugin.lossModule().knock(ghost);
                    }
                    return Command.SINGLE_SUCCESS;
                }))
                .build();
    }

    // ---- handlers --------------------------------------------------------------------------

    private int effectsOn(CommandContext<CommandSourceStack> ctx) {
        if (!plugin.session().start(sender(ctx))) {
            msg().send(sender(ctx), "command.already-on");
            return 0;
        }
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Natural regen for tagged players. "Regen off" switches the no-natural-regen module on. Saved to
     * config.yml, and applied at once if effects are already on.
     */
    private int setRegen(CommandSender sender, boolean regen) {
        plugin.getConfig().set("modules.no-natural-regen", !regen);
        plugin.saveConfig();
        if (plugin.session().isActive()) {
            plugin.modules().sync("no-natural-regen");
        }
        msg().send(sender, "command.regen-set", regenState());
        return Command.SINGLE_SUCCESS;
    }

    /** The current regen setting as a <state> placeholder. */
    public net.kyori.adventure.text.minimessage.tag.resolver.TagResolver regenState() {
        boolean regen = !plugin.modules().isEnabled("no-natural-regen");
        return Messages.text("state", msg().raw(regen ? "command.regen-state-on" : "command.regen-state-off"));
    }

    private int add(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = sender(ctx);
        String name = StringArgumentType.getString(ctx, "username");
        Role role = Role.parse(StringArgumentType.getString(ctx, "role"));
        if (role == null) {
            msg().send(sender, "command.usage-add");
            return 0;
        }
        if (!name.matches("[A-Za-z0-9_]{1,16}")) {
            msg().send(sender, "command.unknown-player", Messages.tag("name", name));
            return 0;
        }
        plugin.profiles().resolve(name, (uuid, exact) -> {
            if (uuid == null) {
                msg().send(sender, "command.unknown-player", Messages.tag("name", name));
                return;
            }
            RosterEntry entry = plugin.roster().get(uuid);
            if (entry == null) {
                entry = new RosterEntry(uuid, exact, role);
            } else {
                entry.name(exact);
                entry.role(role);
            }
            plugin.roster().put(entry);

            Player target = Bukkit.getPlayer(uuid);
            if (target != null) {
                if (role == Role.KILLER) {
                    plugin.killerModule().tellRole(target); // only while effects are on
                }
                target.updateCommands();
            }
            msg().send(sender, "command.added",
                    Messages.tag("name", exact),
                    Messages.text("role", msg().raw("role-names." + role.key())));
        });
        return Command.SINGLE_SUCCESS;
    }

    private int remove(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "username");
        RosterEntry entry = plugin.roster().byName(name);
        if (entry == null) {
            msg().send(sender(ctx), "command.not-tagged", Messages.tag("name", name));
            return 0;
        }
        plugin.roster().remove(entry.uuid());
        Player target = Bukkit.getPlayer(entry.uuid());
        if (target != null) {
            target.updateCommands();
        }
        msg().send(sender(ctx), "command.removed", Messages.tag("name", entry.name()));
        return Command.SINGLE_SUCCESS;
    }

    private int roster(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = sender(ctx);
        if (plugin.roster().all().isEmpty()) {
            msg().send(sender, "command.roster-empty");
            return Command.SINGLE_SUCCESS;
        }
        msg().send(sender, "command.roster-header", Messages.tag("count", plugin.roster().all().size()));
        for (RosterEntry e : plugin.roster().all()) {
            boolean online = Bukkit.getPlayer(e.uuid()) != null;
            msg().send(sender, "command.roster-line",
                    Messages.tag("name", e.name()),
                    Messages.text("role", msg().raw("role-names." + e.role().key())),
                    Messages.text("status", msg().raw(online ? "command.status-online" : "command.status-offline")),
                    Messages.text("caught", plugin.session().isCaught(e.uuid()) ? msg().raw("command.status-caught") : ""),
                    Messages.text("sanity", sanityText(e)));
        }
        return Command.SINGLE_SUCCESS;
    }

    /** Admin-only view of hidden sanity, for tuning. Players never see it. */
    private String sanityText(RosterEntry e) {
        PlayerState st = plugin.session().peek(e.uuid());
        if (e.isKiller() || st == null || !plugin.modules().isRunning("sanity")) {
            return "";
        }
        return msg().raw("command.status-sanity").replace("<value>", String.valueOf(Math.round(st.sanity())));
    }

    private int clear(CommandContext<CommandSourceStack> ctx) {
        plugin.session().stop();
        List<RosterEntry> was = List.copyOf(plugin.roster().all());
        plugin.roster().clear();
        plugin.traps().clear();
        for (RosterEntry e : was) {
            Player p = Bukkit.getPlayer(e.uuid());
            if (p != null) {
                p.updateCommands();
            }
        }
        msg().send(sender(ctx), "command.cleared");
        return Command.SINGLE_SUCCESS;
    }

    /** Marks the block the admin is standing on. Also works through /execute as <player>. */
    private int addTrap(CommandContext<CommandSourceStack> ctx) {
        Player standing = ctx.getSource().getExecutor() instanceof Player p ? p
                : sender(ctx) instanceof Player p ? p : null;
        if (standing == null) {
            msg().send(sender(ctx), "command.trap-needs-player");
            return 0;
        }
        Block block = AmbushModule.standingOn(standing);
        boolean added = plugin.traps().add(block);
        msg().send(sender(ctx), added ? "command.trap-added" : "command.trap-exists",
                Messages.tag("x", block.getX()), Messages.tag("y", block.getY()), Messages.tag("z", block.getZ()),
                Messages.tag("count", plugin.traps().all().size()));
        return Command.SINGLE_SUCCESS;
    }

    // ---- helpers ---------------------------------------------------------------------------

    private LiteralArgumentBuilder<CommandSourceStack> admin(String name) {
        return Commands.literal(name).requires(this::isAdmin);
    }

    private boolean isAdmin(CommandSourceStack src) {
        return src.getSender().hasPermission(ADMIN);
    }

    /** A caught survivor while effects are on: they get /horror knock and nothing else. */
    private boolean isGhost(CommandSourceStack src) {
        return src.getSender() instanceof Player p && plugin.session().isActive()
                && plugin.session().isCaught(p.getUniqueId()) && plugin.modules().isRunning("loss-effects");
    }

    private SuggestionProvider<CommandSourceStack> words(String... options) {
        return (ctx, builder) -> {
            for (String o : options) {
                if (o.startsWith(builder.getRemainingLowerCase())) {
                    builder.suggest(o);
                }
            }
            return builder.buildFuture();
        };
    }

    private SuggestionProvider<CommandSourceStack> onlineNames() {
        return (ctx, builder) -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(builder.getRemainingLowerCase())) {
                    builder.suggest(p.getName());
                }
            }
            return builder.buildFuture();
        };
    }

    private SuggestionProvider<CommandSourceStack> rosterNames() {
        return (ctx, builder) -> {
            for (RosterEntry e : plugin.roster().all()) {
                if (e.name().toLowerCase().startsWith(builder.getRemainingLowerCase())) {
                    builder.suggest(e.name());
                }
            }
            return builder.buildFuture();
        };
    }

    private Messages msg() {
        return plugin.messages();
    }

    private static CommandSender sender(CommandContext<CommandSourceStack> ctx) {
        return ctx.getSource().getSender();
    }
}
