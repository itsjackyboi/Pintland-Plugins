package com.pintland.log.server.scrap;

import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.ScrapbookRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Player-made stamps, wax seals, stickers, tape and borders, drawn in the book's pixel editor.
 *
 * <p>Sharing rule (decided 2026-11-13): the six Liquor Kings (accounts with a King claim) can
 * gift and publish freely. A new sailor's design goes to an admin approval queue before anyone
 * else can see it, gifted or public. Concept rewards are always chosen by an admin.
 */
public final class CosmeticService {

    public static final Set<String> KINDS = Set.of("stamp", "seal", "sticker", "tape", "border");
    private static final int MAX_PNG = 6 * 1024;

    private final PintlandLogPlugin plugin;

    public CosmeticService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public void handle(Player p, Messages.CosmeticAction a) {
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        String action = a.action() == null ? "list" : a.action();
        byte[] png = null;
        if ("save".equals(action)) {
            png = validPng(a.png());
            if (png == null || a.kind() == null || !KINDS.contains(a.kind())) {
                plugin.shares().notice(p, "That design could not be saved (16x16 or 32x32 PNG only).");
                return;
            }
        }
        String giftTo = null;
        if ("gift".equals(action) && a.player() != null) {
            @SuppressWarnings("deprecation") OfflinePlayer t = Bukkit.getOfflinePlayer(a.player());
            giftTo = t.getUniqueId().toString();
        }
        byte[] pngFinal = png;
        String giftFinal = giftTo;
        plugin.database().submit(() -> {
            ScrapbookRepository repo = plugin.scrapbook();
            boolean king = plugin.repository().activeProfile(uuid).filter(id -> !"new".equals(id)).isPresent();
            String msg = null;
            Messages.Cosmetic image = null;
            switch (action) {
                case "save" -> {
                    String name = a.name() == null || a.name().isBlank() ? "Untitled " + a.kind() : a.name().strip();
                    repo.saveCosmetic(uuid, a.kind(), name.length() > 32 ? name.substring(0, 32) : name, pngFinal, "private", now);
                    msg = "Saved \"" + name + "\" to your cosmetics.";
                }
                case "publish" -> {
                    var c = repo.cosmetic(a.id());
                    if (c.isEmpty() || !c.get().author().equals(uuid)) {
                        msg = "Only the designer can share a design.";
                    } else if (king) {
                        repo.setCosmeticStatus(a.id(), "public", uuid, now);
                        msg = "\"" + c.get().name() + "\" is now available to everyone.";
                    } else {
                        repo.setCosmeticStatus(a.id(), "pending", uuid, now);
                        msg = "\"" + c.get().name() + "\" is waiting for an admin to approve it.";
                    }
                }
                case "gift" -> {
                    var c = repo.cosmetic(a.id());
                    if (c.isEmpty() || giftFinal == null || !repo.owns(a.id(), uuid)) {
                        msg = "You can only gift designs you own.";
                    } else if (!king && c.get().author().equals(uuid) && !"public".equals(c.get().status())) {
                        repo.setCosmeticStatus(a.id(), "pending", uuid, now);
                        msg = "New sailors' designs need an admin's approval first. Sent for review.";
                    } else {
                        repo.grantCosmetic(a.id(), giftFinal, uuid, now);
                        msg = "Gifted \"" + c.get().name() + "\" to " + a.player() + ".";
                    }
                }
                case "image" -> {
                    var c = repo.cosmetic(a.id());
                    if (c.isPresent() && (repo.owns(a.id(), uuid) || "public".equals(c.get().status()))) {
                        image = new Messages.Cosmetic(c.get().id(), c.get().kind(), c.get().name(), c.get().author(), c.get().status(),
                                true, Base64.getEncoder().encodeToString(c.get().png()));
                    }
                }
                default -> { }
            }
            return new Object[] {msg, image == null ? list(uuid) : new Messages.CosmeticList(List.of(image))};
        }).whenComplete((r, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || !p.isOnline()) {
                return;
            }
            if (r[0] != null) {
                plugin.shares().notice(p, (String) r[0]);
            }
            plugin.channel().send(p, Envelope.json(Protocol.COSMETIC_LIST, r[1]));
        }));
    }

    /** DB thread only. */
    public Messages.CosmeticList list(String player) throws java.sql.SQLException {
        List<Messages.Cosmetic> out = new ArrayList<>();
        for (var c : plugin.scrapbook().cosmeticsFor(player)) {
            out.add(new Messages.Cosmetic(c.id(), c.kind(), c.name(), name(c.author()), c.status(),
                    plugin.scrapbook().owns(c.id(), player), null));
        }
        return new Messages.CosmeticList(out);
    }

    private static String name(String uuid) {
        String n = Bukkit.getOfflinePlayer(UUID.fromString(uuid)).getName();
        return n == null ? "someone" : n;
    }

    /** A small, real PNG of an allowed size, or null. */
    static byte[] validPng(String base64) {
        if (base64 == null) {
            return null;
        }
        try {
            byte[] png = Base64.getDecoder().decode(base64);
            if (png.length > MAX_PNG) {
                return null;
            }
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            if (img == null || img.getWidth() != img.getHeight() || (img.getWidth() != 16 && img.getWidth() != 32)) {
                return null;
            }
            return png;
        } catch (Exception e) {
            return null;
        }
    }
}
