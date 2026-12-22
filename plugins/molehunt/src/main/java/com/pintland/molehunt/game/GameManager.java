package com.pintland.molehunt.game;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.pintland.molehunt.MoleHuntPlugin;
import com.pintland.molehunt.border.GameBorder;
import com.pintland.molehunt.config.Messages;
import com.pintland.molehunt.config.Settings;
import com.pintland.molehunt.player.Disguise;
import com.pintland.molehunt.player.Snapshot;
import com.pintland.molehunt.player.SnapshotStore;
import com.pintland.molehunt.voice.SpectatorVoice;
import com.pintland.molehunt.world.FarSpot;
import com.pintland.molehunt.world.GameRecipes;
import com.pintland.molehunt.world.PortalBuilder;
import com.pintland.molehunt.world.Spreader;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.boss.DragonBattle;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * Runs the game. Every method only ever touches players whose UUID is in the game's roster
 * (plus the portal blocks it built itself). There are no selectors and no console commands.
 */
public final class GameManager {

    private static final long END_DELAY_TICKS = 160; // long enough to read the win title
    private static final long INTRO_DELAY_TICKS = 50;
    /** Where the portal goes, seen from the start point: the first place without a chest or the like in the way. */
    private static final int[][] PORTAL_SPOTS = {{0, 0}, {8, 0}, {-8, 0}, {0, 8}, {0, -8}};

    private final MoleHuntPlugin plugin;
    private final SpectatorVoice voice;
    private final Roster roster;
    private final SnapshotStore snapshots;
    private final Disguise disguise = new Disguise();
    private final GameRecipes recipe;
    private final PortalBuilder portal;
    private volatile Game game;
    /** Set while /mh start looks for a spot far out. */
    private Object search;

    public GameManager(MoleHuntPlugin plugin, SpectatorVoice voice) {
        this.plugin = plugin;
        this.voice = voice;
        this.roster = new Roster(plugin.getDataFolder(), plugin.getLogger());
        this.snapshots = new SnapshotStore(plugin.getDataFolder());
        this.recipe = new GameRecipes(plugin);
        this.portal = new PortalBuilder(plugin.getDataFolder(), plugin.getLogger());
    }

    public Game game() {
        return game;
    }

    public Roster roster() {
        return roster;
    }

    public GameRecipes recipes() {
        return recipe;
    }

    private Messages messages() {
        return plugin.settings().messages();
    }

