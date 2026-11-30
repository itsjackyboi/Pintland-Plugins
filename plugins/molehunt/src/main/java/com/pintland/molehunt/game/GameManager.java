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
import com.pintland.molehunt.world.BlazeRecipe;
import com.pintland.molehunt.world.PortalBuilder;
import com.pintland.molehunt.world.Spreader;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.boss.DragonBattle;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * Runs the game. Every method only ever touches players whose UUID is in the game's roster
 * (plus the portal blocks it built itself). There are no selectors and no console commands.
 */
public final class GameManager {

    private static final long END_DELAY_TICKS = 100;
    private static final long INTRO_DELAY_TICKS = 50;

    private final MoleHuntPlugin plugin;
    private final SpectatorVoice voice;
    private final Roster roster;
    private final SnapshotStore snapshots;
    private final Disguise disguise = new Disguise();
    private final BlazeRecipe recipe;
    private final PortalBuilder portal;
    private volatile Game game;

    public GameManager(MoleHuntPlugin plugin, SpectatorVoice voice) {
        this.plugin = plugin;
        this.voice = voice;
        this.roster = new Roster(plugin.getDataFolder(), plugin.getLogger());
        this.snapshots = new SnapshotStore(plugin.getDataFolder());
        this.recipe = new BlazeRecipe(plugin);
        this.portal = new PortalBuilder(plugin.getDataFolder(), plugin.getLogger());
    }

    public Game game() {
        return game;
    }

    public Roster roster() {
        return roster;
    }

    public BlazeRecipe recipe() {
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

    public void start(CommandSender sender, Location center) {
        if (refuseIfBusy(sender)) return;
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
            return;
        }
        if (!dead.isEmpty()) {
            error(sender, "These players are on the death screen: " + String.join(", ", dead));
            return;
        }
        if (players.size() < 2) {
            error(sender, "The roster needs at least 2 players. Add them with /mh add <player>. "
                    + "To try it alone, use /mh test.");
            return;
        }
        begin(sender, center, players, null, 1);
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
        begin(p, p.getLocation(), new ArrayList<>(List.of(p)), r, fast ? 0.1 : 1);
    }

    private boolean refuseIfBusy(CommandSender sender) {
        Game g = game;
        if (g == null) return false;
        error(sender, "A game is already " + (g.state == Game.State.STARTING ? "starting" : "running")
                + ". Use /mh stop first.");
        return true;
    }

    /** @param testRole the forced role for a solo test, or null for a normal game */
    private void begin(CommandSender sender, Location center, List<Player> players, Role testRole, double timeScale) {
        Settings s = plugin.settings();

        // 1. Snapshot everyone before anything changes. Nothing is touched if a save fails.
        for (Player p : players) {
            if (snapshots.has(p.getUniqueId())) restoreSnapshot(p, false, true); // left over from a crash
            p.closeInventory(); // crafting-grid and cursor items go back into the inventory first
        }
        for (Player p : players) {
            try {
                snapshots.save(p.getUniqueId(), Snapshot.of(p, Disguise.currentTeam(p)));
            } catch (IOException e) {
                players.forEach(q -> snapshots.delete(q.getUniqueId()));
                error(sender, "Couldn't save " + p.getName() + "'s snapshot (" + e.getMessage() + "). Nothing was changed.");
                return;
            }
        }

        Game g = new Game(s, center, testRole, timeScale);
        for (Player p : players) {
            g.roster.add(p.getUniqueId());
            g.names.put(p.getUniqueId(), p.getName());
        }
        game = g;
        info(sender, testRole != null
                ? "Starting a solo TEST game as " + testRole + (timeScale < 1 ? " with 10x faster shrinking" : "") + "..."
                : "Starting MoleHunt with " + players.size() + " players...");
        warnIfNoDragon(sender);

        if (s.buildPortalAtStart()) {
            String why = portal.build(center.getBlock());
            if (why != null) error(sender, "End portal not built: " + why);
        }

        // 2-3. Spread and teleport (chunks load async), while the shared skin resolves.
        CompletableFuture<ProfileProperty> skin = resolveSkin(s.skin(), players).exceptionally(ex -> null);
        List<CompletableFuture<?>> work = new ArrayList<>();
        work.add(skin);
        double limit = s.borderSize() / 2 - 2;
        for (Player p : players) {
            work.add(Spreader.find(center, s.spreadDistance(), limit)
                    .thenCompose(loc -> game == g && p.isOnline()
                            ? p.teleportAsync(loc, PlayerTeleportEvent.TeleportCause.PLUGIN)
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

        // 4-5. Wipe, disguise, recipe, border.
        recipe.register(g.settings);
        disguise.setSharedSkin(skin);
        for (Player p : players) {
            wipe(p);
            disguise.apply(p);
            p.discoverRecipe(recipe.key());
        }
        for (Player p : players) {
            Disguise.hideFromTab(p);
            g.border.apply(p); // after the skin refresh, which re-sends the real border
        }

        // 6. Pick the moles. Everyone sees "You are...", then the reveal a moment later.
        List<Player> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());
        int moleCount = g.testRole != null
                ? (g.testRole == Role.MOLE ? 1 : 0)
                : Math.min(g.settings.moles(), players.size() - 1);
        for (int i = 0; i < moleCount; i++) {
            g.moles.add(shuffled.get(i).getUniqueId());
        }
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
            }
        }, INTRO_DELAY_TICKS);

        g.state = Game.State.RUNNING;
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
            case RANDOM -> {
                Player pick = players.get(ThreadLocalRandom.current().nextInt(players.size()));
                return CompletableFuture.completedFuture(textures(pick.getPlayerProfile()));
            }
            case USERNAME -> {
                if (skin.username().isBlank()) return CompletableFuture.completedFuture(null);
                return Bukkit.createProfile(skin.username()).update().thenApply(GameManager::textures);
            }
            default -> {
                return CompletableFuture.completedFuture(null);
            }
        }
    }

    private static ProfileProperty textures(PlayerProfile profile) {
        return profile.getProperties().stream().filter(p -> p.getName().equals("textures")).findFirst().orElse(null);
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

        g.deathSpots.put(id, p.getLocation());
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
     * Decides whether a death has ended the game.
     *
     * @return the winning side, or null if the game goes on
     */
    private Role checkForWinner(Game g) {
        // TODO(human)
        return null;
    }

    public void onDragonDeath() {
        Game g = game;
        if (g != null && g.state == Game.State.RUNNING) end(g, Role.RUNNER);
    }

    private void end(Game g, Role winner) {
        if (game != g || g.state != Game.State.RUNNING) return;
        g.state = Game.State.ENDING;
        if (g.task != null) g.task.cancel();
        Audience everyone = Audience.audience(g.online(g.roster));
        Messages m = messages();
        m.title(everyone, winner == Role.MOLE ? "moles-win-title" : "runners-win-title", null);
        String moles = g.moles.stream().map(g.names::get).collect(Collectors.joining(", "));
        m.send(everyone, "reveal", Placeholder.unparsed("moles", moles));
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
        Game g = game;
        if (g == null) return false;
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
            boolean ghost = wasDead || (!g.isAlive(id) && p.getGameMode() == GameMode.SPECTATOR);
            if (!aborted && ghost) {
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
        return true;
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
        p.undiscoverRecipe(recipe.key());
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
