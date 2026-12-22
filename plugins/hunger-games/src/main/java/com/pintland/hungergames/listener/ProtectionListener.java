package com.pintland.hungergames.listener;

import com.pintland.hungergames.arena.BlockRules;
import com.pintland.hungergames.arena.WorldChanges;
import com.pintland.hungergames.game.Game;
import com.pintland.hungergames.game.GameManager;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

import java.util.List;

/**
 * Keeps the city exactly as it was. For roster players in an active round:
 * <ul>
 *   <li>no placing or breaking blocks, no buckets, fire, bone meal, tilling, stripping, waxing or the like;</li>
 *   <li>the city's own storage (chests, barrels, shulkers, hoppers, furnaces, lecterns, pots, item frames,
 *       armor stands, storage minecarts...) can't be opened or touched; only the round's spawned chests can;</li>
 *   <li>doors, trapdoors, gates, buttons, levers and workstations (crafting, enchanting, anvils, grindstones,
 *       smithing tables, stonecutters, looms, cartography tables) work, and the ones that change are put back.</li>
 * </ul>
 * Inside the arena during a round, explosions, fire and burning can't change any block.
 * Every item, arrow and experience orb the round makes is tracked so the cleanup removes it.
 * Citizens NPCs are never changed; {@link NpcListener} keeps players away from them.
 */
public final class ProtectionListener implements Listener {

    private final Plugin plugin;
    private final GameManager games;
    private final WorldChanges changes;

    public ProtectionListener(Plugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
        this.changes = games.changes();
    }

    /** The round, unless the minigames hub runs it: then its shared rules protect the town and all of this keeps quiet. */
    private Game ownRound() {
        Game g = games.game();
        return g == null || g.hosted() ? null : g;
    }

    private Game gameOf(Player p) {
        if (GameListener.isNpc(p)) return null;
        Game g = ownRound();
        return g != null && g.isActive() && g.inRoster(p.getUniqueId()) ? g : null;
    }

    private Game aliveGameOf(Player p) {
        Game g = gameOf(p);
        return g != null && g.isAlive(p.getUniqueId()) ? g : null;
    }

    /** The active round, if the location is inside its arena. */
    private Game arenaAt(Location l) {
        Game g = ownRound();
        return g != null && g.isActive() && g.inArena(l) ? g : null;
    }

