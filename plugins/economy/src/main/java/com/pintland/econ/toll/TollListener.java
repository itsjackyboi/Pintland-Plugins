package com.pintland.econ.toll;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TxResult;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

import java.util.Set;

/**
 * Charges a toll when a player ENTERS a toll region: on foot (PlayerMoveEvent) or
 * riding a boat/horse/minecart (VehicleMoveEvent, which is what fires for riders).
 *
 * Deliberate design for this version: an unpaid toll never blocks movement. The
 * player is let through, told, and the miss is logged as [Toll] UNPAID.
 */
public final class TollListener implements Listener {

    private final PintEconPlugin plugin;
    private final WorldGuardBridge wg;
    private final TollCooldowns cooldowns;

    public TollListener(PintEconPlugin plugin, WorldGuardBridge wg, TollCooldowns cooldowns) {
        this.plugin = plugin;
        this.wg = wg;
        this.cooldowns = cooldowns;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        check(event.getPlayer(), event.getFrom(), event.getTo());
    }

    /**
     * Teleporting INTO a toll zone (ender pearl, chorus fruit, /tpa, /home...) is charged
     * too when tolls.charge-on-teleport is on; otherwise pearls and /tpa skip every toll.
     * PlayerTeleportEvent has its own handler list, so onMove never sees teleports.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (plugin.config().chargeTollOnTeleport()) {
            check(event.getPlayer(), event.getFrom(), event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVehicleMove(VehicleMoveEvent event) {
        for (Entity passenger : event.getVehicle().getPassengers()) {
            if (passenger instanceof Player player) {
                check(player, event.getFrom(), event.getTo());
            }
        }
    }

    private void check(Player player, Location from, Location to) {
        if (to == null || sameBlock(from, to) || !plugin.config().tollsEnabled() || plugin.tolls().all().isEmpty()) {
            return;
        }
        String world = to.getWorld().getName();
        if (plugin.tolls().all().stream().noneMatch(z -> z.world().equals(world))) {
            return;
        }
        if (player.hasPermission("pintecon.toll.bypass")) {
            return;
        }
        Set<String> toRegions = wg.regionIdsAt(to);
        if (toRegions.isEmpty()) {
            return;
        }
        Set<String> fromRegions = from.getWorld().equals(to.getWorld()) ? wg.regionIdsAt(from) : Set.of();
        for (TollZone zone : plugin.tolls().all()) {
            if (zone.world().equals(world) && toRegions.contains(zone.region()) && !fromRegions.contains(zone.region())) {
                enter(player, zone);
            }
        }
    }

    private void enter(Player player, TollZone zone) {
        long now = System.currentTimeMillis();
        if (!cooldowns.shouldCharge(player.getUniqueId(), zone.name(), now, zone.cooldownMillis())) {
            plugin.debug("[Toll] " + player.getName() + " entered " + zone.name() + " within cooldown; free.");
            return;
        }
        TxResult result = plugin.treasury().collectFromPlayer(player, zone.town(), zone.fee(), LedgerType.TOLL,
                "toll " + zone.name(), player.getName());
        String fee = plugin.config().money(zone.fee());
        String townName = plugin.treasury().town(zone.town()) != null
                ? plugin.treasury().town(zone.town()).displayName() : zone.town();
        switch (result.status()) {
            case OK -> {
                plugin.getLogger().info("[Toll] PAID " + player.getName() + " " + Money.plain(zone.fee())
                        + " at " + zone.name() + " -> " + zone.town());
                tell(player, Component.text("Paid a " + fee + " toll to " + townName + ".", NamedTextColor.GOLD));
            }
            case INSUFFICIENT_FUNDS, PAYER_REFUSED -> {
                plugin.getLogger().warning("[Toll] UNPAID " + player.getName() + " could not pay "
                        + Money.plain(zone.fee()) + " at " + zone.name() + " (" + result.status() + "); let through.");
                tell(player, Component.text("You couldn't afford the " + fee + " toll to " + townName
                        + ". You've been let through, but it's been noted.", NamedTextColor.RED));
            }
            default -> plugin.getLogger().warning("[Toll] Toll " + zone.name() + " for " + player.getName()
                    + " failed (" + result.status() + "); not charged.");
        }
    }

    private void tell(Player player, Component message) {
        if (plugin.config().notifyTollPlayer()) {
            player.sendMessage(message);
        }
    }

    private static boolean sameBlock(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()
                && a.getWorld().equals(b.getWorld());
    }
}
