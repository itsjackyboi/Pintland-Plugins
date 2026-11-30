package com.pintland.log.server.scrap;

import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.ScrapbookRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Ship's logs: a crew shares one log everyone in it can read and write. Same protections as a
 * personal log (revisions, Trash, no hard deletes). Crew items are owned by the crew, so a member
 * who leaves can no longer write, but what they wrote stays.
 */
public final class CrewService {

    private final PintlandLogPlugin plugin;

    public CrewService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public void handle(Player p, Messages.CrewAction a) {
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        String action = a.action() == null ? "list" : a.action();
        String targetUuid = null;
        if ("invite".equals(action) && a.player() != null) {
            @SuppressWarnings("deprecation") OfflinePlayer t = Bukkit.getOfflinePlayer(a.player());
            targetUuid = t.getUniqueId().toString();
        }
        String target = targetUuid;
        plugin.database().submit(() -> {
            ScrapbookRepository repo = plugin.scrapbook();
            String msg = null;
            switch (action) {
                case "create" -> {
                    String name = a.name() == null || a.name().isBlank() ? p.getName() + "'s crew" : a.name().strip();
                    repo.createCrew(name.length() > 32 ? name.substring(0, 32) : name, uuid, now);
                    msg = "Crew \"" + name + "\" founded. Invite your hands from the crew page.";
                }
                case "invite" -> {
                    if (a.crewId() == null || target == null || !repo.isMember(a.crewId(), uuid)) {
                        msg = "Only crew members can invite.";
                    } else {
                        repo.invite(a.crewId(), target, uuid, now);
                        msg = "Invited " + a.player() + ".";
                    }
                }
                case "join" -> msg = a.crewId() != null && repo.join(a.crewId(), uuid, now) ? "Welcome aboard." : "No invitation to that crew.";
                case "leave" -> {
                    if (a.crewId() != null) {
                        repo.leave(a.crewId(), uuid, now);
                        msg = "You left the crew. What you wrote stays in its log.";
                    }
                }
                default -> { }
            }
            return new Object[] {msg, state(uuid)};
        }).whenComplete((r, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || !p.isOnline()) {
                return;
            }
            if (r[0] != null) {
                plugin.shares().notice(p, (String) r[0]);
            }
            plugin.channel().send(p, Envelope.json(Protocol.CREW_STATE, r[1]));
            if (target != null) {
                Player invited = Bukkit.getPlayer(UUID.fromString(target));
                if (invited != null) {
                    invited.sendMessage("§6[Log] §r" + p.getName() + " invited you to a ship's log. Open your log's crew page to join.");
                    sendState(invited);
                }
            }
        }));
    }

    /** DB thread only. */
    public Messages.CrewState state(String player) throws java.sql.SQLException {
        List<Messages.CrewInfo> out = new ArrayList<>();
        for (var c : plugin.scrapbook().crewsOf(player)) {
            out.add(new Messages.CrewInfo(c.id(), c.name(), names(c.members()), false));
        }
        for (var c : plugin.scrapbook().invitesOf(player)) {
            out.add(new Messages.CrewInfo(c.id(), c.name(), names(c.members()), true));
        }
        return new Messages.CrewState(out);
    }

    public void sendState(Player p) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> state(uuid)).whenComplete((s, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err == null && p.isOnline()) {
                plugin.channel().send(p, Envelope.json(Protocol.CREW_STATE, s));
            }
        }));
    }

    private static List<String> names(List<String> uuids) {
        List<String> out = new ArrayList<>();
        for (String u : uuids) {
            String n = Bukkit.getOfflinePlayer(UUID.fromString(u)).getName();
            out.add(n == null ? u.substring(0, 8) : n);
        }
        return out;
    }
}
