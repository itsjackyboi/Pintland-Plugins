package com.pintland.econ.wage;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.OptionalLong;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs on the main thread every wages.check-interval-seconds and settles every
 * wage whose interval has passed. "Settled" means paid OR skipped: a skipped wage
 * is not owed later, and after downtime each NPC is settled at most once
 * (no backpay pile-up). The clock is persisted, so restarts don't reset it.
 */
public final class WageScheduler implements Runnable {

    private final PintEconPlugin plugin;
    private final CitizensBridge citizens;
    private final Logger log;
    /** Problems already logged, so a broken entry warns once per reload instead of every tick. */
    private final Set<String> warned = new HashSet<>();

    public WageScheduler(PintEconPlugin plugin, CitizensBridge citizens) {
        this.plugin = plugin;
        this.citizens = citizens;
        this.log = plugin.getLogger();
    }

    @Override
    public void run() {
        long now = System.currentTimeMillis();
        TreasuryStore store = plugin.store();
        for (WageEntry entry : plugin.wages().all()) {
            try {
                tick(entry, store, now);
            } catch (TreasuryStore.StorageException e) {
                log.log(Level.SEVERE, "[Wage] Database error for NPC " + entry.npcId() + "; will retry next check.", e);
            }
        }
    }

    private void tick(WageEntry entry, TreasuryStore store, long now) throws TreasuryStore.StorageException {
        int id = entry.npcId();
        String npcName = citizens.npcName(id);
        if (npcName == null) {
            warnOnce(id + ":npc", "[Wage] NPC " + id + " no longer exists in Citizens; its wage is paused (entry kept in wages.yml).");
            return;
        }
        if (!plugin.treasury().isTown(entry.town())) {
            warnOnce(id + ":town", "[Wage] NPC " + id + " (" + npcName + ") pays into unknown town '" + entry.town() + "'; paused.");
            return;
        }
        if (entry.payer().isTown() && !plugin.treasury().isTown(entry.payer().townId())) {
            warnOnce(id + ":payer", "[Wage] NPC " + id + " (" + npcName + ") is paid by unknown town '"
                    + entry.payer().townId() + "'; paused.");
            return;
        }

        OptionalLong last = store.wageLastSettled(id);
        if (last.isEmpty()) {
            // Hand-added to wages.yml: start the clock now, first payout after one interval.
            store.setWageLastSettled(id, now);
            return;
        }
        if (!entry.isDue(last.getAsLong(), now)) {
            return;
        }

        // Mark settled BEFORE paying: if this write fails, nothing is paid (retried next check);
        // if the payment then fails on storage, the old time is restored. Either way a payer is
        // never charged twice for one interval.
        store.setWageLastSettled(id, now);

        String label = "NPC " + id + " (" + npcName + ")";
        String reason = "wage for npc " + id + " (" + npcName + ") from " + entry.payer().describe();
        TxResult result = entry.payer().isTown()
                ? plugin.treasury().transfer(entry.payer().townId(), entry.town(), entry.amount(), LedgerType.WAGE, reason, "npc:" + id)
                : plugin.treasury().collectFromPlayer(payerPlayer(entry), entry.town(), entry.amount(), LedgerType.WAGE, reason, "npc:" + id);

        switch (result.status()) {
            case OK -> {
                log.info("[Wage] PAID " + label + ": " + entry.payer().describe() + " -> " + entry.town()
                        + " " + Money.plain(entry.amount()));
                if (plugin.playerShops() != null) {
                    plugin.playerShops().wagePaid(id, entry.amount()); // a shop clerk: staffing + P&L (Tier 3b P5)
                }
            }
            case INSUFFICIENT_FUNDS, PAYER_REFUSED -> {
                String has = payerBalance(entry);
                log.warning("[Wage] SKIP " + label + ": payer " + entry.payer().describe() + " has " + has
                        + " < " + Money.plain(entry.amount()) + " (" + result.status() + ")");
                notifySkip(entry, npcName, has);
                if (entry.payer().isTown() && plugin.health() != null) {
                    plugin.health().obligationFailed(entry.payer().townId(), "wage for NPC " + id + " (" + npcName + ")");
                }
            }
            default -> {
                store.setWageLastSettled(id, last.getAsLong());
                log.warning("[Wage] " + label + " not settled (" + result.status() + "); will retry next check.");
            }
        }
    }

    private OfflinePlayer payerPlayer(WageEntry entry) {
        return Bukkit.getOfflinePlayer(entry.payer().playerId());
    }

    private String payerBalance(WageEntry entry) {
        if (entry.payer().isTown()) {
            OptionalLong b = plugin.treasury().getBalance(entry.payer().townId());
            return b.isPresent() ? Money.plain(b.getAsLong()) : "?";
        }
        return Money.plain(Money.fromDouble(plugin.treasury().economy().getBalance(payerPlayer(entry))));
    }

    private void notifySkip(WageEntry entry, String npcName, String has) {
        Component msg = Component.text("[PintEcon] Couldn't pay " + npcName + "'s wage of "
                + plugin.config().money(entry.amount()) + " (you have " + has + "). This payout was skipped.",
                NamedTextColor.RED);
        if (!entry.payer().isTown()) {
            Player p = Bukkit.getPlayer(entry.payer().playerId());
            if (p != null) {
                p.sendMessage(msg);
            }
            return;
        }
        if (plugin.config().notifyAdminsOnTownSkip()) {
            Component adminMsg = Component.text("[PintEcon] Town " + entry.payer().townId() + " couldn't pay "
                    + npcName + "'s wage of " + plugin.config().money(entry.amount()) + " (treasury has " + has + ").",
                    NamedTextColor.RED);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission("pintecon.admin")) {
                    p.sendMessage(adminMsg);
                }
            }
        }
    }

    private void warnOnce(String key, String message) {
        if (warned.add(key)) {
            log.warning(message);
        }
    }
}
