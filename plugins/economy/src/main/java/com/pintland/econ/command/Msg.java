package com.pintland.econ.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Chat helpers shared by the subcommands. */
final class Msg {

    private Msg() {
    }

    static void ok(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.GREEN));
    }

    static void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.RED));
    }

    static void info(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.GRAY));
    }

    static void header(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.GOLD));
    }

    static void line(CommandSender sender, String key, String value) {
        sender.sendMessage(Component.text()
                .append(Component.text(" " + key, NamedTextColor.YELLOW))
                .append(Component.text(" " + value, NamedTextColor.WHITE))
                .build());
    }

    static List<String> filter(Stream<String> options, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
    }
}