    // ------------------------------------------------------------------ blocks

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (gameOf(e.getPlayer()) == null) return;
        e.setCancelled(true);
        games.warn(e.getPlayer(), "no-building");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (gameOf(e.getPlayer()) != null || changes.isSpawned(e.getBlock())) {
            e.setCancelled(true); // nobody, on the roster or not, breaks a spawned chest or table
            if (gameOf(e.getPlayer()) != null) games.warn(e.getPlayer(), "no-building");
        }
    }

    /** Usable city blocks that change state when used: their original state is saved and put back. */
    private static boolean toggles(Material m) {
        return Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)
                || Tag.BUTTONS.isTagged(m) || m == Material.LEVER || Tag.ANVIL.isTagged(m);
    }

    /** City blocks a player may right-click: the toggles above plus workstations without storage. */
    private static boolean usable(Material m) {
        if (toggles(m)) return true;
        return switch (m) {
            case CRAFTING_TABLE, ENCHANTING_TABLE, GRINDSTONE, SMITHING_TABLE, STONECUTTER, LOOM,
                 CARTOGRAPHY_TABLE, FLETCHING_TABLE -> true;
            default -> false;
        };
    }

    /** Items that change blocks or leave something behind when used on a block. */
    private static boolean changesBlocks(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        Material m = item.getType();
        String n = m.name();
        if (n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.endsWith("BUCKET")
                || n.endsWith("_SPAWN_EGG") || n.endsWith("_BOAT") || n.endsWith("_RAFT") || n.endsWith("MINECART")
                || n.endsWith("_DYE") || n.startsWith("MUSIC_DISC")) return true;
        return switch (m) {
            case FLINT_AND_STEEL, FIRE_CHARGE, BONE_MEAL, HONEYCOMB, BRUSH, SHEARS,
                 END_CRYSTAL, ARMOR_STAND, ITEM_FRAME, GLOW_ITEM_FRAME, PAINTING, LEAD, INK_SAC, GLOW_INK_SAC,
                 ENDER_EYE, NAME_TAG, WIND_CHARGE -> true;
            // Water bottles turn dirt into mud. Every other potion is there to be drunk.
            case POTION -> item.getItemMeta() instanceof PotionMeta pm && pm.getBasePotionType() == PotionType.WATER;
            default -> false;
        };
    }

    /** First pass: says no to anything that isn't allowed. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (gameOf(p) == null) return;
        Block b = e.getClickedBlock();
        switch (e.getAction()) {
            case PHYSICAL -> {
                if (b != null && (b.getType() == Material.FARMLAND || b.getType() == Material.TURTLE_EGG
                        || b.getType() == Material.SNIFFER_EGG)) e.setCancelled(true);
            }
            case LEFT_CLICK_BLOCK -> {
                if (b == null) return;
                Material front = e.getBlockFace() == null ? Material.AIR : b.getRelative(e.getBlockFace()).getType();
                if (front == Material.FIRE || front == Material.SOUL_FIRE || b.getType() == Material.DRAGON_EGG) {
                    e.setCancelled(true);
                }
            }
            case RIGHT_CLICK_BLOCK -> {
                if (b == null) return;
                if (changesBlocks(e.getItem())) e.setUseItemInHand(Event.Result.DENY);
                Game g = gameOf(p);
                boolean live = g.state() == Game.State.RUNNING && g.isAlive(p.getUniqueId());
                if (live && (changes.isSpawned(b) || usable(b.getType()))) return;
                e.setUseInteractedBlock(Event.Result.DENY); // during the countdown nothing can be used
                if (BlockRules.storage(b.getType())) games.warn(p, "locked");
            }
            case RIGHT_CLICK_AIR -> {
                if (changesBlocks(e.getItem())) e.setUseItemInHand(Event.Result.DENY);
            }
            default -> {
            }
        }
    }

    /**
     * Last pass: living players may use the round's chests and the usable city blocks even if a region
     * plugin's chest-access or use flag says no. The original state of toggles is saved first.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractAllow(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Game g = aliveGameOf(e.getPlayer());
        if (g == null || g.state() != Game.State.RUNNING) return;
        Block b = e.getClickedBlock();
        if (!changes.isSpawned(b) && !usable(b.getType())) return;
        if (e.getPlayer().isSneaking() && e.getItem() != null && !e.getItem().isEmpty()) return; // sneaking = use item
        e.setUseInteractedBlock(Event.Result.ALLOW);
        if (toggles(b.getType())) {
            changes.rememberOriginal(b);
            if (b.getBlockData() instanceof Door half) { // a trapdoor's half is just where it hangs
                changes.rememberOriginal(b.getRelative(half.getHalf() == Bisected.Half.BOTTOM ? BlockFace.UP : BlockFace.DOWN));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEntity(PlayerBucketEntityEvent e) {
        if (gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent e) {
        if (e.getPlayer() != null && gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLectern(PlayerTakeLecternBookEvent e) {
        if (gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    /** Farmland trampling, campfires lit by burning arrows, and anything else a player or their arrow changes. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent e) {
        Player p = GameListener.attacker(e.getEntity());
        if (p != null && gameOf(p) != null) e.setCancelled(true);
    }

    /** Arrows break decorated pots, chorus flowers and dripstone: not the city's. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent e) {
        Block b = e.getHitBlock();
        if (b == null) return;
        Material m = b.getType();
        if (m != Material.DECORATED_POT && m != Material.CHORUS_FLOWER && m != Material.POINTED_DRIPSTONE) return;
        Player p = GameListener.attacker(e.getEntity());
        if ((p != null && gameOf(p) != null) || arenaAt(b.getLocation()) != null) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ explosions, fire, pistons

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (arenaAt(e.getLocation()) != null) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (arenaAt(e.getBlock().getLocation()) != null) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrime(TNTPrimeEvent e) {
        if (arenaAt(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (arenaAt(e.getBlock().getLocation()) != null
                || (e.getPlayer() != null && gameOf(e.getPlayer()) != null)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (arenaAt(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        Material m = e.getSource().getType();
        if ((m == Material.FIRE || m == Material.SOUL_FIRE) && arenaAt(e.getBlock().getLocation()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (movesSpawned(e.getBlocks())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (movesSpawned(e.getBlocks())) e.setCancelled(true);
    }

    private boolean movesSpawned(List<Block> blocks) {
        for (Block b : blocks) {
            if (changes.isSpawned(b)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ entities

    /** Item frames, armor stands, paintings, storage minecarts, boats, animals: hands off. NPCs and players: see NpcListener. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Entity target = e.getRightClicked();
        if (target instanceof Player || GameListener.isNpc(target)) return;
        if (gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHitEntity(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        if (victim instanceof Player || GameListener.isNpc(victim)) return;
        Player p = GameListener.attacker(e.getDamager());
        if (p != null && gameOf(p) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Entity remover = e.getRemover();
        Player p = remover == null ? null : GameListener.attacker(remover);
        if (p != null && gameOf(p) != null) e.setCancelled(true);
    }

    /**
     * A spawned chest in front of an item frame or painting would make it pop off the wall. It stays put, and
     * is in plain sight again once the chest is gone.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPop(HangingBreakEvent e) {
        Game g = ownRound();
        if (e.getCause() != HangingBreakEvent.RemoveCause.ENTITY && g != null && g.inArena(e.getEntity().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        if (e.getPlayer() != null && gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        if (e.getPlayer() != null && gameOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ storage

    /** Menus that are only a workstation or the player's own things. */
    private static boolean workstation(InventoryType t) {
        return switch (t) {
            case PLAYER, CRAFTING, CREATIVE, WORKBENCH, ENCHANTING, ANVIL, GRINDSTONE, SMITHING, STONECUTTER, LOOM,
                 CARTOGRAPHY -> true;
            default -> false;
        };
    }

    /**
     * The only things a roster player can open are the round's own chests and plain workstations. That leaves out
     * the city's storage, and also every shop, trade, pocket or other menu a plugin might open. HIGHEST, so a
     * region plugin's chest-access flag can't lock the round's chests. Opening a supply drop turns its beam off.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Game g = gameOf(p);
        if (g == null || workstation(e.getInventory().getType())) return;
        InventoryHolder holder = e.getInventory().getHolder(false);
        if (holder instanceof Container c && changes.isSpawned(c.getBlock()) && g.isAlive(p.getUniqueId())
                && g.state() == Game.State.RUNNING) {
            e.setCancelled(false);
            games.onChestOpened(g, c.getBlock());
            return;
        }
        e.setCancelled(true);
        games.warn(p, "locked");
    }

    // ------------------------------------------------------------------ tracking what the round leaves behind

    /** Roster players can only pick up the round's items, and nobody else can pick those up. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        boolean ours = changes.isTracked(e.getItem().getUniqueId());
        boolean playing = e.getEntity() instanceof Player p && aliveGameOf(p) != null;
        if (ours != playing) {
            if (ours || e.getEntity() instanceof Player p && gameOf(p) != null) e.setCancelled(true);
        }
    }

    /** The city's hoppers don't swallow the round's items. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (changes.isTracked(e.getItem().getUniqueId())) e.setCancelled(true);
    }

    /** The round's items never stack up with ones that were already lying around. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent e) {
        if (changes.isTracked(e.getEntity().getUniqueId()) != changes.isTracked(e.getTarget().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (gameOf(e.getPlayer()) != null) changes.track(e.getItemDrop());
    }

    /** Items and orbs that appear right next to a living player (crafting leftovers, grindstone XP...). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent e) {
        Entity en = e.getEntity();
        if (!(en instanceof Item) && !(en instanceof ExperienceOrb)) return;
        Game g = arenaAt(e.getLocation());
        if (g == null) return;
        for (Entity near : en.getNearbyEntities(4, 4, 4)) {
            if (near instanceof Player p && aliveGameOf(p) == g) {
                changes.track(en);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        Projectile pr = e.getEntity();
        if (pr.getShooter() instanceof Player p && gameOf(p) != null) changes.track(pr);
    }

    /** Bottle o' enchanting XP lands wherever the bottle broke, so the orb is spawned here and tracked. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onExpBottle(ExpBottleEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player p) || gameOf(p) == null || e.getExperience() <= 0) return;
        int xp = e.getExperience();
        e.setExperience(0);
        Location at = e.getEntity().getLocation();
        changes.track(at.getWorld().spawn(at, ExperienceOrb.class, orb -> orb.setExperience(xp)));
    }

    /** Forgets tracked entities that are gone for good (picked up, merged, despawned), but not ones just unloaded. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemove(EntityRemoveEvent e) {
        if (e.getCause() == EntityRemoveEvent.Cause.UNLOAD || e.getCause() == EntityRemoveEvent.Cause.PLAYER_QUIT) return;
        changes.untrack(e.getEntity().getUniqueId());
    }

    /** Removes round leftovers that were in unloaded chunks at cleanup time. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        List<Entity> left = changes.takeOrphans(e.getEntities());
        // A tick later: the chunk is still busy adding them.
        if (!left.isEmpty()) plugin.getServer().getScheduler().runTask(plugin, () -> left.forEach(Entity::remove));
    }
}
