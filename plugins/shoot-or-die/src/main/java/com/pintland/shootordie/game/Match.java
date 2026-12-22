package com.pintland.shootordie.game;

import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.Keys;
import com.pintland.shootordie.arena.Arena;
import com.pintland.shootordie.config.Messages;
import com.pintland.shootordie.config.Settings;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.pintland.shootordie.config.Messages.comp;
import static com.pintland.shootordie.config.Messages.text;

/**
 * One running game for one arena. State machine:
 * WAITING -> COUNTDOWN -> ROUND_ACTIVE -> INTERMISSION -> ROUND_ACTIVE ... -> ENDED -> WAITING
 * Driven by {@link #tick()} once per server tick.
 */
public final class Match {

    private record PendingDrop(String sender, SupportItem item) {}

    private record ActiveDrop(Item entity, Color color) {}

    private final ShootOrDiePlugin plugin;
    private final Arena arena;

    private GameState state = GameState.WAITING;
    private int stateTicks;
    private int lobbyTicks = -1;
    private int round;

    /** Everyone attached to this match (lobby, alive, spectators). */
    private final Set<UUID> players = new LinkedHashSet<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Set<UUID> spectators = new LinkedHashSet<>();
    private final Set<UUID> internalTeleports = new HashSet<>();
    private final Map<UUID, Integer> outsideTicks = new HashMap<>();
    private final Map<UUID, Integer> pearlLandTick = new HashMap<>();
    private final Map<UUID, Location> freezeAnchors = new HashMap<>();

    // ---- border
    private WorldBorder border;
    private double borderSize, borderX, borderZ;
    private double fromSize, toSize, fromX, toX, fromZ, toZ;
    private int shrinkTick, shrinkDuration;

    // ---- weapon
    private Item weaponItem;
    private UUID holder;
    private int holderTicks;
    private Trident thrown;
    private int thrownTicks;
    private boolean weaponSpawned;
    private int weaponSpawnTick;
    private int unclaimedTicks;
    private BossBar bossBar;

    // ---- voting / drops
    private boolean votingOpen;
    private int votingCloseTick = -1;
    private final Map<UUID, SupportItem> votes = new HashMap<>();
    private final Deque<PendingDrop> dropQueue = new ArrayDeque<>();
    private boolean dropsPlanned;
    private int firstDropTick = -1;
    private int nextDropTick;
    private final List<ActiveDrop> drops = new ArrayList<>();

    private UUID winner;
    private MatchListener listener;
    /** Another plugin (the minigames hub) runs this match: it saves and restores the players and the blocks. */
    private boolean hosted;
    /** A solo test: one player is enough, and being the last one doesn't end it. */
    private boolean solo;
    private final Set<Block> hostedBlocks = new HashSet<>();

    public Match(ShootOrDiePlugin plugin, Arena arena) {
        this.plugin = plugin;
        this.arena = arena;
    }

    // =====================================================================================
    // Accessors
    // =====================================================================================

    public Arena arena() { return arena; }
    public GameState state() { return state; }
    public int playerCount() { return players.size(); }
    public boolean isAlive(Player p) { return alive.contains(p.getUniqueId()); }
    public boolean isSpectator(Player p) { return spectators.contains(p.getUniqueId()); }
    public boolean isHolder(Player p) { return p.getUniqueId().equals(holder); }
    public boolean isInternalTeleport(Player p) { return internalTeleports.contains(p.getUniqueId()); }
    public boolean roundActive() { return state == GameState.ROUND_ACTIVE; }
    public boolean frozen() {
        return (state == GameState.COUNTDOWN && s().freezeDuringCountdown) || state == GameState.INTERMISSION;
    }

    /** True if this entity is one this match currently tracks (weapon, drop, thrown trident). */
    public boolean owns(Entity e) {
        if (e.equals(weaponItem) || e.equals(thrown)) return true;
        for (ActiveDrop d : drops) if (d.entity().equals(e)) return true;
        return false;
    }

    public boolean isOurDrop(Item item) {
        for (ActiveDrop d : drops) if (d.entity().equals(item)) return true;
        return false;
    }

    public World world() { return arena.world(); }

    private Settings s() { return plugin.settings(); }
    private Messages m() { return plugin.messages(); }

    private List<Player> online(Set<UUID> ids) {
        List<Player> list = new ArrayList<>();
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    public Audience audience() {
        return Audience.audience(online(players));
    }

    private static int rand(int min, int max) {
        return max <= min ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    // =====================================================================================
    // Join / leave
    // =====================================================================================

    /** Hears about eliminations and the end of this match (cleared once the match ends). */
    public void setListener(MatchListener listener) {
        this.listener = listener;
    }

    /** Lets another plugin run this match. */
    public void host(MatchListener host, boolean solo) {
        this.listener = host;
        this.hosted = true;
        this.solo = solo;
    }

    public boolean hosted() { return hosted; }

    /** Too few left to go on. */
    private boolean decided() {
        return alive.size() <= (solo ? 0 : 1);
    }

    private <T extends Entity> T track(T entity) {
        if (listener != null) listener.track(entity);
        return entity;
    }

    /** A player put a cobweb or wool block down: it goes away by itself after a while. */
    public void placed(Block block, BlockState replaced, int ticks) {
        if (!hosted) {
            plugin.blocks().track(arena.name(), block, replaced, block.getType(), ticks);
            return;
        }
        hostedBlocks.add(block);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (hostedBlocks.remove(block) && listener != null) listener.removeBlock(block);
        }, Math.max(1, ticks));
    }

    private void clearBlocks() {
        if (listener != null) hostedBlocks.forEach(listener::removeBlock);
        hostedBlocks.clear();
        plugin.blocks().restoreArena(arena.name());
    }

    private void fireEnd(UUID winnerId, boolean completed) {
        MatchListener l = listener;
        listener = null;
        if (l == null) return;
        try {
            l.ended(winnerId, completed);
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Match listener failed", t);
        }
    }

    /** Caller has checked state/capacity/setup. */
    public boolean join(Player p) {
        return join(p, false);
    }

    /** @param quiet don't announce the join (the minigames hub puts everyone in at once) */
    public boolean join(Player p, boolean quiet) {
        if (!hosted && !plugin.states().save(p)) {
            m().send(p, "save-failed");
            return false;
        }
        players.add(p.getUniqueId());
        plugin.arenas().bind(p.getUniqueId(), this);
        resetPlayer(p, GameMode.ADVENTURE);
        Location lobby = arena.lobbyLocation();
        if (lobby != null) teleport(p, lobby);
        if (!quiet) {
            m().send(audience(), "joined", text("player", p.getName()), text("arena", arena.name()),
                    text("count", players.size()), text("max", s().maxPlayers));
        }
        return true;
    }

