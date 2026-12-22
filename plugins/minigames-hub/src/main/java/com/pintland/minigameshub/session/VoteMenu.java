package com.pintland.minigameshub.session;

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
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The pop-up one player votes in: a row per question. Everyone has their own (it marks their own pick), and every
 * open one is redrawn whenever anyone votes and once a second for the clock.
 */
public final class VoteMenu implements InventoryHolder {

    private final Vote vote;
    private final UUID viewer;
    private final Inventory inventory;
    private final int clockSlot;

    VoteMenu(Vote vote, UUID viewer, Component title) {
        this.vote = vote;
        this.viewer = viewer;
        int rows = vote.questions.size() == 1 ? 3 : vote.questions.size() * 2 + 1;
        this.clockSlot = rows * 9 - 5;
        this.inventory = Bukkit.createInventory(this, rows * 9, title.colorIfAbsent(NamedTextColor.DARK_GRAY));
        ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, Component.empty(), List.of());
        filler.editMeta(m -> m.setHideTooltip(true));
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, filler);
        redraw();
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    Vote vote() {
        return vote;
    }

    /** Choices sit centred on their question's row, two apart. */
    private int slot(int question, int choice) {
        int middle = question * 18 + 13;
        return middle - (vote.questions.get(question).choices.size() - 1) + choice * 2;
    }

    /** {question, choice} behind an inventory slot, or null. */
    int[] at(int slot) {
        for (int q = 0; q < vote.questions.size(); q++) {
            for (int c = 0; c < vote.questions.get(q).choices.size(); c++) if (slot(q, c) == slot) return new int[]{q, c};
        }
        return null;
    }

    void redraw() {
        for (int q = 0; q < vote.questions.size(); q++) {
            Vote.Question question = vote.questions.get(q);
            Integer mine = question.votes.get(viewer);
            if (vote.questions.size() > 1) {
                inventory.setItem(q * 18 + 4, item(Material.OAK_SIGN, line(question.title, NamedTextColor.YELLOW), List.of()));
            }
            for (int c = 0; c < question.choices.size(); c++) {
                Vote.Choice o = question.choices.get(c);
                int votes = question.count(c);
                boolean chosen = mine != null && mine == c;
                List<Component> lore = new ArrayList<>(o.lore());
                if (!lore.isEmpty()) lore.add(Component.empty());
                lore.add(line("Votes: ", NamedTextColor.GRAY).append(line(String.valueOf(votes), NamedTextColor.WHITE)));
                lore.add(chosen ? line("✔ Your choice", NamedTextColor.GREEN) : line("▶ Click to choose", NamedTextColor.YELLOW));
                ItemStack item = item(o.icon(), o.title(), lore);
                item.setAmount(Math.max(1, Math.min(item.getMaxStackSize(), votes)));
                item.editMeta(m -> m.setEnchantmentGlintOverride(chosen));
                inventory.setItem(slot(q, c), item);
            }
        }
        int s = Math.max(0, vote.secondsLeft);
        ItemStack clock = item(Material.CLOCK, line(s + " seconds left", s <= 5 ? NamedTextColor.RED : NamedTextColor.YELLOW),
                List.of(line(vote.votedCount() + " of " + vote.voters.size() + " players have voted", NamedTextColor.GRAY)));
        clock.setAmount(Math.max(1, Math.min(64, s)));
        inventory.setItem(clockSlot, clock);
    }

    static ItemStack item(Material icon, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(icon);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static Component heading(String text, NamedTextColor color) {
        return line(text, color).decorate(TextDecoration.BOLD);
    }

    static boolean isOpenFor(Player p, Vote vote) {
        return p.getOpenInventory().getTopInventory().getHolder(false) instanceof VoteMenu m && m.vote == vote;
    }
}
