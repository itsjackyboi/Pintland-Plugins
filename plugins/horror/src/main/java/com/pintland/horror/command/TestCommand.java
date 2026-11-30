package com.pintland.horror.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.config.Messages;
import com.pintland.horror.effects.AmbushBudget;
import com.pintland.horror.effects.IllusionPicker;
import com.pintland.horror.effects.ScreenImages;
import com.pintland.horror.module.EndModule;
import com.pintland.horror.session.Tier;
import com.pintland.horror.test.ScareLab;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import org.bukkit.entity.Player;

/**
 * /horrortest: plays any single scare on yourself so you can see and hear it in isolation. Works
 * with effects on or off and without being tagged. Admin only, and hidden from everyone else the
 * same way /horror is.
 */
public final class TestCommand {

    private final HorrorPlugin plugin;
    private final ScareLab lab;

    public TestCommand(HorrorPlugin plugin, ScareLab lab) {
        this.plugin = plugin;
        this.lab = lab;
    }

    public void register() {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                event -> event.registrar().register(build(), "Try one horror effect on yourself", List.of()));
    }

    private LiteralCommandNode<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("horrortest")
                .requires(src -> src.getSender().hasPermission(HorrorCommand.ADMIN))
                .executes(ctx -> say(ctx, "test.help"));

        // static <tier> [seconds], static sweep [seconds]
        LiteralArgumentBuilder<CommandSourceStack> stat = Commands.literal("static");
        for (Tier tier : List.of(Tier.FAR, Tier.MID, Tier.CLOSE, Tier.IMMINENT)) {
            String name = tier.name().toLowerCase(Locale.ROOT);
            stat.then(Commands.literal(name)
                    .executes(ctx -> play(ctx, "static " + name, p -> lab.staticTier(p, tier, 6, false)))
                    .then(Commands.literal("walled")
                            .executes(ctx -> play(ctx, "static " + name + " (through a wall)", p -> lab.staticTier(p, tier, 6, true))))
                    .then(seconds((ctx, s) -> play(ctx, "static " + name, p -> lab.staticTier(p, tier, s, false)))));
        }
        stat.then(Commands.literal("sweep")
                .executes(ctx -> play(ctx, "static sweep (a killer walking up to you)", p -> lab.staticSweep(p, 20)))
                .then(seconds((ctx, s) -> play(ctx, "static sweep (a killer walking up to you)", p -> lab.staticSweep(p, s)))));
        root.then(stat);

        root.then(Commands.literal("lie")
                .then(Commands.literal("burst").executes(ctx -> play(ctx, "false static burst", lab::lieBurst)))
                .then(Commands.literal("dropout").executes(ctx -> play(ctx, "static dropout", lab::lieDropout)))
                .then(Commands.literal("heartbeat").executes(ctx -> play(ctx, "erratic heartbeat", lab::lieHeartbeat))));

        root.then(Commands.literal("footsteps").executes(ctx -> play(ctx, "killer footsteps", lab::footsteps)));

        root.then(Commands.literal("catch").executes(ctx -> play(ctx, "catch scare", p -> plugin.catchModule().playScare(p))));
        root.then(Commands.literal("hit").executes(ctx -> play(ctx, "killer hit (no damage)", lab::hit)));

        LiteralArgumentBuilder<CommandSourceStack> illusion = Commands.literal("illusion");
        for (IllusionPicker.Kind kind : IllusionPicker.Kind.values()) {
            illusion.then(Commands.literal(kind.key()).executes(ctx -> tryPlay(ctx, "illusion " + kind.key(),
                    p -> plugin.illusionModule().play(p, kind),
                    kind == IllusionPicker.Kind.FIGURE ? "test.no-room-figure" : "test.failed")));
        }
        root.then(illusion);

        root.then(Commands.literal("figure")
                .executes(ctx -> tryPlay(ctx, "figure close-up (15 s)", p -> lab.figureCloseUp(p, 15), "test.no-room-closeup"))
                .then(seconds((ctx, s) -> tryPlay(ctx, "figure close-up (" + s + " s)", p -> lab.figureCloseUp(p, s), "test.no-room-closeup"))));

        LiteralArgumentBuilder<CommandSourceStack> ambush = Commands.literal("ambush");
        for (AmbushBudget.Type type : AmbushBudget.Type.values()) {
            ambush.then(Commands.literal(type.key()).executes(ctx -> tryPlay(ctx, "ambush " + type.key(),
                    p -> plugin.ambushModule().play(p, type),
                    type == AmbushBudget.Type.FIGURE ? "test.no-room-ambush" : "test.failed")));
        }
        root.then(ambush);

        root.then(Commands.literal("scream").executes(ctx -> play(ctx, "catch scream (15 blocks away)", lab::scream)));
        root.then(Commands.literal("knock").executes(ctx -> play(ctx, "ghost knock (behind you)", lab::knock)));

        root.then(Commands.literal("title")
                .then(Commands.literal("loss").executes(ctx -> play(ctx, "loss title",
                        p -> p.showTitle(plugin.endModule().title(EndModule.Outcome.LOSS)))))
                .then(Commands.literal("win").executes(ctx -> play(ctx, "win title",
                        p -> p.showTitle(plugin.endModule().title(EndModule.Outcome.WIN))))));

        root.then(Commands.literal("image")
                .then(Commands.argument("image", StringArgumentType.word())
                        .suggests((ctx, b) -> {
                            for (String name : imageNames()) {
                                if (name.startsWith(b.getRemainingLowerCase())) {
                                    b.suggest(name);
                                }
                            }
                            return b.buildFuture();
                        })
                        .executes(ctx -> image(ctx, 5))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 60))
                                .executes(ctx -> image(ctx, IntegerArgumentType.getInteger(ctx, "seconds"))))));

        root.then(Commands.literal("pack").executes(this::pack));
        root.then(Commands.literal("stop").executes(ctx -> {
            if (ctx.getSource().getSender() instanceof Player p) {
                lab.stop(p);
                p.clearTitle();
            }
            return say(ctx, "test.stopped");
        }));
        return root.build();
    }

    // ---- handlers --------------------------------------------------------------------------

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, Integer> seconds(
            BiFunction<CommandContext<CommandSourceStack>, Integer, Integer> run) {
        return Commands.argument("seconds", IntegerArgumentType.integer(1, 120))
                .executes(ctx -> run.apply(ctx, IntegerArgumentType.getInteger(ctx, "seconds")));
    }

    private int play(CommandContext<CommandSourceStack> ctx, String name, java.util.function.Consumer<Player> effect) {
        return tryPlay(ctx, name, p -> {
            effect.accept(p);
            return true;
        }, "test.failed");
    }

    private int tryPlay(CommandContext<CommandSourceStack> ctx, String name,
                        java.util.function.Predicate<Player> effect, String failKey) {
        if (!(ctx.getSource().getSender() instanceof Player p)) {
            return say(ctx, "test.players-only");
        }
        if (effect.test(p)) {
            plugin.messages().send(p, "test.playing", Messages.tag("name", name));
            return Command.SINGLE_SUCCESS;
        }
        plugin.messages().send(p, failKey, Messages.tag("name", name));
        return 0;
    }

    /** catch1..N and ambush1..N, from catch.frames and ambush.flash.images in config.yml. */
    private List<String> imageNames() {
        List<String> names = new ArrayList<>();
        int n = plugin.getConfig().getStringList("catch.frames").size();
        for (int i = 1; i <= n; i++) {
            names.add("catch" + i);
        }
        n = plugin.getConfig().getStringList("ambush.flash.images").size();
        for (int i = 1; i <= n; i++) {
            names.add("ambush" + i);
        }
        return names;
    }

    private int image(CommandContext<CommandSourceStack> ctx, int seconds) {
        String name = StringArgumentType.getString(ctx, "image").toLowerCase(Locale.ROOT);
        String list = name.startsWith("catch") ? "catch.frames" : name.startsWith("ambush") ? "ambush.flash.images" : null;
        String glyph = null;
        if (list != null) {
            try {
                int index = Integer.parseInt(name.replaceAll("\\D", "")) - 1;
                List<String> hexes = plugin.getConfig().getStringList(list);
                glyph = index >= 0 && index < hexes.size() ? ScreenImages.glyph(hexes.get(index)) : null;
            } catch (NumberFormatException ignored) {
                // falls through to the error below
            }
        }
        if (glyph == null) {
            plugin.messages().send(ctx.getSource().getSender(), "test.unknown-image",
                    Messages.tag("names", String.join(", ", imageNames())));
            return 0;
        }
        String g = glyph;
        return play(ctx, "image " + name + " for " + seconds + "s", p -> plugin.screen().flash(p, g, seconds * 20));
    }

    private int pack(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getSender() instanceof Player p)) {
            return say(ctx, "test.players-only");
        }
        if (!plugin.packs().send(p)) {
            return say(ctx, "test.pack-none");
        }
        plugin.messages().send(p, "test.pack-sent", Messages.tag("url", plugin.packs().urlFor(p)),
                Messages.tag("sha1", plugin.packs().currentHash()));
        return Command.SINGLE_SUCCESS;
    }

    private int say(CommandContext<CommandSourceStack> ctx, String key) {
        plugin.messages().send(ctx.getSource().getSender(), key);
        return Command.SINGLE_SUCCESS;
    }
}
