package com.pintland.shootordie.listener;

import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.Keys;
import com.pintland.shootordie.game.GameState;
import com.pintland.shootordie.game.ItemFactory;
import com.pintland.shootordie.game.LeaveMode;
import com.pintland.shootordie.game.Match;
import com.pintland.shootordie.game.SupportItem;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

public final class GameListener implements Listener {

    /** Blocks that can hold an item without opening a GUI. */
    private static final Set<Material> ITEM_HOLDERS = EnumSet.of(
            Material.DECORATED_POT, Material.CHISELED_BOOKSHELF, Material.FLOWER_POT, Material.LECTERN,
            Material.JUKEBOX, Material.COMPOSTER, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.VAULT,
            Material.TRIAL_SPAWNER, Material.SPAWNER, Material.RESPAWN_ANCHOR, Material.CAULDRON,
            Material.WATER_CAULDRON, Material.LAVA_CAULDRON, Material.POWDER_SNOW_CAULDRON);

    private final ShootOrDiePlugin plugin;

    public GameListener(ShootOrDiePlugin plugin) {
        this.plugin = plugin;
    }

    private Match matchOf(Player p) {
        return plugin.arenas().matchOf(p);
    }

    private static String entityArena(Entity e) {
        return e.getPersistentDataContainer().get(Keys.ENTITY, PersistentDataType.STRING);
    }

