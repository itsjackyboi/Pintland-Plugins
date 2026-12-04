package com.pintland.gamenight.session;

import com.pintland.gamenight.config.Messages;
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
 * The chest menu one player votes in. Every voter has their own (it marks their own pick), and every open
 * menu is redrawn whenever anyone votes and once a second for the clock.
 */
public final class VoteMenu implements InventoryHolder {

    private static final int SIZE = 27;
    private static final int CLOCK_SLOT = 22;

    private final Vote vote;
    private final UUID viewer;
    private final Inventory inventory;
    private final int[] slots;

    VoteMenu(Vote vote, UUID viewer, Messages messages) {
        this.vote = vote;
        this.viewer = viewer;
        this.slots = slotsFor(vote.options.size());
        String titleKey = vote.kind == Vote.Kind.GAME ? "vote-menu-title" : "city-menu-title";
        this.inventory = Bukkit.createInventory(this, SIZE, messages.get(titleKey).colorIfAbsent(NamedTextColor.DARK_GRAY));
        ItemStack filler = filler();
        for (int i = 0; i < SIZE; i++) inventory.setItem(i, filler);
        redraw();
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public Vote vote() {
        return vote;
    }

    /** The option index behind an inventory slot, or -1. */
    public int optionAt(int slot) {
        for (int i = 0; i < slots.length; i++) if (slots[i] == slot) return i;
        return -1;
    }

    void redraw() {
        Integer mine = vote.choiceOf(viewer);
        int total = vote.votes.size();
        for (int i = 0; i < vote.options.size(); i++) {
            inventory.setItem(slots[i], optionItem(vote.options.get(i), vote.count(i), total, mine != null && mine == i));
        }
        inventory.setItem(CLOCK_SLOT, clock());
    }

    private ItemStack optionItem(Vote.Option o, int votes, int total, boolean chosen) {
        ItemStack item = new ItemStack(o.icon(), Math.max(1, Math.min(64, votes)));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(o.name());
        List<Component> lore = new ArrayList<>(o.lore());
        lore.add(Component.empty());
        lore.add(line("Votes: ", NamedTextColor.GRAY).append(line(votes + " ", NamedTextColor.WHITE)).append(bar(votes, total)));
        lore.add(Component.empty());
        lore.add(chosen ? line("✔ Your vote", NamedTextColor.GREEN).decorate(TextDecoration.BOLD)
                : line("▶ Click to vote", NamedTextColor.YELLOW));
        meta.lore(lore);
        meta.setEnchantmentGlintOverride(chosen);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack clock() {
        int s = Math.max(0, vote.secondsLeft);
        ItemStack item = new ItemStack(Material.CLOCK, Math.max(1, Math.min(64, s)));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line("Vote ends in " + s + "s", s <= 5 ? NamedTextColor.RED : NamedTextColor.YELLOW));
        meta.lore(List.of(line(vote.votes.size() + "/" + vote.voters.size() + " players have voted", NamedTextColor.GRAY),
                line("You can change your vote until then.", NamedTextColor.DARK_GRAY)));
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    private static Component bar(int votes, int total) {
        int filled = total == 0 ? 0 : Math.round(10f * votes / total);
        return line("|".repeat(filled), NamedTextColor.GREEN).append(line("|".repeat(10 - filled), NamedTextColor.DARK_GRAY));
    }

    @SuppressWarnings("deprecation") // setHideTooltip: still the simplest way to blank a filler pane
    private static ItemStack filler() {
        ItemStack pane = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.empty());
        meta.setHideTooltip(true);
        pane.setItemMeta(meta);
        return pane;
    }

    static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /** Choices sit centred on the middle row, two slots apart when there's room. */
    private static int[] slotsFor(int n) {
        int[] out = new int[n];
        int step = n <= 4 ? 2 : 1;
        int start = 13 - (step * (n - 1)) / 2;
        for (int i = 0; i < n; i++) out[i] = Math.max(9, Math.min(17, start + i * step));
        return out;
    }

    public static boolean isOpenFor(Player p, Vote vote) {
        return p.getOpenInventory().getTopInventory().getHolder(false) instanceof VoteMenu m && m.vote == vote;
    }
}
