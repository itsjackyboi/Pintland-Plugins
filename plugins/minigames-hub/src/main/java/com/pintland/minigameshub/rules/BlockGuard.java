package com.pintland.minigameshub.rules;

import com.pintland.minigameshub.area.BlockRules;
import org.bukkit.Bukkit;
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
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the place as it was. In a town, and in the wild unless the game lets players build:
 * <ul>
 *   <li>match players can't change a block in any way, or open storage that isn't the match's own;</li>
 *   <li>doors, gates, trapdoors, buttons and levers work, and are put back afterwards;</li>
 *   <li>explosions and fire change nothing in the play area, and nothing is dispensed;</li>
 *   <li>items, arrows and orbs the match makes are tracked, so the cleanup removes them.</li>
 * </ul>
 * (Grown out of the Hunger Games protection, which has been keeping towns whole since version 1.0.)
 */
final class BlockGuard implements Listener {

    private final Rules rules;
    private final WorldChanges changes;

    BlockGuard(Rules rules) {
        this.rules = rules;
        this.changes = rules.changes();
    }

    /** The rules this player is under, if those keep them from changing blocks. */
    private RuleSet locked(Player p) {
        RuleSet s = p == null ? null : rules.of(p);
        return s == null || s.build ? null : s;
    }

    private void refuse(Cancellable e, Player p) {
        if (locked(p) != null) e.setCancelled(true);
    }

    /** The match whose play area this is, if blocks are off limits there. */
    private RuleSet lockedArea(Location l) {
        RuleSet s = rules.set();
        return s != null && !s.build && s.area != null && s.area.containsColumn(l, 8) ? s : null;
    }

    // ------------------------------------------------------------------ placing and breaking