    /** Cleans up anything a crash left behind. Snapshots are restored as their players join. */
    public void recover() {
        disguise.clear();
        recipe.unregister();
        portal.restore();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (snapshots.has(p.getUniqueId())) restoreSnapshot(p, true, true);
        }
    }

    // ------------------------------------------------------------------ start

    /**
     * /mh start: finds a random spot far out (startDistance) in new land and starts there with everyone on the roster.
     *
     * @param from where the sender is; only its world matters unless startDistance is 0
     */
    public void start(CommandSender sender, Location from) {
        List<Player> ready = readyRoster(sender);
        if (ready == null) return;
        Settings s = plugin.settings();
        if (s.startDistance() <= 0) {
            begin(sender, from, ready, null, 1, null, false);
            return;
        }
        World world = from.getWorld().getEnvironment() == World.Environment.NORMAL ? from.getWorld() : Bukkit.getWorlds().getFirst();
        String why = FarSpot.whyNot(world, s.startDistance());
        if (why != null) {
            error(sender, "MoleHunt can't start: " + why + ".");
            return;
        }
        info(sender, "Looking for new land at least " + String.format("%,d", (long) s.startDistance()) + " blocks out...");
        Object mine = new Object();
        search = mine;
        FarSpot.find(plugin, world, s.startDistance(), s.borderSize()).whenComplete((spot, ex) -> {
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (search != mine) return; // stopped meanwhile
                search = null;
                if (spot == null) {
                    error(sender, "No safe spot was found that far out. Try /mh start again.");
                    return;
                }
                List<Player> players = readyRoster(sender);
                if (players != null) begin(sender, spot, players, null, 1, null, true);
            });
        });
    }

    /** Everyone on the roster, if they can all play right now. Else the sender is told why not, and it's null. */
    private List<Player> readyRoster(CommandSender sender) {
        if (refuseIfBusy(sender)) return null;
        String who = impersonating();
        if (who != null) {
            error(sender, "MoleHunt can't start: " + who + ".");
            return null;
        }
        List<Player> players = new ArrayList<>();
        List<String> offline = new ArrayList<>();
        List<String> dead = new ArrayList<>();
        for (UUID id : roster.ids()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) offline.add(Roster.name(id));
            else if (p.isDead()) dead.add(p.getName());
            else players.add(p);
        }
        if (!offline.isEmpty()) {
            error(sender, "These roster players are offline: " + String.join(", ", offline)
                    + ". Wait for them or /mh remove them.");
            return null;
        }
        if (!dead.isEmpty()) {
            error(sender, "These players are on the death screen: " + String.join(", ", dead));
            return null;
        }
        if (players.size() < 2) {
            error(sender, "The roster needs at least 2 players. Add them with /mh add <player>. "
                    + "To try it alone, use /mh test.");
            return null;
        }
        return players;
    }

    /**
     * Starts a game for another plugin (the minigames hub) with exactly these players, centred on {@code center}.
     * They are already saved and emptied. The saved /mh roster is left alone. The listener hears about every elimination and how the game ended.
     *
     * @param test a solo test: one player will do, with a random role
     * @return null if the game is starting, or why it couldn't
     */
    public String startExternal(List<Player> candidates, Location center, boolean test, ExternalListener listener) {
        if (busy()) return "a MoleHunt game is already running";
        if (center == null || center.getWorld() == null) return "no start location";
        List<Player> players = new ArrayList<>();
        for (Player p : candidates) {
            if (p.isOnline() && !p.isDead()) players.add(p);
        }
        if (players.size() < (test ? 1 : 2)) return "MoleHunt needs at least 2 players";
        Role role = !test ? null : ThreadLocalRandom.current().nextBoolean() ? Role.MOLE : Role.RUNNER;
        return begin(Bukkit.getConsoleSender(), center, players, role, 1, listener, true)
                ? null : "the start failed (see the console)";
    }

    /**
     * Solo test: a full game with only this player, so one person can check every feature.
     * Nobody else is touched and the saved roster is left alone.
     *
     * @param role force MOLE or RUNNER, or null for a random pick
     * @param fast run the shrink phases 10x faster
     */
    public void startTest(Player p, Role role, boolean fast) {
        if (refuseIfBusy(p)) return;
        if (p.isDead()) {
            error(p, "You can't start a test from the death screen.");
            return;
        }
        Role r = role != null ? role : (ThreadLocalRandom.current().nextBoolean() ? Role.MOLE : Role.RUNNER);
        begin(p, p.getLocation(), new ArrayList<>(List.of(p)), r, fast ? 0.1 : 1, null, false);
    }

    /** Set by the Impersonate plugin on players wearing somebody else's skin and name, which would clash with ours. */
    private static final String IMPERSONATE_METADATA = "impersonate.disguise";

    /** Why nobody can start right now because of a player who is impersonating, or null. */
    public String impersonating() {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.hasMetadata(IMPERSONATE_METADATA)) continue;
            var values = p.getMetadata(IMPERSONATE_METADATA);
            String as = values.isEmpty() ? "" : values.getFirst().asString();
            names.add(p.getName() + (as.isBlank() ? "" : " (as " + as + ")"));
        }
        return names.isEmpty() ? null : "a player is impersonating: " + String.join(", ", names) + ". They need to /imp stop first";
    }

    /** A game is running, or /mh start is looking for a spot. */
    public boolean busy() {
        return game != null || search != null;
    }

    private boolean refuseIfBusy(CommandSender sender) {
        Game g = game;
        if (!busy()) return false;
        error(sender, "A game is already " + (g == null || g.state == Game.State.STARTING ? "starting" : "running")
                + ". Use /mh stop first.");
        return true;
    }

    /**
     * @param testRole the forced role for a solo test, or null for a normal game
     * @param external told about deaths and the result when another plugin started the game, else null
     * @param far      a real game on a random spot: always an End portal and a dragon, and everyone goes home afterwards
     * @return false if nothing was started (a snapshot couldn't be saved)
     */
    private boolean begin(CommandSender sender, Location center, List<Player> players, Role testRole, double timeScale,
                          ExternalListener external, boolean far) {
        String who = impersonating();
        if (who != null) {
            error(sender, "MoleHunt can't start: " + who + ".");
            return false;
        }
        Settings s = plugin.settings();

        // 1. Snapshot everyone before anything changes. Nothing is touched if a save fails. A host has done it already.
        for (Player p : external != null ? List.<Player>of() : players) {
            if (snapshots.has(p.getUniqueId())) restoreSnapshot(p, false, true); // left over from a crash
            p.closeInventory(); // crafting-grid and cursor items go back into the inventory first
        }
        for (Player p : external != null ? List.<Player>of() : players) {
            try {
                snapshots.save(p.getUniqueId(), Snapshot.of(p, Disguise.currentTeam(p)));
            } catch (IOException e) {
                players.forEach(q -> snapshots.delete(q.getUniqueId()));
                error(sender, "Couldn't save " + p.getName() + "'s snapshot (" + e.getMessage() + "). Nothing was changed.");
                return false;
            }
        }

        Game g = new Game(s, center, testRole, timeScale);
        g.external = external;
        g.far = far;
        for (Player p : players) {
            g.roster.add(p.getUniqueId());
            String team = Disguise.currentTeam(p);
            if (team != null) g.teams.put(p.getUniqueId(), team);
            if (far && external == null) sendHome(p.getUniqueId()); // nobody walks back from there
            g.names.put(p.getUniqueId(), p.getName());
        }
        game = g;
        info(sender, testRole != null
                ? "Starting a solo TEST game as " + testRole + (timeScale < 1 ? " with 10x faster shrinking" : "") + "..."
                : "Starting MoleHunt with " + players.size() + " players...");
        if (far) wakeDragon(sender);
        else warnIfNoDragon(sender);

        // Strongholds only exist within some 24,000 blocks of the middle of the world, so far out there's never one.
        if (far || s.buildPortalAtStart()) {
            String why = null;
            for (int[] shift : far ? PORTAL_SPOTS : new int[][]{{0, 0}}) {
                Block at = center.getBlock().getRelative(shift[0], 0, shift[1]);
                why = portal.build(at);
                if (why == null) {
                    g.portal = at.getLocation();
                    break;
                }
            }
            if (why != null) error(sender, "End portal not built: " + why);
            if (why != null && far) {
                abandon();
                return false;
            }
        }

        // 2-3. Spread and teleport (chunks load async), while a username/texture skin resolves.
        CompletableFuture<ProfileProperty> skin = resolveSkin(s.skin(), players).exceptionally(ex -> null);
        List<CompletableFuture<?>> work = new ArrayList<>();
        work.add(skin);
        double limit = s.borderSize() / 2 - 2;
        for (Player p : players) {
            work.add(Spreader.find(center, s.spreadDistance(), limit)
                    .thenCompose(loc -> game == g && p.isOnline()
                            ? g.hosted() ? CompletableFuture.completedFuture(g.external.teleport(p, loc))
                            : p.teleportAsync(loc, PlayerTeleportEvent.TeleportCause.PLUGIN)
                            : CompletableFuture.completedFuture(false))
                    .thenAccept(ok -> {
                        if (ok) g.teleported.add(p.getUniqueId());
                    })
                    .exceptionally(ex -> null));
        }
        CompletableFuture.allOf(work.toArray(CompletableFuture[]::new)).whenComplete((v, ex) -> {
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> finishStart(g, sender, skin.getNow(null)));
            }
        });
        return true;
    }

    private void finishStart(Game g, CommandSender sender, ProfileProperty skin) {
        if (game != g) return; // stopped while players were being spread
        World world = g.world();
        if (world == null) {
            error(sender, "The start world was unloaded. Start cancelled.");
            stop();
            return;
        }

        // Anyone who quit, died or couldn't be teleported sits this one out. Nothing was wiped yet,
        // and their snapshot sends them back where they were (now, or when they rejoin/respawn).
        List<Player> players = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (UUID id : List.copyOf(g.roster)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !p.isDead() && g.teleported.contains(id)) {
                players.add(p);
                continue;
            }
            g.roster.remove(id);
            dropped.add(g.names.get(id));
            if (g.hosted()) {
                g.external.release(id);
                continue;
            }
            sendHome(id);
            if (p != null) restoreSnapshot(p, false, false);
        }
        if (!dropped.isEmpty()) error(sender, "Left out (quit, died or couldn't teleport): " + String.join(", ", dropped));
        int needed = g.testRole != null ? 1 : 2;
        if (players.size() < needed) {
            error(sender, "Fewer than " + needed + " player(s) left. Start cancelled.");
            stop();
            return;
        }

        // 4. Pick the moles.
        List<Player> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());
        int moleCount = g.testRole != null
                ? (g.testRole == Role.MOLE ? 1 : 0)
                : Math.min(g.settings.moles(), players.size() - 1);
        for (int i = 0; i < moleCount; i++) {
            g.moles.add(shuffled.get(i).getUniqueId());
        }

        // 5. Wipe, disguise, recipes, border.
        recipe.register(g.settings);
        disguise.setSharedSkin(pickSkin(players, g.settings.skin().mode(), skin));
        for (Player p : players) {
            wipe(p);
            disguise.apply(p);
            p.discoverRecipes(recipe.keys());
        }
        for (Player p : players) {
            Disguise.hideFromTab(p);
            g.border.apply(p); // after the skin refresh, which re-sends the real border
        }

        // 6. Everyone sees "You are...", then their role a moment later.
        for (Player p : players) {
            g.alive.add(p.getUniqueId());
            messages().title(p, "intro-title", null);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (game != g) return;
            for (Player p : g.online(g.roster)) {
                boolean mole = g.moles.contains(p.getUniqueId());
                messages().title(p, mole ? "role-mole-title" : "role-runner-title",
                        mole ? "role-mole-subtitle" : "role-runner-subtitle");
                tellRole(g, p);
                if (g.portal != null) messages().send(p, "portal-built", Placeholder.unparsed("x", String.valueOf(g.portal.getBlockX())),
                        Placeholder.unparsed("y", String.valueOf(g.portal.getBlockY())),
                        Placeholder.unparsed("z", String.valueOf(g.portal.getBlockZ())));
            }
        }, INTRO_DELAY_TICKS);

        g.state = Game.State.RUNNING;
        if (g.hosted()) g.external.started();
        g.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(g), 20, 20);
        info(sender, "MoleHunt started: " + players.size() + " players, " + moleCount + " mole(s), border "
                + GameBorder.format(g.border.size()) + ".");
        plugin.getLogger().info("Moles: " + g.moles.stream().map(g.names::get).collect(Collectors.joining(", ")));
    }

    private static void wipe(Player p) {
        p.closeInventory();
        p.setItemOnCursor(null);
        p.getInventory().clear();
        p.setGameMode(GameMode.SURVIVAL);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setExhaustion(0);
        p.clearActivePotionEffects();
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setRemainingAir(p.getMaximumAir());
        p.setTotalExperience(0);
        p.setLevel(0);
        p.setExp(0);
    }

    private CompletableFuture<ProfileProperty> resolveSkin(Settings.Skin skin, List<Player> players) {
        switch (skin.mode()) {
            case TEXTURE -> {
                if (skin.value().isBlank()) return CompletableFuture.completedFuture(null);
                String sig = skin.signature().isBlank() ? null : skin.signature();
                return CompletableFuture.completedFuture(new ProfileProperty("textures", skin.value(), sig));
            }
            // RANDOM is picked in pickSkin, from the players still in the game after the spread.
            case USERNAME -> {
                if (skin.username().isBlank()) return CompletableFuture.completedFuture(null);
                return Bukkit.createProfile(skin.username()).update().thenApply(GameManager::textures);
            }
            default -> {
                return CompletableFuture.completedFuture(null);
            }
        }
    }

    /**
     * The skin everyone wears. In random mode it's a fresh, fair pick from every roster player who has a
     * skin, made on its own and not linked to who the moles are (so it can be a mole's skin, or anyone's).
     * The owner's name goes to the console so admins can check it. Null = leave skins alone.
     */
    private ProfileProperty pickSkin(List<Player> players, Settings.SkinMode mode, ProfileProperty configured) {
        if (mode != Settings.SkinMode.RANDOM) return configured;
        List<Player> withSkin = players.stream().filter(p -> textures(p.getPlayerProfile()) != null).toList();
        if (withSkin.isEmpty()) return null;
        Player owner = withSkin.get(ThreadLocalRandom.current().nextInt(withSkin.size()));
        plugin.getLogger().info("Shared skin: " + owner.getName() + "'s (random pick from "
                + withSkin.size() + " player(s))");
        return textures(owner.getPlayerProfile());
    }

    private static ProfileProperty textures(PlayerProfile profile) {
        return profile.getProperties().stream().filter(p -> p.getName().equals("textures")).findFirst().orElse(null);
    }

    /**
     * A dead Ender Dragon comes back for the game. The End only does this while somebody is there, so it takes about
     * half a minute from the moment the first player arrives.
     */
    private void wakeDragon(CommandSender sender) {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() != World.Environment.THE_END) continue;
            DragonBattle battle = w.getEnderDragonBattle();
            if (battle == null || !battle.hasBeenPreviouslyKilled() || battle.getEnderDragon() != null) continue;
            if (battle.getRespawnPhase() != DragonBattle.RespawnPhase.NONE) continue; // already on its way
            if (battle.initiateRespawn(List.of())) info(sender, "The Ender Dragon was dead. It comes back once someone reaches the End.");
            else warnIfNoDragon(sender);
        }
    }

    private void warnIfNoDragon(CommandSender sender) {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() != World.Environment.THE_END) continue;
            DragonBattle battle = w.getEnderDragonBattle();
            if (battle != null && battle.hasBeenPreviouslyKilled() && battle.getEnderDragon() == null) {
                error(sender, "No living Ender Dragon found in '" + w.getName() + "' (it may just be unloaded). "
                        + "If it was killed, respawn it with 4 End Crystals before the runners get there.");
            }
        }
    }

    // ------------------------------------------------------------------ running

    private void tick(Game g) {
        World world = g.world();
        if (world == null) {
            plugin.getLogger().warning("Start world is gone; stopping the game.");
            stop();
            return;
        }
        g.border.tick(g.online(g.roster), world, g.online(g.alive), messages());
    }

    public void onDeath(PlayerDeathEvent e) {
        Game g = game;
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (g == null || !g.inRoster(id)) return;
        e.deathMessage(null);
        if (g.state != Game.State.RUNNING || !g.alive.remove(id)) return;

        dropEverything(e, p);
        g.deathSpots.put(id, p.getLocation());
        if (g.external != null) {
            Player killer = p.getKiller();
            UUID killerId = killer != null && !killer.equals(p) && g.inRoster(killer.getUniqueId())
                    ? killer.getUniqueId() : null;
            tellExternal(() -> g.external.death(id, killerId));
        }
        voice.add(id);
        Messages m = messages();
        m.send(p, "eliminated-self");
        m.send(Audience.audience(g.online(g.roster)), "eliminated-broadcast",
                Placeholder.unparsed("alive", String.valueOf(g.alive.size())));
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && p.isDead()) p.spigot().respawn(); // skip the death screen
        });

        Role winner = checkForWinner(g);
        if (winner != null) {
            Bukkit.getScheduler().runTask(plugin, () -> end(g, winner));
        }
    }

    /**
     * An eliminated player's game items always fall on the ground for others to take, even with the
     * keepInventory game rule or a keep-inventory plugin (e.g. EssentialsX essentials.keepinv). Their own
     * items come back from the snapshot when the round ends.
     */
    private static void dropEverything(PlayerDeathEvent e, Player p) {
        e.getItemsToKeep().clear();
        if (!e.getKeepInventory()) return; // vanilla already put the inventory in the drops
        e.setKeepInventory(false);
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && !item.isEmpty() && !item.containsEnchantment(Enchantment.VANISHING_CURSE)) {
                e.getDrops().add(item.clone());
            }
        }
    }

    /**
     * Decides whether a death has ended the game. Players who are offline still count as alive.
     *
     * @return the winning side, or null if the game goes on
     */
    private Role checkForWinner(Game g) {
        if (g.testRole != null) {
            // Solo test: the only player just died, so the other side wins.
            return g.testRole == Role.MOLE ? Role.RUNNER : Role.MOLE;
        }
        if (g.aliveRunners() == 0) return Role.MOLE;
        if (g.aliveMoles() == 0) return Role.RUNNER; // however the last mole died: mob, drowning, lava, fall...
        return null;
    }

    public void onDragonDeath() {
        Game g = game;
        if (g != null && g.state == Game.State.RUNNING) end(g, Role.RUNNER);
    }

    private void end(Game g, Role winner) {
        if (game != g || g.state != Game.State.RUNNING) return;
        g.state = Game.State.ENDING;
        g.winner = winner;
        if (g.task != null) g.task.cancel();
        Audience everyone = Audience.audience(g.online(g.roster));
        Messages m = messages();
        String moles = g.moles.stream().map(g.names::get).collect(Collectors.joining(", "));
        if (moles.isEmpty()) moles = "nobody";
        var molesTag = Placeholder.unparsed("moles", moles);
        Title.Times times = Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(6), Duration.ofSeconds(1));
        for (Player p : g.online(g.roster)) {
            boolean won = g.moles.contains(p.getUniqueId()) == (winner == Role.MOLE);
            p.showTitle(Title.title(
                    m.get(winner == Role.MOLE ? "moles-win-title" : "runners-win-title"),
                    m.get(won ? "win-subtitle" : "lose-subtitle", molesTag),
                    times));
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_DEATH, 0.8f, 1f);
        }
        m.send(everyone, "reveal", molesTag);
        plugin.getLogger().info(winner + "S win. Moles were: " + moles);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (game == g) stop();
        }, END_DELAY_TICKS);
    }

    // ------------------------------------------------------------------ joins, respawns, worlds

    public void onJoin(Player p) {
        Game g = game;
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (g != null && game == g && g.inRoster(id)) {
                if (g.state == Game.State.STARTING) return;
                disguise.apply(p); // their skin came back from Mojang when they logged in
                if (!g.isAlive(id) && !p.isDead()) p.setGameMode(GameMode.SPECTATOR);
                refreshView(g, p);
                if (g.state == Game.State.RUNNING) tellRole(g, p); // reminder
            } else if (snapshots.has(id)) {
                restoreSnapshot(p, true, true);
            }
            if (game == g && g != null && g.state != Game.State.STARTING) {
                for (Player r : g.online(g.roster)) p.unlistPlayer(r);
            }
        });
    }

    public void onRespawn(PlayerRespawnEvent e) {
        Game g = game;
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (g != null && g.inRoster(id)) {
            if (g.state == Game.State.STARTING || g.isAlive(id)) return;
            Location spot = g.deathSpots.get(id);
            if (spot != null && spot.isWorldLoaded()) e.setRespawnLocation(spot);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || game != g) return;
                p.setGameMode(GameMode.SPECTATOR);
                refreshView(g, p);
            });
        } else if (snapshots.has(id)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) restoreSnapshot(p, true, true);
            });
        }
    }

    public void onWorldChange(Player p) {
        Game g = game;
        if (g != null && g.state != Game.State.STARTING && g.inRoster(p.getUniqueId())) refreshView(g, p);
    }

    /** Re-applies what a respawn, relog or world change wipes on the client: tab hiding and the border. */
    private void refreshView(Game g, Player p) {
        Disguise.hideFromTab(p);
        if (p.getWorld().getUID().equals(g.worldId)) {
            g.border.apply(p);
        } else {
            p.setWorldBorder(null); // e.g. the End keeps its own vanilla border
        }
    }

    // ------------------------------------------------------------------ stop / restore

    /**
     * Ends the game and puts everything back. Players stay where they are, except eliminated spectators,
     * who are placed next to a random survivor. A start that never finished sends everyone home instead.
     * Returns false if no game was running.
     */
    public boolean stop() {
        boolean searching = search != null;
        search = null;
        Game g = game;
        if (g == null) return searching;
        game = null;
        boolean aborted = g.state == Game.State.STARTING;
        if (g.task != null) g.task.cancel();
        recipe.unregister();
        voice.clear();
        List<Player> survivors = g.online(g.alive).stream()
                .filter(p -> !p.isDead() && p.getGameMode() != GameMode.SPECTATOR).toList();
        for (UUID id : g.roster) {
            if (aborted) sendHome(id);
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue; // restored when they next join
            boolean wasDead = p.isDead();
            if (wasDead) p.spigot().respawn(); // a skin refresh on the death screen confuses the client
            disguise.remove(p);
            p.setWorldBorder(null);
            if (g.hosted()) {
                undisguise(g, p);
                continue; // the host gives them their things back and sends them home
            }
            boolean ghost = wasDead || (!g.isAlive(id) && p.getGameMode() == GameMode.SPECTATOR);
            if (!aborted && !g.far && ghost) {
                if (survivors.isEmpty()) {
                    dropToGround(p);
                } else {
                    p.teleport(survivors.get(ThreadLocalRandom.current().nextInt(survivors.size())).getLocation());
                }
            }
            restoreSnapshot(p, true, false);
        }
        disguise.clear();
        portal.restore();
        if (g.external != null) {
            if (g.winner != null) {
                Set<UUID> winners = new HashSet<>();
                for (UUID id : g.roster) {
                    if (g.moles.contains(id) == (g.winner == Role.MOLE)) winners.add(id);
                }
                tellExternal(() -> g.external.finished(winners));
            } else {
                String why = aborted ? "the start was cancelled" : "the game was stopped";
                tellExternal(() -> g.external.aborted(why));
            }
        }
        return true;
    }

    /** Hosted games: what a snapshot would have undone besides the player's own things. */
    private void undisguise(Game g, Player p) {
        p.undiscoverRecipes(recipe.keys());
        Disguise.restoreTeam(p.getName(), g.teams.get(p.getUniqueId()));
    }

    /** Someone left a hosted game for good. What they carried stays behind. True if they were still in it. */
    public boolean leaveHosted(UUID id) {
        Game g = game;
        if (g == null || !g.hosted() || !g.roster.contains(id)) return false;
        Player p = Bukkit.getPlayer(id);
        boolean wasIn = g.state == Game.State.STARTING || g.alive.remove(id) && g.state == Game.State.RUNNING;
        g.roster.remove(id);
        voice.remove(id);
        if (p != null) {
            if (wasIn && g.state == Game.State.RUNNING && !p.isDead()) {
                for (ItemStack item : p.getInventory().getContents()) {
                    if (item != null && !item.isEmpty()) p.getWorld().dropItemNaturally(p.getLocation(), item);
                }
            }
            disguise.remove(p);
            undisguise(g, p);
        }
        if (g.state != Game.State.RUNNING || !wasIn) return wasIn;
        messages().send(Audience.audience(g.online(g.roster)), "eliminated-broadcast",
                Placeholder.unparsed("alive", String.valueOf(g.alive.size())));
        Role winner = checkForWinner(g);
        if (winner != null) Bukkit.getScheduler().runTask(plugin, () -> end(g, winner));
        return true;
    }

    /** The start failed before anyone was moved: forget the game and give everyone their things back. */
    private void abandon() {
        Game g = game;
        if (g == null) return;
        game = null;
        for (Player p : g.online(g.roster)) if (!g.hosted()) restoreSnapshot(p, false, false);
    }

    /** A broken listener must never stop MoleHunt from cleaning up. */
    private void tellExternal(Runnable call) {
        try {
            call.run();
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "the minigames hub hook failed", t);
        }
    }

    /** Flags a snapshot so the player is also sent back to where they were. */
    private void sendHome(UUID id) {
        try {
            snapshots.markReturnHome(id);
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't update snapshot for " + id + ": " + e.getMessage());
        }
    }

    private static void dropToGround(Player p) {
        Location l = p.getLocation();
        World w = l.getWorld();
        Block top = w.getHighestBlockAt(l.getBlockX(), l.getBlockZ(), HeightMap.MOTION_BLOCKING_NO_LEAVES);
        p.teleport(top.getY() > w.getMinHeight()
                ? new Location(w, top.getX() + 0.5, top.getY() + 1, top.getZ() + 0.5, l.getYaw(), l.getPitch())
                : w.getSpawnLocation());
    }

    /** Role reminder in chat. Moles also learn who the other moles are. */
    private void tellRole(Game g, Player p) {
        Messages m = messages();
        UUID id = p.getUniqueId();
        if (!g.moles.contains(id)) {
            m.send(p, "role-runner-chat");
            return;
        }
        m.send(p, "role-mole-chat");
        List<String> others = g.moles.stream().filter(o -> !o.equals(id)).map(g.names::get).toList();
        if (others.isEmpty()) {
            m.send(p, "mole-alone");
        } else {
            m.send(p, "mole-team", Placeholder.unparsed("moles", String.join(", ", others)));
        }
    }

    public void reset() {
        stop();
        roster.clear();
        recipe.unregister();
    }

    /**
     * Gives a player back what their snapshot holds. A dead player is finished off when they respawn.
     *
     * @param ground move a leftover spectator (e.g. one who logged off mid-game) down to solid ground
     *               before they leave spectator mode, so they don't fall
     */
    private void restoreSnapshot(Player p, boolean notify, boolean ground) {
        p.undiscoverRecipes(recipe.keys());
        Snapshot snap = snapshots.load(p.getUniqueId());
        if (snap == null || p.isDead()) return;
        if (ground && !snap.returnHome() && p.getGameMode() == GameMode.SPECTATOR
                && snap.gameMode() != GameMode.SPECTATOR) {
            dropToGround(p);
        }
        snap.apply(p);
        Disguise.restoreTeam(p.getName(), snap.previousTeam());
        snapshots.delete(p.getUniqueId());
        if (notify) messages().send(p, "game-over");
    }

    // ------------------------------------------------------------------ status

    public void status(CommandSender sender) {
        Game g = game;
        if (g == null) {
            info(sender, "No game running. Roster (" + roster.ids().size() + "): " + String.join(", ", roster.names()));
            return;
        }
        World w = g.world();
        info(sender, "State: " + g.state + (g.testRole != null ? " (solo test as " + g.testRole + ")" : "")
                + " in " + (w == null ? "?" : w.getName())
                + " at " + g.center.getBlockX() + ", " + g.center.getBlockZ());
        info(sender, "Players: " + g.alive.size() + " alive of " + g.roster.size());
        info(sender, "Border: " + GameBorder.format(g.border.size()) + " (" + g.border.phaseStatus() + ")");
    }

    static void info(CommandSender to, String text) {
        to.sendMessage(Component.text("[MoleHunt] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.GRAY)));
    }

    static void error(CommandSender to, String text) {
        to.sendMessage(Component.text("[MoleHunt] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.RED)));
    }
}
