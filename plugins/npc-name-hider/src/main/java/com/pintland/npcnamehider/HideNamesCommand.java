package com.pintland.npcnamehider;

import java.util.List;
import java.util.Locale;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * /hidenpcnames [on|off|toggle|hover|sight] — "on" means names hidden, "hover" means shown only when looked at,
 * "sight" means shown only while in clear line of sight.
 */
final class HideNamesCommand implements TabExecutor {
    private static final List<String> MODES = List.of("on", "off", "toggle", "hover", "sight");

    private final NameplateState state;
    private final Runnable onModeChange;

    HideNamesCommand(NameplateState state, Runnable onModeChange) {
        this.state = state;
        this.onModeChange = onModeChange;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 1) {
            return usage(sender, label);
        }
        String mode = args.length == 0 ? "toggle" : args[0].toLowerCase(Locale.ROOT);
        NameplateState.Mode target;
        switch (mode) {
            case "on" -> target = NameplateState.Mode.HIDDEN;
            case "off" -> target = NameplateState.Mode.SHOWN;
            case "hover" -> target = NameplateState.Mode.HOVER;
            case "sight" -> target = NameplateState.Mode.SIGHT;
            case "toggle" -> target = state.isHidden() ? NameplateState.Mode.SHOWN : NameplateState.Mode.HIDDEN;
            default -> {
                return usage(sender, label);
            }
        }

        NameplateState.Mode previous = state.getMode();
        if (target == NameplateState.Mode.SHOWN) {
            if (previous == NameplateState.Mode.SHOWN) {
                send(sender, "NPC names are already shown.", NamedTextColor.YELLOW);
                return true;
            }
            int count = state.showAll();
            send(sender, "Restored names on " + plural(count) + ".", NamedTextColor.GREEN);
        } else {
            int count = state.hideAll(target);
            String message;
            if (target == previous) {
                message = switch (target) {
                    case HOVER -> "Names were already hover-only";
                    case SIGHT -> "Names were already sight-only";
                    default -> "Names were already hidden";
                } + "; re-applied to " + plural(count) + ".";
            } else if (target == NameplateState.Mode.HOVER) {
                message = "Names on " + plural(count) + " now only show when you look at them.";
            } else if (target == NameplateState.Mode.SIGHT) {
                message = "Names on " + plural(count) + " now only show when you can see them.";
            } else {
                message = "Hid names on " + plural(count) + ".";
            }
            send(sender, message, NamedTextColor.GREEN);
        }
        onModeChange.run();
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return MODES.stream().filter(m -> m.startsWith(prefix)).toList();
    }

    private static boolean usage(CommandSender sender, String label) {
        send(sender, "Usage: /" + label + " [on|off|toggle|hover|sight]", NamedTextColor.RED);
        return true;
    }

    private static String plural(int count) {
        return count + (count == 1 ? " NPC" : " NPCs");
    }

    private static void send(CommandSender sender, String message, NamedTextColor color) {
        sender.sendMessage(Component.text(message, color));
    }
}