    @EventHandler(priority = EventPriority.LOW)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (locked(p) == null || mayPlace(e)) return;
        if (!e.isCancelled()) rules.warn(p, "no-building");
        e.setCancelled(true);
    }

    /** Blocks the game itself allows, such as Shoot or Die's cobwebs, work whatever a region plugin says. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlaceAllowed(BlockPlaceEvent e) {
        if (locked(e.getPlayer()) == null) return;
        boolean ok = mayPlace(e);
        e.setCancelled(!ok);
        if (ok) changes.rememberPlaced(e.getBlockPlaced(), e.getBlockReplacedState().getBlockData());
    }

    /** Anyone's own block, on a spot a match just used. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBuiltOver(BlockPlaceEvent e) {
        changes.builtOver(e.getBlockPlaced());
    }

    private boolean mayPlace(BlockPlaceEvent e) {
        RuleSet s = rules.of(e.getPlayer());
        if (s == null || s.town || !s.live) return false;
        try {
            return s.game.mayPlace(s.match, e.getPlayer(), e.getBlockPlaced(), e.getItemInHand());
        } catch (Throwable t) {
            rules.plugin().getLogger().warning("The game failed in mayPlace: " + t);
            return false;
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (locked(e.getPlayer()) != null) {
            e.setCancelled(true);
            rules.warn(e.getPlayer(), "no-building");
        } else if (changes.isPlaced(e.getBlock())) {
            e.setCancelled(true); // bystanders don't break the match's blocks
        }
    }

    // ------------------------------------------------------------------ using blocks

    /** Usable blocks that change when used. */
    private static boolean toggles(Material m) {
        return Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)
                || Tag.BUTTONS.isTagged(m) || m == Material.LEVER || Tag.ANVIL.isTagged(m);
    }

    /** The town's blocks a match player may right-click: the toggles, and workstations that hold nothing. */
    private static boolean usable(Material m) {
        if (toggles(m)) return true;
        return switch (m) {
            case CRAFTING_TABLE, ENCHANTING_TABLE, GRINDSTONE, SMITHING_TABLE, STONECUTTER, LOOM,
                 CARTOGRAPHY_TABLE, FLETCHING_TABLE -> true;
            default -> false;
        };
    }

    /** Items that change blocks or leave something behind when used. */
    private static boolean changesBlocks(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        Material m = item.getType();
        String n = m.name();
        if (n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.endsWith("BUCKET")
                || n.endsWith("_SPAWN_EGG") || n.endsWith("_BOAT") || n.endsWith("_RAFT") || n.endsWith("MINECART")
                || n.endsWith("_DYE") || n.startsWith("MUSIC_DISC")) return m != Material.MILK_BUCKET;
        return switch (m) {
            case FLINT_AND_STEEL, FIRE_CHARGE, BONE_MEAL, HONEYCOMB, BRUSH, SHEARS,
                 END_CRYSTAL, ARMOR_STAND, ITEM_FRAME, GLOW_ITEM_FRAME, PAINTING, LEAD, INK_SAC, GLOW_INK_SAC,
                 ENDER_EYE, NAME_TAG -> true;
            // Water bottles turn dirt into mud. Every other potion is there to be drunk.
            case POTION -> item.getItemMeta() instanceof PotionMeta pm && pm.getBasePotionType() == PotionType.WATER;
            default -> false;
        };
    }

    /** First pass: says no to anything that isn't allowed. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        RuleSet s = locked(p);
        if (s == null) {
            RuleSet building = rules.of(p);
            if (building == null && b != null && changes.isPlaced(b)) {
                e.setUseInteractedBlock(Event.Result.DENY); // the match's chests aren't for bystanders
            } else if (building != null && b != null && b.getType() == Material.ENDER_CHEST) {
                e.setUseInteractedBlock(Event.Result.DENY);
            }
            return;
        }
        switch (e.getAction()) {
            case PHYSICAL -> {
                if (b != null && (b.getType() == Material.FARMLAND || b.getType() == Material.TURTLE_EGG
                        || b.getType() == Material.SNIFFER_EGG || b.getType() == Material.BIG_DRIPLEAF)) e.setCancelled(true);
            }
            case LEFT_CLICK_BLOCK -> {
                if (b == null) return;
                Material front = b.getRelative(e.getBlockFace()).getType();
                if (front == Material.FIRE || front == Material.SOUL_FIRE || b.getType() == Material.DRAGON_EGG
                        || b.getType() == Material.NOTE_BLOCK) e.setCancelled(true);
            }
            case RIGHT_CLICK_BLOCK -> {
                if (b == null) return;
                if (changesBlocks(e.getItem())) e.setUseItemInHand(Event.Result.DENY);
                if (s.live && (changes.isPlaced(b) || usable(b.getType()))) return;
                // Denying a block also stops anything from being placed against it, and in the wild a game may allow
                // that (see onPlace). Plain ground does nothing when it's clicked, so it can be left alone.
                if (!s.town && s.live && !b.getType().isInteractable()) return;
                e.setUseInteractedBlock(Event.Result.DENY);
                if (BlockRules.storage(b.getType())) rules.warn(p, "locked");
            }
            case RIGHT_CLICK_AIR -> {
                if (changesBlocks(e.getItem())) e.setUseItemInHand(Event.Result.DENY);
            }
            default -> { }
        }
    }

    /** Last pass: the match's chests and the usable blocks work even if a region says no. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractAllow(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        RuleSet s = locked(e.getPlayer());
        if (s == null || !s.live) return;
        Block b = e.getClickedBlock();
        if (!changes.isPlaced(b) && !usable(b.getType())) return;
        if (e.getPlayer().isSneaking() && e.getItem() != null && !e.getItem().isEmpty()) return; // sneaking = use item
        e.setUseInteractedBlock(Event.Result.ALLOW);
        if (toggles(b.getType())) {
            changes.remember(b);
            if (b.getBlockData() instanceof Door half) {
                changes.remember(b.getRelative(half.getHalf() == Bisected.Half.BOTTOM ? BlockFace.UP : BlockFace.DOWN));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEntity(PlayerBucketEntityEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLectern(PlayerTakeLecternBookEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent e) {
        refuse(e, e.getPlayer());
    }

    /** Trampled farmland, campfires lit by burning arrows, and anything else a player or their arrow changes. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent e) {
        refuse(e, Who.player(e.getEntity()));
        if (changes.isTracked(e.getEntity().getUniqueId()) && lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    /** Arrows break pots, chorus flowers and dripstone, and press buttons and targets. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent e) {
        Block b = e.getHitBlock();
        if (b == null || lockedArea(b.getLocation()) == null) return;
        Material m = b.getType();
        if (m == Material.DECORATED_POT || m == Material.CHORUS_FLOWER || m == Material.POINTED_DRIPSTONE) {
            if (locked(Who.player(e.getEntity())) != null) {
                e.setCancelled(true);
                e.getEntity().remove(); // it would fly on into the block next tick
            }
        }
    }

    // ------------------------------------------------------------------ explosions, fire, machines

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (lockedArea(e.getLocation()) != null || locked(Who.player(e.getEntity())) != null) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (lockedArea(e.getBlock().getLocation()) != null) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrime(TNTPrimeEvent e) {
        if (lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        Material m = e.getSource().getType();
        if ((m == Material.FIRE || m == Material.SOUL_FIRE) && lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    /** A button must not empty a town's dispenser. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (lockedArea(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (movesOurs(e.getBlocks())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (movesOurs(e.getBlocks())) e.setCancelled(true);
    }

    private boolean movesOurs(List<Block> blocks) {
        for (Block b : blocks) if (changes.isPlaced(b)) return true;
        return false;
    }

    // ------------------------------------------------------------------ entities (clicks and hits: PlayerGuard)

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMount(EntityMountEvent e) {
        if (e.getEntity() instanceof Player p && !changes.isTracked(e.getMount().getUniqueId())) refuse(e, p);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        refuse(e, Who.player(e.getRemover()));
    }

    /** A match block in front of a painting would make it pop off the wall. It stays put. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPop(HangingBreakEvent e) {
        if (e.getCause() != HangingBreakEvent.RemoveCause.ENTITY && lockedArea(e.getEntity().getLocation()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        refuse(e, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        refuse(e, e.getPlayer());
    }

    /** Explosions the match causes don't hurt frames, stands and animals either. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player || lockedArea(e.getEntity().getLocation()) == null) return;
        if (changes.isTracked(e.getDamager().getUniqueId()) && !changes.isTracked(e.getEntity().getUniqueId())
                && rules.set().town) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ storage and menus

    /** Menus that are only a workstation or the player's own things. */
    private static boolean workstation(InventoryType t) {
        return switch (t) {
            case PLAYER, CRAFTING, WORKBENCH, ENCHANTING, ANVIL, GRINDSTONE, SMITHING, STONECUTTER, LOOM, CARTOGRAPHY -> true;
            default -> false;
        };
    }

    /**
     * Match players open the match's own containers, workstations, and menus the game made. Not the town's
     * storage, ender chests, or any shop, trade or other menu a plugin opens.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Inventory inv = e.getInventory();
        InventoryHolder holder = inv.getHolder(false);
        RuleSet s = rules.of(p);
        if (s == null) {
            if (holder instanceof Container c && changes.isPlaced(c.getBlock())) e.setCancelled(true);
            return;
        }
        if (workstation(inv.getType()) || s.menus.contains(inv)) return;
        if (holder != null && holder.getClass().getName().startsWith("com.pintland.minigameshub.")) return;
        if (holder instanceof Container c && changes.isPlaced(c.getBlock())) {
            e.setCancelled(false);
            return;
        }
        // Where building is allowed the land's own chests are fair game, but not things from outside the match.
        if (s.build && inv.getType() != InventoryType.ENDER_CHEST
                && (inv.getLocation() != null || inv.getType() == InventoryType.MERCHANT)) return;
        e.setCancelled(true);
        rules.warn(p, "locked");
    }

    // ------------------------------------------------------------------ what a match leaves behind

    /** Match players only pick up match items, and nobody else can pick those up. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (rules.set() == null) return;
        boolean ours = changes.isTracked(e.getItem().getUniqueId());
        RuleSet s = e.getEntity() instanceof Player p ? rules.of(p) : null;
        if (s == null ? ours : !ours && !s.build) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArrowPickup(PlayerPickupArrowEvent e) {
        if (rules.set() == null) return;
        boolean ours = changes.isTracked(e.getArrow().getUniqueId());
        RuleSet s = rules.of(e.getPlayer());
        if (s == null ? ours : !ours && !s.build) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (changes.isTracked(e.getItem().getUniqueId()) && lockedArea(e.getItem().getLocation()) != null) e.setCancelled(true);
    }

    /** Match items never stack up with ones that were already lying around. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent e) {
        if (changes.isTracked(e.getEntity().getUniqueId()) != changes.isTracked(e.getTarget().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (rules.of(e.getPlayer()) != null) changes.track(e.getItemDrop());
    }

    /** What a match player drops when they die. MONITOR, once every plugin has had its say about the drops. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        RuleSet s = locked(e.getPlayer());
        if (s == null || e.isCancelled()) return;
        List<ItemStack> drops = new ArrayList<>(e.getDrops());
        e.getDrops().clear();
        e.setDroppedExp(0);
        Location at = e.getPlayer().getLocation();
        for (ItemStack i : drops) if (i != null && !i.isEmpty()) at.getWorld().dropItemNaturally(at, i, changes::track);
    }

    /** Items and orbs that appear right next to a match player: crafting leftovers, grindstone XP... */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent e) {
        Entity en = e.getEntity();
        if (!(en instanceof Item) && !(en instanceof ExperienceOrb)) return;
        RuleSet s = lockedArea(e.getLocation());
        if (s == null) return;
        Entity nearest = null;
        double best = Double.MAX_VALUE;
        for (Entity near : en.getNearbyEntities(4, 4, 4)) {
            double d = near.getLocation().distanceSquared(e.getLocation());
            if (near instanceof Player && !Who.npc(near) && d < best) {
                best = d;
                nearest = near;
            }
        }
        if (nearest instanceof Player p && s.has(p)) changes.track(en);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        Projectile pr = e.getEntity();
        if (locked(Who.player(pr)) != null) changes.track(pr);
    }

    /** The orb lands wherever the bottle broke, so it's made here and tracked. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onExpBottle(ExpBottleEvent e) {
        if (locked(Who.player(e.getEntity())) == null || e.getExperience() <= 0) return;
        int xp = e.getExperience();
        e.setExperience(0);
        Location at = e.getEntity().getLocation();
        changes.track(at.getWorld().spawn(at, ExperienceOrb.class, orb -> orb.setExperience(xp)));
    }

    /** Forgets tracked entities that are gone for good (picked up, merged, despawned), not ones just unloaded. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemove(EntityRemoveEvent e) {
        if (e.getCause() == EntityRemoveEvent.Cause.UNLOAD || e.getCause() == EntityRemoveEvent.Cause.PLAYER_QUIT) return;
        changes.gone(e.getEntity().getUniqueId());
    }

    // ------------------------------------------------------------------ cleanup that had to wait

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent e) {
        changes.onChunkLoad(e.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        List<Entity> left = changes.takeOrphans(e.getEntities());
        // A tick later: the chunk is still busy adding them.
        if (!left.isEmpty()) Bukkit.getScheduler().runTask(rules.plugin(), () -> left.forEach(Entity::remove));
    }
}