    public void leave(Player p, LeaveMode mode) {
        UUID id = p.getUniqueId();
        if (!players.contains(id)) return;
        if (alive.contains(id)) {
            if (state == GameState.ROUND_ACTIVE) {
                eliminate(p, EliminationReason.LEFT, null);
            } else {
                alive.remove(id);
            }
        }
        players.remove(id);
        spectators.remove(id);
        votes.remove(id);
        outsideTicks.remove(id);
        pearlLandTick.remove(id);
        plugin.arenas().unbind(id);
        detach(p);
        if (!hosted) plugin.states().restore(p, null, mode != LeaveMode.EXTERNAL);
        m().send(audience(), "left", text("player", p.getName()), text("count", players.size()), text("max", s().maxPlayers));
        afterRosterChange();
    }

    private void afterRosterChange() {
        if (players.isEmpty()) {
            if (state != GameState.WAITING) reset();
            return;
        }
        switch (state) {
            case COUNTDOWN, INTERMISSION, ROUND_ACTIVE -> {
                if (decided()) win();
            }
            default -> {}
        }
    }

    /** Remove border + boss bar from a player. Safe to call any time. */
    private void detach(Player p) {
        unfreeze(p);
        p.setWorldBorder(null);
        if (bossBar != null) p.hideBossBar(bossBar);
    }

    private void resetPlayer(Player p, GameMode mode) {
        unfreeze(p);
        p.closeInventory();
        p.getInventory().clear();
        p.setItemOnCursor(null);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        p.setGameMode(mode);
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(20);
        p.setExhaustion(0);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setLevel(0);
        p.setExp(0);
        if (mode != GameMode.SPECTATOR && mode != GameMode.CREATIVE) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
    }

    public void teleport(Player p, Location loc) {
        internalTeleports.add(p.getUniqueId());
        try {
            p.setFallDistance(0);
            if (listener == null) p.teleport(loc);
            else listener.teleport(p, loc);
        } finally {
            internalTeleports.remove(p.getUniqueId());
        }
    }

    // =====================================================================================
    // Freezing (countdown / intermission)
    // =====================================================================================

    private static final NamespacedKey FREEZE_KEY = new NamespacedKey("shootordie", "freeze");