    // ------------------------------------------------------------------ join / quit / world

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        p.setWorldBorder(null);
        if (plugin.states().has(p.getUniqueId()) && matchOf(p) == null) {
            // Crash/restart while they were in a match: give everything back.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && matchOf(p) == null) plugin.states().restore(p, null, true);
            }, 2L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Match m = matchOf(e.getPlayer());
        if (m != null && !m.hosted()) m.leave(e.getPlayer(), LeaveMode.QUIT); // the minigames hub tells us itself
        e.getPlayer().setWorldBorder(null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m != null && !m.hosted() && p.getWorld() != m.world()) m.leave(p, LeaveMode.EXTERNAL);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m == null || m.isInternalTeleport(p)) return;
        Location to = e.getTo();
        String cause = e.getCause().name();
        switch (cause) {
            case "ENDER_PEARL" -> {
                if (!m.roundActive() || !m.isAlive(p)) {
                    e.setCancelled(true);
                    return;
                }
                m.markPearlLanding(p);
                if (!m.insideBorder(to, 0.5)) e.setTo(m.safeInside(to, 1.5));
            }
            case "CHORUS_FRUIT", "CONSUMABLE_EFFECT" -> {
                if (!m.roundActive() || !m.isAlive(p)) {
                    e.setCancelled(true);
                    return;
                }
                if (!m.insideBorder(to, 0.5)) {
                    Location alt = null;
                    for (int i = 0; i < 16 && alt == null; i++) {
                        Location c = p.getLocation().clone().add((Math.random() - 0.5) * 16, 0, (Math.random() - 0.5) * 16);
                        if (m.insideBorder(c, 1.0)) alt = m.safeInside(c, 1.0);
                    }
                    if (alt != null && m.insideBorder(alt, 0.5)) e.setTo(alt);
                    else e.setCancelled(true);
                }
            }
            case "SPECTATE" -> {
                if (to.getWorld() != m.world() || !m.insideBorder(to, 0)) e.setCancelled(true);
            }
            case "NETHER_PORTAL", "END_PORTAL", "END_GATEWAY" -> e.setCancelled(true);
            default -> {
                if (m.hosted()) return; // the minigames hub decides
                // Another plugin or a command moved them away from the arena: release them cleanly.
                boolean away = to.getWorld() != m.world()
                        || (m.state() != GameState.WAITING && m.outsideDistance(to) > 16);
                if (away) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (p.isOnline() && matchOf(p) == m) m.leave(p, LeaveMode.EXTERNAL);
                    });
                }
            }
        }
    }

    // ------------------------------------------------------------------ movement

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m == null || !m.frozen() || !m.isAlive(p)) return;
        m.checkFrozenDrift(p, e.getTo());
    }

    // ------------------------------------------------------------------ damage

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        Entity victim = e.getEntity();

        if (e instanceof EntityDamageByEntityEvent ede) {
            Entity damager = ede.getDamager();
            // Our celebration fireworks never hurt anyone.
            if (damager instanceof Firework && entityArena(damager) != null) {
                e.setCancelled(true);
                return;
            }
            // Match players can't hurt anything outside their match (mobs, armor stands, other players).
            Player attacker = damager instanceof Player p ? p
                    : damager instanceof Projectile proj && proj.getShooter() instanceof Player p2 ? p2 : null;
            if (attacker != null) {
                Match am = matchOf(attacker);
                if (am != null && (!(victim instanceof Player vp) || matchOf(vp) != am)) {
                    e.setCancelled(true);
                    return;
                }
            }
        }

        if (victim instanceof Item item && entityArena(item) != null) {
            e.setCancelled(true);
            return;
        }
        if (!(victim instanceof Player player)) return;
        Match m = matchOf(player);
        if (m != null) m.handleDamage(e, player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Entity remover = e.getRemover();
        Player p = remover instanceof Player pl ? pl
                : remover instanceof Projectile proj && proj.getShooter() instanceof Player p2 ? p2 : null;
        if (p != null && matchOf(p) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m == null) return;
        // Nothing ever drops: their real items are in the snapshot, game items are disposable.
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        e.deathMessage(null);
        m.handleRealDeath(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && p.isDead()) p.spigot().respawn();
        }, 2L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m == null) return;
        Location l = m.respawnLocation();
        if (l != null) e.setRespawnLocation(l);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && matchOf(p) == m) m.handleRespawn(p);
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && matchOf(p) != null) {
            e.setCancelled(true);
            p.setFoodLevel(20);
            p.setSaturation(20);
        }
    }

    // ------------------------------------------------------------------ weapon / projectiles

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(EntityPickupItemEvent e) {
        Item item = e.getItem();
        String arena = entityArena(item);
        boolean weapon = ItemFactory.isWeapon(item.getItemStack());

        if (!(e.getEntity() instanceof Player p)) {
            if (arena != null || weapon) e.setCancelled(true);
            return;
        }
        Match m = matchOf(p);

        if (weapon) {
            Match owner = arena == null ? null : plugin.arenas().match(arena);
            if (owner == null) { // orphaned weapon from an old run
                e.setCancelled(true);
                item.remove();
                return;
            }
            if (m != owner) {
                e.setCancelled(true);
                return;
            }
            owner.handleWeaponPickup(p, item, e);
            return;
        }

        if (arena != null) {
            Match owner = plugin.arenas().match(arena);
            if (owner == null || m != owner || !owner.roundActive() || !owner.isAlive(p) || !owner.isOurDrop(item)) {
                e.setCancelled(true);
                if (owner == null || !owner.owns(item)) item.remove();
            }
            return;
        }
        // Random world items: match players can't pick them up.
        if (m != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onArrowPickup(PlayerPickupArrowEvent e) {
        Player p = e.getPlayer();
        AbstractArrow arrow = e.getArrow();
        Match m = matchOf(p);
        if (arrow instanceof Trident t && ItemFactory.isWeapon(t.getItemStack())) {
            e.setCancelled(true);
            if (m != null && m.isHolder(p)) m.returnTrident(p);
            return;
        }
        if (m != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (!(e.getEntity() instanceof Trident t) || !ItemFactory.isWeapon(t.getItemStack())) return;
        if (!(t.getShooter() instanceof Player p)) {
            e.setCancelled(true);
            return;
        }
        Match m = matchOf(p);
        if (m == null) {
            e.setCancelled(true);
            return;
        }
        m.handleLaunch(t, p, e);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onProjectileHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof Trident t) || !ItemFactory.isWeapon(t.getItemStack())) return;
        if (!(t.getShooter() instanceof Player p)) return;
        Match m = matchOf(p);
        if (m == null) {
            e.setCancelled(true);
            t.remove();
            return;
        }
        m.handleTridentHit(e, t);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        Match m = matchOf(e.getPlayer());
        if (m == null) return;
        Entity caught = e.getCaught();
        // Rods pull players, never the trident or the drops.
        if (caught instanceof Item it && (entityArena(it) != null || ItemFactory.isWeapon(it.getItemStack()))) {
            e.setCancelled(true);
            e.getHook().remove();
        } else if (caught != null && !(caught instanceof Player cp && matchOf(cp) == m)) {
            e.setCancelled(true);
            e.getHook().remove();
        }
    }

    // ------------------------------------------------------------------ item entity protection

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHopper(InventoryPickupItemEvent e) {
        if (entityArena(e.getItem()) != null || ItemFactory.isWeapon(e.getItem().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMerge(ItemMergeEvent e) {
        if (entityArena(e.getEntity()) != null || entityArena(e.getTarget()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDespawn(ItemDespawnEvent e) {
        if (entityArena(e.getEntity()) != null) e.setCancelled(true);
    }

    /** Left-overs from a crash: our tagged entities that no running match owns are deleted on load. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity ent : e.getEntities()) removeIfOrphan(ent);
    }

    public void removeIfOrphan(Entity ent) {
        boolean ours = entityArena(ent) != null
                || (ent instanceof Item it && ItemFactory.isWeapon(it.getItemStack()))
                || (ent instanceof Trident t && ItemFactory.isWeapon(t.getItemStack()));
        if (!ours) return;
        String arena = entityArena(ent);
        Match m = arena == null ? null : plugin.arenas().match(arena);
        if (m == null || !m.owns(ent)) {
            if (ent instanceof Firework && m != null && m.state() == GameState.ENDED) return;
            ent.remove();
        }
    }

    // ------------------------------------------------------------------ inventory locking

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent e) {
        if (matchOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (matchOf(e.getPlayer()) == null) return;
        if (ItemFactory.isWeapon(e.getMainHandItem()) || ItemFactory.isWeapon(e.getOffHandItem())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Match m = matchOf(p);
        if (m == null) return;
        if (m.isSpectator(p)) {
            e.setCancelled(true);
            return;
        }
        boolean involvesWeapon = ItemFactory.isWeapon(e.getCurrentItem()) || ItemFactory.isWeapon(e.getCursor());
        if (e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0) {
            involvesWeapon |= ItemFactory.isWeapon(p.getInventory().getItem(e.getHotbarButton()));
        }
        if (e.getClick() == ClickType.SWAP_OFFHAND) {
            involvesWeapon |= ItemFactory.isWeapon(p.getInventory().getItemInOffHand());
        }
        if (involvesWeapon) {
            e.setCancelled(true);
            return;
        }
        // No armor slots in this game.
        if (e.getSlotType() == InventoryType.SlotType.ARMOR) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || matchOf(p) == null) return;
        if (ItemFactory.isWeapon(e.getOldCursor()) || ItemFactory.isWeapon(e.getCursor())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p) || matchOf(p) == null) return;
        InventoryType t = e.getInventory().getType();
        if (t != InventoryType.CRAFTING && t != InventoryType.PLAYER) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Match m = matchOf(e.getPlayer());
        if (m == null) return;
        // Item frames, armor stands, allays, villagers... nothing can take or hold the weapon.
        if (!(e.getRightClicked() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (matchOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m == null) return;
        if (m.isSpectator(p)) {
            e.setCancelled(true);
            return;
        }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK || e.getAction() == Action.PHYSICAL) {
            Block b = e.getClickedBlock();
            if (b != null && isItemHolder(b)) e.setUseInteractedBlock(Event.Result.DENY);
        }
        // Support items only work while the round is running.
        ItemStack hand = e.getItem();
        if (hand != null && ItemFactory.supportType(hand) != null && !m.roundActive()) {
            e.setUseItemInHand(Event.Result.DENY);
        }
        // Trident can't be used (charged/thrown) outside an active round.
        if (hand != null && ItemFactory.isWeapon(hand) && !m.roundActive()) e.setUseItemInHand(Event.Result.DENY);
    }

    private static boolean isItemHolder(Block b) {
        Material t = b.getType();
        String n = t.name().toLowerCase(Locale.ROOT);
        return ITEM_HOLDERS.contains(t) || n.startsWith("potted_") || n.endsWith("_shelf")
                || b.getState(false) instanceof Container;
    }

    // ------------------------------------------------------------------ blocks

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        Match m = matchOf(p);
        if (m == null) return;
        SupportItem type = ItemFactory.supportType(e.getItemInHand());
        if (!m.canPlace(p, type, e.getBlockPlaced().getLocation())) {
            e.setCancelled(true);
            return;
        }
        if (e.isCancelled() && !m.hosted()) return; // another plugin (e.g. region protection) said no
        int ticks = plugin.settings().item(type).removeAfter() * 20;
        m.placed(e.getBlockPlaced(), e.getBlockReplacedState(), ticks);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent e) {
        if (matchOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (matchOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (matchOf(e.getPlayer()) != null) e.setCancelled(true);
    }
}
