package com.pintland.log.server.identity;

import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * "Which Liquor King are you?" A one-time choice per account, locked once made. Claiming a King
 * copies their Walk of Shame and Concept pages into the player's journal; choosing "new" starts
 * a blank one. Only an admin can undo it (/log identity reset), and undoing never deletes.
 */
public final class IdentityService {

    private final PintlandLogPlugin plugin;

    public IdentityService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    /** Tell a modded client who they are, or what they can choose from. */
    public void sendState(Player p) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> new Object[] {plugin.repository().activeProfile(uuid), plugin.repository().takenProfiles()})
                .whenComplete((r, err) -> {
                    if (err != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not read identity for " + p.getName(), err);
                        return;
                    }
                    @SuppressWarnings("unchecked") Optional<String> mine = (Optional<String>) r[0];
                    @SuppressWarnings("unchecked") Set<String> taken = (Set<String>) r[1];
                    Messages.IdentityState state = state(mine.orElse(null), taken);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (p.isOnline()) {
                            plugin.channel().send(p, Envelope.json(Protocol.IDENTITY, state));
                        }
                    });
                });
    }

    private Messages.IdentityState state(String mine, Set<String> taken) {
        List<Messages.ProfileChoice> choices = new ArrayList<>();
        for (ProfileStore.Profile pr : plugin.profiles().all()) {
            choices.add(new Messages.ProfileChoice(pr.id(), pr.name(), pr.playedBy(), pr.blurb(),
                    taken.contains(pr.id()) && !pr.id().equals(mine)));
        }
        String name = mine == null ? null
                : ProfileStore.NEW_SAILOR.equals(mine) ? "A new sailor"
                : plugin.profiles().get(mine).map(ProfileStore.Profile::name).orElse(mine);
        return new Messages.IdentityState(mine, name, choices);
    }

    /** The player's own choice, from the picker in the mod. */
    public void claimFromClient(Player p, String profileId) {
        claim(p.getUniqueId(), profileId, p.getUniqueId().toString()).whenComplete((result, err) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!p.isOnline()) {
                        return;
                    }
                    Messages.IdentityResult r = err != null
                            ? new Messages.IdentityResult(false, profileId, "Server error, nothing was changed. Try again.")
                            : result;
                    plugin.channel().send(p, Envelope.json(Protocol.IDENTITY_RESULT, r));
                    sendState(p);
                    if (r.ok()) {
                        plugin.getLogger().info(p.getName() + " is now " + describe(profileId) + " in the Captain's Log");
                    }
                }));
    }

    /** Claim for any account (the player themself, or an admin with /log identity set). */
    public CompletableFuture<Messages.IdentityResult> claim(UUID player, String profileId, String by) {
        if (profileId == null || !plugin.profiles().isChoice(profileId)) {
            return CompletableFuture.completedFuture(new Messages.IdentityResult(false, profileId, "No such Liquor King."));
        }
        String uuid = player.toString();
        long now = System.currentTimeMillis();
        Optional<ProfileStore.Profile> profile = plugin.profiles().get(profileId);
        return plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            switch (repo.claim(uuid, profileId, by, now)) {
                case ALREADY_CHOSE -> {
                    return new Messages.IdentityResult(false, profileId, "Your log already knows who you are. Ask an admin if that is wrong.");
                }
                case TAKEN -> {
                    return new Messages.IdentityResult(false, profileId, "Someone has already claimed that King. Ask an admin if that is wrong.");
                }
                default -> { }
            }
            if (profile.isPresent()) {
                Seeder.apply(repo, uuid, profile.get(), now);
            }
            return new Messages.IdentityResult(true, profileId, null);
        });
    }

    /** Admin reset. Seeded pages go to the Trash (restorable); nothing is deleted. */
    public CompletableFuture<Optional<String>> reset(UUID player, String admin) {
        String uuid = player.toString();
        long now = System.currentTimeMillis();
        return plugin.database().submit(() -> {
            Optional<String> old = plugin.repository().revokeClaim(uuid, admin, now);
            if (old.isPresent() && !ProfileStore.NEW_SAILOR.equals(old.get())) {
                Seeder.withdraw(plugin.repository(), uuid, old.get(), admin, now);
            }
            return old;
        });
    }

    public String describe(String profileId) {
        if (ProfileStore.NEW_SAILOR.equals(profileId)) {
            return "a new sailor";
        }
        return plugin.profiles().get(profileId).map(ProfileStore.Profile::name).orElse(profileId);
    }
}
