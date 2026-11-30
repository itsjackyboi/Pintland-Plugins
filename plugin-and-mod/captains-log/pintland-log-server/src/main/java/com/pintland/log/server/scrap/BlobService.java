package com.pintland.log.server.scrap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.common.Chunks;
import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.ProtocolException;
import com.pintland.log.common.Png;
import com.pintland.log.common.Sketch;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.entry.EntryService;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Moves binary items: sketches and charts down to the client (chunked, any size), and sketches up
 * from the client (chunked under Minecraft's 32 KB client limit, reassembled, checked, stored as a
 * new item or a new revision).
 */
public final class BlobService {

    private record Upload(Messages.UploadBegin begin, Chunks.Assembler assembler, long started) {}

    private final PintlandLogPlugin plugin;
    private final Map<UUID, Upload> uploads = new ConcurrentHashMap<>();

    public BlobService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    // ---- downloads ---------------------------------------------------------------------------

    public void request(Player p, Messages.BlobRequest req) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            var item = plugin.repository().get(req.itemId());
            if (item.isEmpty() || !plugin.canRead(uuid, item.get().owner())) {
                return null;
            }
            return plugin.repository().body(req.itemId(), req.rev()).orElse(null);
        }).whenComplete((rev, err) -> {
            if (err != null || rev == null) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> sendBlob(p, req.itemId(), rev.rev(), rev.format(), rev.body(), null));
        });
    }

    /** Stream bytes to a modded client: meta first, then chunks one per tick. */
    public void sendBlob(Player p, String itemId, int rev, String format, byte[] bytes, String name) {
        var chunks = Chunks.encode(bytes, Protocol.CHUNK_S2C_BYTES);
        plugin.channel().send(p, Envelope.json(Protocol.BLOB_META, new Messages.BlobMeta(itemId, rev, format,
                Chunks.sha1Hex(bytes), chunks.size(), bytes.length, name)));
        plugin.channel().sendChunks(p, Protocol.BLOB_CHUNK, chunks);
    }

    // ---- uploads -----------------------------------------------------------------------------

    public void begin(Player p, Messages.UploadBegin b) {
        long cap = Math.max(plugin.logConfig().sketchMaxBytes(), plugin.logConfig().customization().maxImageKb() * 1024L);
        if (b.total() <= 0 || (long) b.total() * Protocol.CHUNK_C2S_BYTES > cap * 2L) {
            result(p, b.uploadId(), false, b.itemId(), 0, "That sketch is too large to store.");
            return;
        }
        uploads.put(p.getUniqueId(), new Upload(b, new Chunks.Assembler(b.sha1(), b.total()), System.currentTimeMillis()));
    }

    public void chunk(Player p, byte[] body) {
        Upload u = uploads.get(p.getUniqueId());
        if (u == null) {
            return;
        }
        try {
            if (!u.assembler().add(Chunks.decode(body))) {
                return;
            }
            uploads.remove(p.getUniqueId());
            store(p, u.begin(), u.assembler().result());
        } catch (ProtocolException e) {
            uploads.remove(p.getUniqueId());
            result(p, u.begin().uploadId(), false, u.begin().itemId(), 0, "The upload was damaged in transit. Your copy is kept; try again.");
        }
    }

    /** What an upload turned out to be, after checking it. */
    private record Checked(String type, String format, int w, int h, String error) {}

    private Checked check(Player p, Messages.UploadBegin b, byte[] bytes) {
        String fmt = b.format() == null ? "" : b.format();
        if ("png".equals(fmt)) {
            var rules = plugin.logConfig().customization();
            boolean upload = b.meta() != null && b.meta().has("upload") && b.meta().get("upload").getAsBoolean();
            if (upload && !rules.allowUploads()) {
                return new Checked(null, null, 0, 0, "Adding your own images is switched off on this server.");
            }
            if (bytes.length > rules.maxImageKb() * 1024L) {
                return new Checked(null, null, 0, 0, "That image is " + bytes.length / 1024 + " KB; the limit is " + rules.maxImageKb() + " KB.");
            }
            int[] wh = Png.dimensions(bytes);
            try { // the header can lie: decode it for real
                if (wh != null && javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes)) == null) {
                    wh = null;
                }
            } catch (java.io.IOException | RuntimeException e) {
                wh = null;
            }
            if (wh == null || wh[0] < 8 || wh[1] < 8 || wh[0] > 1024 || wh[1] > 1024) {
                return new Checked(null, null, 0, 0, "That isn't a picture the book can hold (PNG, 8 to 1024 pixels a side).");
            }
            boolean sketch = b.meta() != null && b.meta().has("sketchLook");
            return new Checked(upload ? "image" : sketch ? "sketch" : "photo", "png", wh[0], wh[1], null);
        }
        if (bytes.length > plugin.logConfig().sketchMaxBytes()) {
            return new Checked(null, null, 0, 0, "Sketch is " + bytes.length / 1024 + " KB; the limit is "
                    + plugin.logConfig().sketchMaxBytes() / 1024 + " KB.");
        }
        if (!Sketch.FORMAT.equals(fmt) && !Sketch.FORMAT2.equals(fmt)) {
            return new Checked(null, null, 0, 0, "Unknown sketch format.");
        }
        try {
            Sketch sk = Sketch.decode(bytes); // refuse anything that is not a real sketch
            return new Checked("sketch", fmt, sk.w, sk.h, null);
        } catch (ProtocolException e) {
            return new Checked(null, null, 0, 0, "That is not a sketch.");
        }
    }

    private void store(Player p, Messages.UploadBegin b, byte[] bytes) {
        Checked c = check(p, b, bytes);
        if (c.error() != null) {
            result(p, b.uploadId(), false, b.itemId(), 0, c.error());
            return;
        }
        String uuid = p.getUniqueId().toString();
        String defaultTab = "sketch".equals(c.type()) ? "sketches" : "photos";
        String tab = b.tab() == null ? plugin.prefs().route(p.getUniqueId(), defaultTab) : b.tab();
        JsonObject meta = b.meta() == null ? new JsonObject() : b.meta().deepCopy();
        JsonElement subjects = meta.remove("subjects"); // checked and turned into notes below, never stored as claimed
        meta.addProperty("image", true);
        meta.addProperty("w", c.w());
        meta.addProperty("h", c.h());
        String fallbackTitle = switch (c.type()) {
            case "photo" -> "A photograph";
            case "image" -> "A picture";
            default -> "A sketch";
        };
        meta.addProperty("title", b.title() == null || b.title().isBlank() ? fallbackTitle : b.title());
        if ("photo".equals(c.type())) {
            meta.addProperty("snapshot", true);
        }
        String metaJson = plugin.effects().withFx(p, meta.toString());
        var loc = p.getLocation();
        var stamp = plugin.dates().now();
        String storedTab = tab.startsWith("crew:") ? "crew" : tab;
        long now = System.currentTimeMillis();
        String opId = "upload-" + b.uploadId();
        long quota = plugin.logConfig().customization().imageQuotaMb() * 1024L * 1024L;
        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            LogRepository.Owner owner = plugin.ownerForTab(uuid, tab); // DB thread: may check crew membership
            if (owner == null) {
                throw new LogRepository.NotOwnerException(tab);
            }
            if ("png".equals(c.format()) && repo.bytesInFormat(owner, "png") + bytes.length > quota) {
                return new Object[] {"Your book is full of pictures (" + quota / (1024 * 1024) + " MB). Nothing was removed; ask an admin for more room."};
            }
            LogRepository.WriteResult r;
            if (b.baseRev() == null || repo.get(b.itemId()).isEmpty()) {
                var item = new LogRepository.NewItem(b.itemId(), owner, storedTab, c.type(), now, stamp.absoluteDay(), stamp.text(),
                        loc.getWorld() == null ? null : loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(),
                        plugin.regionAt(loc), metaJson);
                r = repo.createBytes(item, bytes, c.format(), uuid, opId);
            } else {
                LogRepository.Owner itemOwner = repo.get(b.itemId()).get().owner();
                if (!plugin.canRead(uuid, itemOwner)) {
                    throw new LogRepository.NotOwnerException(b.itemId());
                }
                r = repo.editBytes(b.itemId(), itemOwner, b.baseRev(), bytes, c.format(), uuid, opId, now);
                repo.setMetaFlag(b.itemId(), "title", meta.get("title").getAsString());
                repo.setMetaFlag(b.itemId(), "w", c.w());
                repo.setMetaFlag(b.itemId(), "h", c.h());
            }
            return new Object[] {r, repo.get(b.itemId()).orElseThrow()};
        }).whenComplete((res, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not store upload", err);
                result(p, b.uploadId(), false, b.itemId(), 0, "Server error; your copy is kept. Try again.");
                return;
            }
            if (res[0] instanceof String refused) {
                result(p, b.uploadId(), false, b.itemId(), 0, refused);
                return;
            }
            var r = (LogRepository.WriteResult) res[0];
            var view = (LogRepository.ItemView) res[1];
            result(p, b.uploadId(), true, r.itemId(), r.rev(), null);
            plugin.channel().pushEntry(p, EntryService.Dto.entry(view));
            if (b.baseRev() == null && "png".equals(c.format())) {
                galleryCopy(p, view, r.rev(), meta);
            }
            if (b.baseRev() == null && subjects != null && subjects.isJsonArray() && !"image".equals(c.type())) {
                plugin.photoNotes().write(p, view, r.rev(), subjects.getAsJsonArray(), meta);
            }
            plugin.achievements().onPicture(p, c.type(), meta);
        }));
    }

    /**
     * The Gallery keeps a copy of every photo and sketch, whatever tab it was filed in. The copy
     * points at the same stored picture, so binning the original elsewhere leaves it here.
     */
    private void galleryCopy(Player p, LogRepository.ItemView view, int rev, JsonObject meta) {
        if ("photos".equals(view.tab())) {
            return; // filed straight into the Gallery: it is the Gallery's copy
        }
        JsonObject copy = new JsonObject();
        copy.addProperty("image", true);
        copy.addProperty("ref", view.id());
        copy.addProperty("refRev", rev);
        for (String k : new String[] {"w", "h", "title", "snapshot", "photoStyle", "sketchLook"}) {
            if (meta.has(k)) {
                copy.add(k, meta.get(k));
            }
        }
        copy.addProperty("filedIn", view.tab());
        plugin.entries().writeRaw(p, "photos", "gallery", "", copy);
    }

    private void result(Player p, String uploadId, boolean ok, String itemId, int rev, String error) {
        plugin.channel().send(p, Envelope.json(Protocol.UPLOAD_RESULT, new Messages.UploadResult(uploadId, ok, itemId, rev, error)));
    }

    public void forget(Player p) {
        uploads.remove(p.getUniqueId());
    }
}
