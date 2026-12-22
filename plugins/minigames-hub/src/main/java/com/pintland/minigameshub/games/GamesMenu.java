package com.pintland.minigameshub.games;

import com.pintland.minigameshub.MinigamesHubPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** /minigames games: every installed game, whether it's ready, and a click to switch it on or off. */
public final class GamesMenu implements InventoryHolder {

    private final MinigamesHubPlugin plugin;
    private final List<GameRegistry.Installed> games;
    private final Inventory inventory;

    public GamesMenu(MinigamesHubPlugin plugin) {
        this.plugin = plugin;
        List<GameRegistry.Installed> all = plugin.games().installed();
        List<GameRegistry.Refused> refused = plugin.games().refused();
        this.games = all.subList(0, Math.min(45, all.size()));
        int rows = Math.max(1, Math.min(6, (games.size() + refused.size() + 8) / 9));
        this.inventory = Bukkit.createInventory(this, rows * 9, Component.text("Minigames"));
        draw();
        int slot = games.size();
        for (GameRegistry.Refused r : refused) {
            if (slot >= inventory.getSize()) break;
            inventory.setItem(slot++, item(Material.BARRIER, text(r.what(), NamedTextColor.RED).decorate(TextDecoration.BOLD),
                    lines("Refused, from " + r.plugin().getName() + ":", r.why())));
        }
    }

    private void draw() {
        for (int i = 0; i < games.size(); i++) {
            GameRegistry.Installed g = games.get(i);
            boolean off = plugin.games().isOff(g.id());
            String why = plugin.session().whyNot(g, Math.max(g.minPlayers(), plugin.settings().minPlayers()));
            List<Component> lore = new ArrayList<>();
            for (String d : g.description()) lore.add(text(d, NamedTextColor.GRAY));
            lore.add(Component.empty());
            if (off) {
                lore.add(text("Switched off", NamedTextColor.RED));
                if (plugin.games().offReason(g.id()) != null) lore.addAll(lines("", plugin.games().offReason(g.id())));
            } else if (why != null) {
                lore.addAll(lines("Not ready:", why));
            } else {
                lore.add(text("Ready to play", NamedTextColor.GREEN));
            }
            lore.add(text("From " + g.plugin().getName() + " " + g.plugin().getPluginMeta().getVersion(), NamedTextColor.DARK_GRAY));
            lore.add(Component.empty());
            lore.add(text(off ? "▶ Click to switch on" : "▶ Click to switch off", NamedTextColor.YELLOW));
            inventory.setItem(i, item(off ? Material.GRAY_DYE : g.icon(), text(g.name(), off ? NamedTextColor.GRAY
                    : why != null ? NamedTextColor.YELLOW : NamedTextColor.GREEN).decorate(TextDecoration.BOLD), lore));
        }
    }

    public void click(Player p, int slot) {
        if (slot < 0 || slot >= games.size() || !p.hasPermission("minigames.admin")) return;
        GameRegistry.Installed g = games.get(slot);
        boolean off = !plugin.games().isOff(g.id());
        plugin.games().setOff(g.id(), off);
        plugin.getLogger().info(p.getName() + " switched " + g.name() + (off ? " off." : " on."));
        draw();
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    private static ItemStack item(Material icon, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(icon);
        item.editMeta(m -> {
            m.displayName(name);
            m.lore(lore);
            m.addItemFlags(ItemFlag.values());
        });
        return item;
    }

    private static Component text(String s, NamedTextColor color) {
        return Component.text(s, color).decoration(TextDecoration.ITALIC, false);
    }

    /** A heading and a reason, wrapped so it fits on a tooltip. */
    private static List<Component> lines(String heading, String text) {
        List<Component> out = new ArrayList<>();
        if (!heading.isEmpty()) out.add(text(heading, NamedTextColor.RED));
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() + word.length() > 38) {
                out.add(text(line.toString(), NamedTextColor.GRAY));
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        out.add(text(line.toString(), NamedTextColor.GRAY));
        return out;
    }
}