    /** Movement speed and jump strength x0 via transient modifiers (never saved to disk, client-predicted). */
    private void freeze(Player p) {
        freezeAnchors.put(p.getUniqueId(), p.getLocation());
        for (Attribute a : new Attribute[]{Attribute.MOVEMENT_SPEED, Attribute.JUMP_STRENGTH}) {
            AttributeInstance inst = p.getAttribute(a);
            if (inst == null || inst.getModifier(FREEZE_KEY) != null) continue;
            inst.addTransientModifier(new AttributeModifier(FREEZE_KEY, -1.0,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
        }
        p.setVelocity(new Vector(0, 0, 0));
    }

    private void unfreeze(Player p) {
        freezeAnchors.remove(p.getUniqueId());
        for (Attribute a : new Attribute[]{Attribute.MOVEMENT_SPEED, Attribute.JUMP_STRENGTH}) {
            AttributeInstance inst = p.getAttribute(a);
            if (inst != null && inst.getModifier(FREEZE_KEY) != null) inst.removeModifier(FREEZE_KEY);
        }
    }

    /** Backstop: if something shoved a frozen player away from their spot, put them back. */
    public void checkFrozenDrift(Player p, Location to) {
        Location anchor = freezeAnchors.get(p.getUniqueId());
        if (anchor == null || to.getWorld() != anchor.getWorld()) return;
        double dx = to.getX() - anchor.getX(), dz = to.getZ() - anchor.getZ();
        if (dx * dx + dz * dz > 1.5 * 1.5) {
            Location back = anchor.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline() && freezeAnchors.containsKey(p.getUniqueId())) teleport(p, back);
            });
        }
    }

    // =====================================================================================
    // Start / stop
    // =====================================================================================

    /** @return null on success or a message key explaining why it can't start. */
    public String start(boolean forced) {
        if (state != GameState.WAITING) return "match-running";
        if (players.size() < (solo ? 1 : 2) || (!forced && players.size() < s().minPlayers)) return "not-enough-players";
        if (arena.missingSetup() != null) return "setup-incomplete";

        lobbyTicks = -1;
        round = 0;
        winner = null;
        alive.clear();
        spectators.clear();
        votes.clear();
        alive.addAll(players);

        Location center = arena.centerLocation();
        borderSize = arena.borderSize() != null ? arena.borderSize() : s().defaultBorderSize;
        borderX = arena.borderX() != null ? arena.borderX() : center.getX();
        borderZ = arena.borderZ() != null ? arena.borderZ() : center.getZ();
        border = Bukkit.createWorldBorder();
        border.setCenter(borderX, borderZ);
        border.setSize(borderSize);
        border.setWarningDistance(s().warningDistance);
        border.setDamageAmount(0);
        border.setDamageBuffer(0);

        bossBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);

        setState(GameState.COUNTDOWN);
        List<Player> list = online(alive);
        List<Location> spawns = spawnLocations(list.size(), borderSize, borderX, borderZ);
        for (int i = 0; i < list.size(); i++) {
            Player p = list.get(i);
            resetPlayer(p, GameMode.SURVIVAL);
            teleport(p, spawns.get(i));
            p.setWorldBorder(border);
            if (s().freezeDuringCountdown) freeze(p);
        }
        return null;
    }

    /** Admin stop / plugin disable: restore everyone immediately. */
    public void forceStop(boolean announce) {
        if (players.isEmpty() && state == GameState.WAITING) return;
        if (announce) m().send(audience(), "match-stopped");
        Location lobby = returnLocation();
        for (Player p : online(players)) {
            detach(p);
            if (!hosted) plugin.states().restore(p, lobby, true);
            plugin.arenas().unbind(p.getUniqueId());
        }
        for (UUID id : players) plugin.arenas().unbind(id);
        players.clear();
        reset();
    }

    /** Back to an empty WAITING arena. Cleans every world-side trace of the match. */
    private void reset() {
        UUID won = winner;
        boolean completed = state == GameState.ENDED;
        cleanupWorld();
        for (Player p : online(players)) detach(p);
        clearBlocks();
        state = GameState.WAITING;
        stateTicks = 0;
        lobbyTicks = -1;
        round = 0;
        alive.clear();
        spectators.clear();
        votes.clear();
        outsideTicks.clear();
        pearlLandTick.clear();
        votingOpen = false;
        border = null;
        bossBar = null;
        winner = null;
        fireEnd(won, completed); // stopped or emptied out (a finished match has already reported)
    }

    private void cleanupWorld() {
        purgeWeapon();
        clearDrops();
        World w = world();
        if (w != null) {
            for (Entity e : w.getEntities()) {
                String tag = e.getPersistentDataContainer().get(Keys.ENTITY, PersistentDataType.STRING);
                if (arena.name().equals(tag)) e.remove();
            }
        }
    }

    private void setState(GameState s) {
        state = s;
        stateTicks = 0;
    }

    // =====================================================================================
    // Tick
    // =====================================================================================

    public void tick() {
        if (players.isEmpty() && state == GameState.WAITING) return;
        stateTicks++;
        switch (state) {
            case WAITING -> tickLobby();
            case COUNTDOWN -> tickCountdown();
            case ROUND_ACTIVE -> tickRound();
            case INTERMISSION -> tickIntermission();
            case ENDED -> tickEnded();
        }
        if (state != GameState.WAITING && border != null) {
            if (stateTicks % s().checkInterval == 0) enforceBorder();
            if (stateTicks % 4 == 0) beams();
        }
    }

    private void tickLobby() {
        if (!s().autoStart) return;
        int n = players.size();
        if (n >= s().minPlayers) {
            if (lobbyTicks < 0) {
                lobbyTicks = s().lobbyCountdown * 20;
                m().send(audience(), "lobby-starting", text("seconds", s().lobbyCountdown));
            }
            if (lobbyTicks % 20 == 0) {
                int secs = lobbyTicks / 20;
                m().actionBar(audience(), "lobby-actionbar", text("seconds", secs));
                if (secs <= 5 && secs > 0) s().play(audience(), "countdown");
            }
            if (lobbyTicks-- <= 0) {
                String err = start(false);
                if (err != null) {
                    lobbyTicks = -1;
                    m().send(audience(), err, text("arena", arena.name()),
                            text("missing", String.valueOf(arena.missingSetup())));
                }
            }
        } else {
            if (lobbyTicks >= 0) {
                lobbyTicks = -1;
                m().send(audience(), "lobby-cancelled");
            }
            if (stateTicks % 40 == 0) {
                m().actionBar(audience(), "lobby-waiting-actionbar", text("count", n), text("min", s().minPlayers));
            }
        }
    }

    private void tickCountdown() {
        if ((stateTicks - 1) % 20 != 0) return;
        int secs = s().startCountdown - (stateTicks - 1) / 20;
        if (secs > 0) {
            m().title(audience(), "countdown-title", "countdown-subtitle", 0, 25, 0, text("seconds", secs));
            s().play(audience(), "countdown", secs <= 1 ? 1.4f : 1.0f);
        } else {
            startRound();
        }
    }

    private void startRound() {
        finishShrink();
        for (Player p : online(alive)) unfreeze(p);
        setState(GameState.ROUND_ACTIVE);
        round++;
        if (round == 1 && listener != null) listener.started();
        weaponSpawned = false;
        weaponSpawnTick = rand(s().spawnDelayMin, s().spawnDelayMax) * 20;
        unclaimedTicks = 0;
        holder = null;
        dropQueue.clear();
        dropsPlanned = false;
        firstDropTick = -1;
        if (votingOpen) {
            votingCloseTick = s().voteWindowAfterStart * 20;
            if (votingCloseTick <= 0) planDrops();
        }
        m().title(audience(), "round-title", "round-subtitle", 5, 30, 10,
                text("round", round), text("alive", alive.size()));
        s().play(audience(), "round-start");
    }

    private void tickRound() {
        if (votingOpen && votingCloseTick >= 0 && stateTicks >= votingCloseTick) {
            planDrops();
        }
        if (!weaponSpawned && stateTicks >= weaponSpawnTick) {
            spawnWeaponAtCenter(false);
            firstDropTick = stateTicks + s().dropFirstDelay * 20;
        }
        if (firstDropTick >= 0 && stateTicks >= firstDropTick) {
            if (!dropsPlanned) {
                planDrops();
                nextDropTick = stateTicks;
            }
            if (!dropQueue.isEmpty() && stateTicks >= nextDropTick) {
                spawnDrop(dropQueue.poll());
                nextDropTick = stateTicks + rand(s().dropIntervalMin, s().dropIntervalMax) * 20;
            }
        }
        if (state != GameState.ROUND_ACTIVE) return;

        if (weaponSpawned && holder == null) {
            if (weaponItem == null || !weaponItem.isValid()) {
                // Lost somehow (void, removed by another plugin) -> put it back.
                spawnWeaponAtCenter(true);
            } else if (++unclaimedTicks >= s().unclaimedTime * 20) {
                forceAssignRandom();
            }
        } else if (holder != null) {
            tickHolder();
        }
    }

    private void tickIntermission() {
        if (shrinkTick < shrinkDuration) {
            shrinkTick++;
            double t = (double) shrinkTick / shrinkDuration;
            double eased = t * t * (3 - 2 * t); // smoothstep
            applyBorder(lerp(fromSize, toSize, eased), lerp(fromX, toX, eased), lerp(fromZ, toZ, eased));
        }
        if (stateTicks >= s().intermission * 20) startRound();
    }

    private void tickEnded() {
        if (stateTicks <= 60 && stateTicks % 10 == 0) {
            Player w = winner == null ? null : Bukkit.getPlayer(winner);
            if (w != null) launchFirework(w.getLocation());
        }
        if (stateTicks == 20) m().send(audience(), "returning", text("seconds", s().endDelay - 1));
        if (stateTicks >= s().endDelay * 20) finish();
    }

    // =====================================================================================
    // Weapon
    // =====================================================================================

    private Location weaponSpawnLocation() {
        Location c = arena.centerLocation();
        return c.clone().add(0, 0.5, 0);
    }

    private void spawnWeaponAtCenter(boolean respawn) {
        purgeWeapon();
        Location c = weaponSpawnLocation();
        ItemStack stack = ItemFactory.weapon(s(), arena.name());
        weaponItem = c.getWorld().dropItem(c, stack, it -> {
            it.setVelocity(new Vector(0, 0, 0));
            it.setPickupDelay(10);
            it.setUnlimitedLifetime(true);
            it.setCanMobPickup(false);
            it.setInvulnerable(true);
            it.setGlowing(false);
            it.getPersistentDataContainer().set(Keys.ENTITY, PersistentDataType.STRING, arena.name());
        });
        track(weaponItem);
        weaponSpawned = true;
        unclaimedTicks = 0;
        m().send(audience(), respawn ? "weapon-respawned" : "weapon-spawned");
        m().actionBar(audience(), "weapon-spawned-actionbar");
        s().play(audience(), "weapon-spawn");
    }

    /** Called from EntityPickupItemEvent for our weapon item. Always cancels the vanilla pickup. */
    public void handleWeaponPickup(Player p, Item item, Cancellable event) {
        event.setCancelled(true);
        if (!item.equals(weaponItem)) {
            item.remove(); // stale copy (should never exist) - enforce "one weapon only"
            return;
        }
        if (state != GameState.ROUND_ACTIVE || !alive.contains(p.getUniqueId()) || holder != null || !item.isValid()) return;
        item.remove();
        weaponItem = null;
        setHolder(p, false);
    }

    private void forceAssignRandom() {
        List<Player> candidates = online(alive);
        if (candidates.isEmpty()) return;
        Player chosen = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        purgeWeapon();
        setHolder(chosen, true);
    }

    private void setHolder(Player p, boolean chosen) {
        holder = p.getUniqueId();
        holderTicks = s().killTimer * 20;
        giveWeapon(p);
        updateBossBar(p);
        Audience all = audience();
        for (Player viewer : online(players)) viewer.showBossBar(bossBar);
        if (chosen) {
            m().title(all, "chose-title", "chose-subtitle", 5, 40, 10, text("player", p.getName()));
        }
        m().send(all, "picked-up", text("player", p.getName()), text("seconds", s().killTimer));
        m().title(p, "holder-title", "holder-subtitle", 0, 30, 10, text("seconds", s().killTimer));
        s().play(all, "pickup");
    }

    /** Put the (single) weapon into the holder's selected hotbar slot. */
    private void giveWeapon(Player p) {
        removeWeaponFromInventories();
        if (weaponItem != null) {
            weaponItem.remove();
            weaponItem = null;
        }
        if (thrown != null) {
            thrown.remove();
            thrown = null;
        }
        PlayerInventory inv = p.getInventory();
        int slot = inv.getHeldItemSlot();
        ItemStack existing = inv.getItem(slot);
        inv.setItem(slot, ItemFactory.weapon(s(), arena.name()));
        if (existing != null && !existing.isEmpty() && !ItemFactory.isWeapon(existing)) {
            inv.addItem(existing); // leftovers (full inventory) are support items: safe to discard
        }
    }

    private boolean hasWeapon(Player p) {
        for (ItemStack it : p.getInventory().getContents()) if (ItemFactory.isWeapon(it)) return true;
        return ItemFactory.isWeapon(p.getItemOnCursor());
    }

    private void removeWeaponFromInventories() {
        for (Player p : online(players)) {
            PlayerInventory inv = p.getInventory();
            ItemStack[] contents = inv.getContents();
            for (int i = 0; i < contents.length; i++) {
                if (ItemFactory.isWeapon(contents[i])) inv.setItem(i, null);
            }
            if (ItemFactory.isWeapon(p.getItemOnCursor())) p.setItemOnCursor(null);
            if (ItemFactory.isWeapon(p.getOpenInventory().getTopInventory().getItem(0))) {
                p.getOpenInventory().getTopInventory().setItem(0, null);
            }
        }
    }

    /** Removes every trace of the weapon and clears the holder. */
    private void purgeWeapon() {
        removeWeaponFromInventories();
        if (weaponItem != null) weaponItem.remove();
        if (thrown != null) thrown.remove();
        weaponItem = null;
        thrown = null;
        holder = null;
        hideBossBar();
        World w = world();
        Location c = arena.centerLocation();
        if (w != null && c != null) {
            double r = Math.max(borderSize, s().defaultBorderSize) / 2 + 32;
            for (Entity e : w.getNearbyEntities(c, r, 128, r)) {
                if (e instanceof Item it && ItemFactory.isWeapon(it.getItemStack())) e.remove();
                else if (e instanceof Trident t && ItemFactory.isWeapon(t.getItemStack())) e.remove();
            }
        }
    }

    private void hideBossBar() {
        if (bossBar == null) return;
        for (Player p : online(players)) p.hideBossBar(bossBar);
    }

    private void updateBossBar(Player h) {
        if (bossBar == null) return;
        int secs = (int) Math.ceil(holderTicks / 20.0);
        bossBar.name(m().get("boss-bar", text("player", h.getName()), text("seconds", secs)));
        bossBar.progress(Math.max(0f, Math.min(1f, holderTicks / (float) (s().killTimer * 20))));
    }

    private void tickHolder() {
        Player h = Bukkit.getPlayer(holder);
        if (h == null) {
            // Should have been handled by quit, but never leave the round without a weapon.
            holder = null;
            spawnWeaponAtCenter(true);
            return;
        }
        holderTicks--;
        updateBossBar(h);
        int interval = holderTicks > 100 ? 20 : holderTicks > 50 ? 10 : 5;
        if (holderTicks > 0 && holderTicks % interval == 0) {
            if (holderTicks > 100) s().play(h, "tick");
            else s().play(h, "tick-fast", 1.0f + (100 - holderTicks) / 100f);
        }
        if (holderTicks % 20 == 0) {
            m().actionBar(h, "holder-actionbar", text("seconds", holderTicks / 20));
        }

        // Thrown trident watchdog
        if (thrown != null) {
            thrownTicks++;
            if (!thrown.isValid()) {
                thrown = null;
                if (!hasWeapon(h)) giveWeapon(h);
            } else {
                Location tl = thrown.getLocation();
                if (tl.getY() < tl.getWorld().getMinHeight() || outsideDistance(tl) > 0
                        || thrownTicks >= s().returnAfter * 20) {
                    returnTrident(h);
                }
            }
        } else if (stateTicks % 10 == 0 && !hasWeapon(h) && !h.isHandRaised()) {
            giveWeapon(h); // weapon vanished somehow: holder must always have it
        }

        if (holderTicks <= 0) {
            h.getWorld().strikeLightningEffect(h.getLocation()); // visual only: no fire, no damage
            eliminate(h, EliminationReason.TIMEOUT, null);
        }
    }

    public void handleLaunch(Trident t, Player shooter, Cancellable event) {
        if (state != GameState.ROUND_ACTIVE || !shooter.getUniqueId().equals(holder)) {
            event.setCancelled(true);
            return;
        }
        if (thrown != null && thrown.isValid() && !thrown.equals(t)) thrown.remove();
        thrown = t;
        thrownTicks = 0;
        t.setGlint(false);
        t.getPersistentDataContainer().set(Keys.ENTITY, PersistentDataType.STRING, arena.name());
    }

    /** Loyalty brought it back (or holder touched it). */
    public void returnTrident(Player h) {
        if (thrown != null && thrown.isValid()) thrown.remove();
        thrown = null;
        giveWeapon(h);
    }

    public void handleTridentHit(ProjectileHitEvent e, Trident t) {
        Entity hit = e.getHitEntity();
        if (hit == null) return; // hit a block: loyalty / watchdog brings it back
        Player h = holder == null ? null : Bukkit.getPlayer(holder);
        if (h == null || state != GameState.ROUND_ACTIVE || !(hit instanceof Player victim)
                || !alive.contains(victim.getUniqueId()) || victim.equals(h)) {
            e.setCancelled(true); // pass through anything that isn't a valid target
            return;
        }
        Vector towardAttacker = t.getVelocity().clone().multiply(-1);
        if (shieldBlocks(victim, towardAttacker)) {
            e.setCancelled(true);
            breakShield(victim);
            returnTrident(h);
            return;
        }
        if (s().oneHitKill) {
            e.setCancelled(true);
            returnTrident(h);
            eliminate(victim, EliminationReason.KILLED, h);
        }
        // else: vanilla damage path, handled in handleDamage
    }

    private boolean shieldBlocks(Player victim, Vector towardAttacker) {
        if (!victim.isBlocking()) return false;
        if (ItemFactory.supportType(victim.getInventory().getItemInOffHand()) != SupportItem.SHIELD
                && ItemFactory.supportType(victim.getInventory().getItemInMainHand()) != SupportItem.SHIELD) return false;
        Vector facing = victim.getLocation().getDirection().setY(0);
        Vector to = towardAttacker.clone().setY(0);
        if (facing.lengthSquared() < 1e-6 || to.lengthSquared() < 1e-6) return true;
        return facing.normalize().dot(to.normalize()) > 0;
    }

    private void breakShield(Player victim) {
        PlayerInventory inv = victim.getInventory();
        if (ItemFactory.supportType(inv.getItemInOffHand()) == SupportItem.SHIELD) inv.setItemInOffHand(null);
        else if (ItemFactory.supportType(inv.getItemInMainHand()) == SupportItem.SHIELD) inv.setItemInMainHand(null);
        victim.clearActiveItem();
        s().playAt(victim.getLocation(), "shield-break");
        m().send(audience(), "shield-broke", text("player", victim.getName()));
    }

    // =====================================================================================
    // Damage
    // =====================================================================================

    private static Player attackerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj) {
            ProjectileSource src = proj.getShooter();
            if (src instanceof Player p) return p;
        }
        return null;
    }

    public void markPearlLanding(Player p) {
        pearlLandTick.put(p.getUniqueId(), Bukkit.getCurrentTick());
    }

    /** Every damage event to a player in this match goes through here. */
    public void handleDamage(EntityDamageEvent e, Player victim) {
        UUID id = victim.getUniqueId();
        if (state != GameState.ROUND_ACTIVE || !alive.contains(id)) {
            e.setCancelled(true);
            if (e.getCause() == EntityDamageEvent.DamageCause.VOID && alive.contains(id)) {
                teleport(victim, safeInside(arena.centerLocation(), 2));
            }
            return;
        }

        if (e instanceof EntityDamageByEntityEvent ede) {
            Entity damager = ede.getDamager();
            Player attacker = attackerOf(damager);

            // Thrown weapon (vanilla damage mode only; one-hit mode is resolved in ProjectileHitEvent)
            if (damager instanceof Trident t && ItemFactory.isWeapon(t.getItemStack())) {
                if (attacker == null || !attacker.getUniqueId().equals(holder) || attacker.equals(victim)) {
                    e.setCancelled(true);
                    return;
                }
                applyWeaponDamage(e, victim, attacker);
                return;
            }

            // Melee with the weapon
            if (damager instanceof Player p && p.getUniqueId().equals(holder)
                    && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    && ItemFactory.isWeapon(p.getInventory().getItemInMainHand())) {
                if (!s().melee) {
                    e.setCancelled(true);
                    return;
                }
                Vector toward = p.getLocation().toVector().subtract(victim.getLocation().toVector());
                if (shieldBlocks(victim, toward)) {
                    e.setCancelled(true);
                    breakShield(victim);
                    return;
                }
                applyWeaponDamage(e, victim, p);
                return;
            }

            // Support projectiles: knockback only, never damage
            String type = damager.getType().name();
            if (attacker != null && alive.contains(attacker.getUniqueId())
                    && (type.equals("SNOWBALL") || type.equals("FISHING_BOBBER") || type.contains("WIND_CHARGE")
                    || type.equals("ENDER_PEARL"))) {
                e.setDamage(0);
                return;
            }
            if (type.contains("WIND_CHARGE")) { // wind charge burst hitting yourself etc.
                e.setDamage(0);
                return;
            }
            e.setCancelled(true); // fists, other items, mobs, anything else
            return;
        }

        switch (e.getCause()) {
            case VOID -> {
                e.setCancelled(true);
                eliminate(victim, EliminationReason.VOID, null);
            }
            case KILL, SUICIDE -> {
                e.setCancelled(true);
                eliminate(victim, EliminationReason.ENVIRONMENT, null);
            }
            case FALL -> {
                Integer landed = pearlLandTick.get(id);
                boolean pearl = landed != null && Bukkit.getCurrentTick() - landed <= 2;
                if (pearl || !s().fallDamage) {
                    e.setCancelled(true);
                    return;
                }
                lethalCheck(e, victim, EliminationReason.ENVIRONMENT);
            }
            case WORLD_BORDER -> e.setCancelled(true); // the real world border is not ours
            default -> {
                if (!s().environmentDamage) {
                    e.setCancelled(true);
                    return;
                }
                lethalCheck(e, victim, EliminationReason.ENVIRONMENT);
            }
        }
    }

    private void applyWeaponDamage(EntityDamageEvent e, Player victim, Player holderPlayer) {
        if (s().oneHitKill) {
            e.setCancelled(true);
            if (thrown != null) returnTrident(holderPlayer);
            eliminate(victim, EliminationReason.KILLED, holderPlayer);
            return;
        }
        e.setDamage(e.getDamage() * s().damageMultiplier);
        if (e.getFinalDamage() >= victim.getHealth() + victim.getAbsorptionAmount()) {
            e.setCancelled(true);
            if (thrown != null) returnTrident(holderPlayer);
            eliminate(victim, EliminationReason.KILLED, holderPlayer);
        }
    }

    private void lethalCheck(EntityDamageEvent e, Player victim, EliminationReason reason) {
        if (e.getFinalDamage() >= victim.getHealth() + victim.getAbsorptionAmount()) {
            e.setCancelled(true);
            eliminate(victim, reason, null);
        }
    }

    /** Fallback for a real death that slipped past damage handling (e.g. another plugin setHealth(0)). */
    public void handleRealDeath(Player p) {
        if (alive.contains(p.getUniqueId()) && state == GameState.ROUND_ACTIVE) {
            eliminate(p, EliminationReason.ENVIRONMENT, null);
        } else if (alive.contains(p.getUniqueId())) {
            // Died during countdown/intermission somehow: treat as elimination too.
            alive.remove(p.getUniqueId());
            spectators.add(p.getUniqueId());
            afterRosterChange();
        }
    }

    /** After respawn: put dead participants in their correct mode. */
    public void handleRespawn(Player p) {
        if (spectators.contains(p.getUniqueId())) makeSpectator(p);
        else if (alive.contains(p.getUniqueId())) teleport(p, safeInside(p.getLocation(), 2));
        else if (state == GameState.WAITING) resetPlayer(p, GameMode.ADVENTURE);
    }

    public Location respawnLocation() {
        Location c = arena.centerLocation();
        if (state == GameState.WAITING) {
            Location l = arena.lobbyLocation();
            return l != null ? l : c;
        }
        return c == null ? null : c.clone().add(0, 2, 0);
    }

    // =====================================================================================
    // Elimination / rounds / win
    // =====================================================================================

    public void eliminate(Player p, EliminationReason reason, Player killer) {
        UUID id = p.getUniqueId();
        if (!alive.remove(id)) return;
        boolean wasHolder = id.equals(holder);
        outsideTicks.remove(id);
        if (wasHolder) {
            holder = null;
            hideBossBar();
            if (thrown != null) {
                thrown.remove();
                thrown = null;
            }
        }
        if (listener != null && reason != EliminationReason.LEFT) {
            try {
                listener.eliminated(id, reason == EliminationReason.KILLED && killer != null ? killer.getUniqueId() : null);
            } catch (Throwable t) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Match listener failed", t);
            }
        }
        Audience all = audience();
        m().send(all, reason.messageKey, text("victim", p.getName()), text("killer", killer == null ? "?" : killer.getName()));
        s().play(all, "eliminated");

        if (reason != EliminationReason.LEFT) {
            spectators.add(id);
            if (!p.isDead()) makeSpectator(p);
            m().title(p, "eliminated-title", "eliminated-subtitle", 5, 50, 15);
        } else {
            // leaving: strip the weapon from their inventory before it's restored
            PlayerInventory inv = p.getInventory();
            ItemStack[] c = inv.getContents();
            for (int i = 0; i < c.length; i++) if (ItemFactory.isWeapon(c[i])) inv.setItem(i, null);
        }
        if (killer != null) {
            m().title(killer, "survived-title", "survived-subtitle", 5, 40, 10, text("victim", p.getName()));
            s().play(killer, "kill");
        }

        if (state != GameState.ROUND_ACTIVE) {
            if (decided()) win();
            return;
        }
        if (decided()) {
            win();
            return;
        }
        if (reason != EliminationReason.LEFT && (reason == EliminationReason.KILLED
                || reason == EliminationReason.TIMEOUT || wasHolder)) {
            endRound();
        } else if (wasHolder) {
            // Holder left the match/server: weapon goes straight back to the center, round continues.
            spawnWeaponAtCenter(true);
        } else {
            m().send(all, "alive-left", text("alive", alive.size()));
        }
    }

    private void makeSpectator(Player p) {
        Location at = p.getLocation();
        resetPlayer(p, GameMode.SPECTATOR);
        if (at.getWorld() != world() || at.getY() < at.getWorld().getMinHeight() || outsideDistance(at) > 0) {
            at = arena.centerLocation().clone().add(0, 3, 0);
        }
        teleport(p, at);
        p.setGameMode(GameMode.SPECTATOR);
        if (border != null) p.setWorldBorder(border);
    }

    private void endRound() {
        setState(GameState.INTERMISSION);
        purgeWeapon();
        clearDrops();
        clearProjectiles();
        clearBlocks();
        for (Player p : online(alive)) {
            p.closeInventory();
            p.getInventory().clear();
            p.setItemOnCursor(null);
            for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
            p.setFireTicks(0);
            p.setFallDistance(0);
        }

        // Border shrink target
        double next = s().shrinkPercentMode ? borderSize * (1 - s().shrinkPercent / 100.0) : borderSize - s().shrinkPerRound;
        next = Math.max(s().minSize, next);
        if (borderSize <= s().minSize) next = borderSize;
        Location c = arena.centerLocation();
        double half = next / 2 - 2;
        double nx = clamp(borderX, c.getX() - half, c.getX() + half);
        double nz = clamp(borderZ, c.getZ() - half, c.getZ() + half);
        fromSize = borderSize;
        toSize = next;
        fromX = borderX;
        toX = nx;
        fromZ = borderZ;
        toZ = nz;
        shrinkTick = 0;
        shrinkDuration = s().shrinkAnimation * 20;
        if (next < fromSize) {
            m().send(audience(), "border-shrinking", text("size", (int) Math.round(next)));
            s().play(audience(), "shrink");
        }

        // Back to spawn points (computed for the NEW border)
        List<Player> list = online(alive);
        List<Location> spawns = spawnLocations(list.size(), toSize, toX, toZ);
        for (int i = 0; i < list.size(); i++) {
            teleport(list.get(i), spawns.get(i));
            freeze(list.get(i));
        }

        // Spectators vote
        votes.clear();
        dropsPlanned = false;
        votingOpen = !spectators.isEmpty();
        votingCloseTick = -1;
        for (Player sp : online(spectators)) sendVoteMenu(sp);
    }

    private void win() {
        if (state == GameState.ENDED || state == GameState.WAITING) return;
        Player w = null;
        if (alive.size() == 1) w = Bukkit.getPlayer(alive.iterator().next());
        setState(GameState.ENDED);
        purgeWeapon();
        clearDrops();
        clearProjectiles();
        votingOpen = false;
        Audience all = audience();
        if (w != null) {
            winner = w.getUniqueId();
            w.getInventory().clear();
            for (PotionEffect e : w.getActivePotionEffects()) w.removePotionEffect(e.getType());
            m().title(all, "win-title", "win-subtitle", 10, 80, 20, text("player", w.getName()));
            Bukkit.getServer().sendMessage(m().get("win-broadcast", text("player", w.getName()), text("arena", arena.name())));
            s().play(all, "win");
        } else {
            m().title(all, "no-winner-title", null, 10, 60, 20);
        }
    }

    /** End of the 10s celebration: send everyone back. */
    private void finish() {
        UUID won = winner;
        Location target = returnLocation();
        for (Player p : online(players)) {
            detach(p);
            if (!hosted) plugin.states().restore(p, target, true);
            plugin.arenas().unbind(p.getUniqueId());
        }
        for (UUID id : players) plugin.arenas().unbind(id);
        players.clear();
        fireEnd(won, true);
        reset();
    }

    /** Lobby (snapped to a safe block so a badly placed lobby can't kill anyone) or null = original spot. */
    private Location returnLocation() {
        if (!s().returnToLobby) return null;
        Location lobby = arena.lobbyLocation();
        return lobby == null ? null : Spots.findNear(lobby, 12);
    }

    private void launchFirework(Location at) {
        Location l = at.clone().add(ThreadLocalRandom.current().nextDouble(-2, 2), 1, ThreadLocalRandom.current().nextDouble(-2, 2));
        Color[] colors = {Color.ORANGE, Color.YELLOW, Color.AQUA, Color.FUCHSIA, Color.LIME};
        track(l.getWorld().spawn(l, Firework.class, fw -> {
            fw.getPersistentDataContainer().set(Keys.ENTITY, PersistentDataType.STRING, arena.name());
            var meta = fw.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.values()[ThreadLocalRandom.current().nextInt(FireworkEffect.Type.values().length)])
                    .withColor(colors[ThreadLocalRandom.current().nextInt(colors.length)])
                    .withFade(Color.WHITE).trail(true).build());
            meta.setPower(1);
            fw.setFireworkMeta(meta);
        }));
    }

    private void clearProjectiles() {
        World w = world();
        if (w == null) return;
        for (Projectile proj : w.getEntitiesByClass(Projectile.class)) {
            if (proj.getShooter() instanceof Player p && players.contains(p.getUniqueId())) proj.remove();
        }
    }

    // =====================================================================================
    // Border
    // =====================================================================================

    private void applyBorder(double size, double x, double z) {
        borderSize = size;
        borderX = x;
        borderZ = z;
        if (border != null) {
            border.setCenter(x, z);
            border.setSize(size);
        }
    }

    private void finishShrink() {
        if (shrinkDuration > 0 && shrinkTick < shrinkDuration) applyBorder(toSize, toX, toZ);
        shrinkTick = shrinkDuration = 0;
    }

    /** &gt; 0 = blocks outside the (square) border. */
    public double outsideDistance(Location l) {
        return outsideDistance(l, borderSize, borderX, borderZ);
    }

    private static double outsideDistance(Location l, double size, double cx, double cz) {
        double half = size / 2;
        return Math.max(Math.abs(l.getX() - cx) - half, Math.abs(l.getZ() - cz) - half);
    }

    public boolean insideBorder(Location l, double margin) {
        return border != null && l.getWorld() == world() && outsideDistance(l) <= -margin;
    }

    /** Clamp into the border (margin blocks from the edge) and find a safe standing spot. */
    public Location safeInside(Location l, double margin) {
        return Spots.findNear(clampInto(l, borderSize, borderX, borderZ, margin), 12);
    }

    private Location clampInto(Location l, double size, double cx, double cz, double margin) {
        double half = Math.max(0.5, size / 2 - margin);
        Location out = l.clone();
        if (out.getWorld() != world()) {
            out = arena.centerLocation().clone();
        }
        out.setX(clamp(out.getX(), cx - half, cx + half));
        out.setZ(clamp(out.getZ(), cz - half, cz + half));
        return out;
    }

    private void enforceBorder() {
        int interval = s().checkInterval;
        for (Player p : online(alive)) {
            if (state == GameState.ENDED || state == GameState.WAITING) return;
            if (!alive.contains(p.getUniqueId()) || p.isDead()) continue;
            Location l = p.getLocation();
            double out = l.getWorld() == world() ? outsideDistance(l) : 999;
            if (out <= 0) {
                outsideTicks.remove(p.getUniqueId());
                continue;
            }
            if (state != GameState.ROUND_ACTIVE) {
                teleport(p, safeInside(l, 1.5));
                continue;
            }
            int t = outsideTicks.merge(p.getUniqueId(), interval, Integer::sum);
            if (out > 6) {
                teleport(p, safeInside(l, 1.5));
            } else {
                Vector push = new Vector(borderX - l.getX(), 0, borderZ - l.getZ());
                if (push.lengthSquared() > 1e-6) {
                    push.normalize().multiply(s().pushStrength).setY(0.25);
                    p.setVelocity(push);
                }
            }
            int left = Math.max(0, (s().graceTime * 20 - t + 19) / 20);
            m().actionBar(p, "border-outside-actionbar", text("seconds", left));
            if (t >= s().graceTime * 20) {
                eliminate(p, EliminationReason.BORDER, null);
                if (state != GameState.ROUND_ACTIVE) return;
                continue;
            }
            if (t % 20 < interval) { // once per second
                s().play(p, "border-warning");
                if (s().borderDamage > 0) {
                    double hp = p.getHealth() - s().borderDamage;
                    if (hp <= 0) {
                        eliminate(p, EliminationReason.BORDER, null);
                        if (state != GameState.ROUND_ACTIVE) return;
                        continue;
                    }
                    p.setHealth(hp);
                    p.playHurtAnimation(0);
                }
            }
        }
        // Spectators: locked inside
        for (Player p : online(spectators)) {
            Location l = p.getLocation();
            if (l.getWorld() != world() || outsideDistance(l) > 0) {
                Location target = clampInto(l, borderSize, borderX, borderZ, 1.0);
                teleport(p, target);
            }
        }
    }

    // =====================================================================================
    // Spawns
    // =====================================================================================

    private List<Location> spawnLocations(int n, double size, double cx, double cz) {
        Location center = arena.centerLocation();
        List<Location> base = arena.spawnLocations();
        Collections.shuffle(base);
        List<Location> result = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Location l;
            if (i < base.size()) {
                l = base.get(i).clone();
            } else {
                // Not enough configured spawns: spread extra players on a ring.
                double angle = 2 * Math.PI * i / Math.max(1, n);
                double r = size / 2 * 0.8;
                l = new Location(center.getWorld(), cx + Math.cos(angle) * r, center.getY(), cz + Math.sin(angle) * r);
                l = Spots.findNear(l, 12);
            }
            if (outsideDistance(l, size, cx, cz) > -1.5) {
                l = Spots.findNear(clampInto(l, size, cx, cz, 1.5), 12);
            }
            // face the center
            Vector dir = center.toVector().subtract(l.toVector()).setY(0);
            if (dir.lengthSquared() > 1e-6) l.setDirection(dir);
            l.setPitch(0);
            result.add(l);
        }
        return result;
    }

    // =====================================================================================
    // Voting & drops
    // =====================================================================================

    public void sendVoteMenu(Player sp) {
        m().send(sp, "vote-header", text("round", round + 1));
        Component line = Component.empty();
        boolean first = true;
        for (SupportItem item : s().enabledItems()) {
            Component name = ItemFactory.displayName(s(), item);
            Component button = m().get("vote-button", comp("item", name))
                    .clickEvent(ClickEvent.runCommand("/sod vote " + item.id))
                    .hoverEvent(HoverEvent.showText(m().get("vote-hover", comp("item", name))));
            line = first ? line.append(button) : line.append(Component.space()).append(button);
            first = false;
        }
        sp.sendMessage(line);
    }

    public void vote(Player p, SupportItem item) {
        if (!spectators.contains(p.getUniqueId())) {
            m().send(p, "vote-not-spectator");
            return;
        }
        if (!votingOpen) {
            m().send(p, "vote-closed");
            return;
        }
        if (item == null || !s().item(item).enabled()) {
            m().send(p, "vote-unknown-item", text("item", item == null ? "?" : item.id));
            return;
        }
        votes.put(p.getUniqueId(), item);
        m().send(p, "vote-set", comp("item", ItemFactory.displayName(s(), item)));
        s().play(p, "vote");
    }

    /** Closes voting (if open) and builds this round's drop queue. */
    private void planDrops() {
        if (dropsPlanned) return;
        dropsPlanned = true;
        if (votingOpen) {
            votingOpen = false;
            for (Player sp : online(spectators)) m().send(sp, "vote-closing");
        }
        List<SupportItem> pool = s().enabledItems();
        if (pool.isEmpty()) return;
        if (round == 1) {
            if (s().randomFirstRound) {
                dropQueue.add(new PendingDrop(m().rawOr("arena-sender", "The Arena"),
                        pool.get(ThreadLocalRandom.current().nextInt(pool.size()))));
            }
            votes.clear();
            return;
        }
        for (Player sp : online(spectators)) {
            SupportItem pick = votes.get(sp.getUniqueId());
            if (pick == null || !s().item(pick).enabled()) pick = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
            dropQueue.add(new PendingDrop(sp.getName(), pick));
        }
        votes.clear();
    }

    private void spawnDrop(PendingDrop d) {
        Location loc = findDropLocation();
        if (loc == null) return;
        Settings.ItemSettings cfg = s().item(d.item());
        Item it = loc.getWorld().dropItem(loc, ItemFactory.support(s(), d.item()), e -> {
            e.setVelocity(new Vector(0, 0, 0));
            e.setPickupDelay(10);
            e.setUnlimitedLifetime(true);
            e.setCanMobPickup(false);
            e.setInvulnerable(true);
            e.setGlowing(false);
            e.getPersistentDataContainer().set(Keys.ENTITY, PersistentDataType.STRING, arena.name());
        });
        drops.add(new ActiveDrop(track(it), cfg.color()));
        m().send(audience(), "dropped", text("sender", d.sender()), comp("item", ItemFactory.displayName(s(), d.item())));
        s().playAt(loc, "drop");
    }

    private Location findDropLocation() {
        World w = world();
        Location center = arena.centerLocation();
        double half = borderSize / 2;
        double rMin = half * s().ringMin, rMax = half * s().ringMax;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < s().dropAttempts; attempt++) {
            double angle = r.nextDouble(Math.PI * 2);
            double radius = Math.sqrt(r.nextDouble() * (rMax * rMax - rMin * rMin) + rMin * rMin);
            int bx = (int) Math.floor(borderX + Math.cos(angle) * radius);
            int bz = (int) Math.floor(borderZ + Math.sin(angle) * radius);
            Integer y = Spots.surface(w, bx, bz, center.getBlockY(), 10, 16);
            if (y == null) continue;
            Location cand = new Location(w, bx + 0.5, y + 0.1, bz + 0.5);
            if (!insideBorder(cand, 1.5)) continue;
            if (horizontalDistance(cand, center) < Math.max(3, rMin * 0.75)) continue;
            if (!farFromDrops(cand)) continue;
            return cand;
        }
        // Fallback: a configured spawn point that's inside the border, else just off-center.
        List<Location> presets = arena.spawnLocations();
        Collections.shuffle(presets);
        for (Location p : presets) {
            Location safe = safeInside(p, 2);
            if (insideBorder(safe, 1) && Spots.standable(w, safe.getBlockX(), safe.getBlockY(), safe.getBlockZ())) {
                return new Location(w, safe.getBlockX() + 0.5, safe.getBlockY() + 0.1, safe.getBlockZ() + 0.5);
            }
        }
        Location off = center.clone().add(Math.max(3, rMin), 0, 0);
        return safeInside(off, 2).add(0, 0.1, 0);
    }

    private boolean farFromDrops(Location cand) {
        double min = s().dropSpacing;
        for (ActiveDrop d : drops) {
            if (d.entity().isValid() && d.entity().getWorld() == cand.getWorld()
                    && horizontalDistance(d.entity().getLocation(), cand) < min) return false;
        }
        return true;
    }

    private void clearDrops() {
        for (ActiveDrop d : drops) d.entity().remove();
        drops.clear();
        dropQueue.clear();
    }

    private void beams() {
        if (state != GameState.ROUND_ACTIVE) return;
        if (weaponItem != null && weaponItem.isValid() && holder == null) {
            beam(weaponItem.getLocation(), s().weaponBeam, 2.0f, 40);
        }
        Iterator<ActiveDrop> it = drops.iterator();
        while (it.hasNext()) {
            ActiveDrop d = it.next();
            if (!d.entity().isValid()) {
                it.remove();
                continue;
            }
            beam(d.entity().getLocation(), d.color(), 1.2f, 16);
        }
    }

    private static void beam(Location base, Color color, float size, int height) {
        World w = base.getWorld();
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        for (double y = 0.3; y < height; y += 0.6) {
            w.spawnParticle(Particle.DUST, base.getX(), base.getY() + y, base.getZ(), 1, 0, 0, 0, 0, dust, true);
        }
    }

    // =====================================================================================
    // Placement rules (support blocks)
    // =====================================================================================

    public boolean canPlace(Player p, SupportItem type, Location at) {
        return state == GameState.ROUND_ACTIVE && alive.contains(p.getUniqueId())
                && type != null && type.placeable() && insideBorder(at.clone().add(0.5, 0, 0.5), 0);
    }

    // =====================================================================================
    // utils
    // =====================================================================================

    private static double clamp(double v, double min, double max) {
        return min > max ? (min + max) / 2 : Math.max(min, Math.min(max, v));
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double horizontalDistance(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
