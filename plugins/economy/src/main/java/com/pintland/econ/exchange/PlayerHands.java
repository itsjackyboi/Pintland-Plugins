package com.pintland.econ.exchange;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** A player's main inventory (not armour or off-hand) as the exchange sees it. Main thread only. */
public final class PlayerHands implements ExchangeService.Hands {

    private final Player player;
    private final TokenFactory tokens;

    public PlayerHands(Player player, TokenFactory tokens) {
        this.player = player;
        this.tokens = tokens;
    }

    @Override
    public int count(Medium m) {
        int n = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (tokens.matches(m, s)) {
                n += s.getAmount();
            }
        }
        return n;
    }

    @Override
    public boolean canFit(Medium m, int qty) {
        ItemStack sample = tokens.create(m, 1);
        int max = sample.getMaxStackSize();
        long room = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (s == null || s.getType().isAir()) {
                room += max;
            } else if (s.isSimilar(sample)) {
                room += Math.max(0, max - s.getAmount());
            }
            if (room >= qty) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean take(Medium m, int qty) {
        if (count(m) < qty) {
            return false;
        }
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        int left = qty;
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack s = contents[i];
            if (!tokens.matches(m, s)) {
                continue;
            }
            int take = Math.min(left, s.getAmount());
            s.setAmount(s.getAmount() - take);
            contents[i] = s.getAmount() <= 0 ? null : s;
            left -= take;
        }
        inv.setStorageContents(contents);
        return true;
    }

    @Override
    public void give(Medium m, int qty) {
        int left = qty;
        int max = tokens.create(m, 1).getMaxStackSize();
        while (left > 0) {
            int n = Math.min(left, max);
            player.getInventory().addItem(tokens.create(m, n)).values()
                    .forEach(over -> player.getWorld().dropItemNaturally(player.getLocation(), over));
            left -= n;
        }
    }
}
