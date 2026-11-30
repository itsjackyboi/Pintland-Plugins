package com.pintland.log.server.scrap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pintland.log.common.Messages;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * What a photo or sketch was of. The viewfinder picks ONE subject (the one in the foreground,
 * nearest the centre) and says what it is; nothing it claims is taken on trust:
 * <ul>
 *   <li>a creature must be a real entity of that type, in the same world, near the player;</li>
 *   <li>an NPC must carry Citizens' "NPC" metadata;</li>
 *   <li>an artifact must really carry lore: the item in the player's hand, or the item in a frame
 *       or on the ground that was the subject;</li>
 *   <li>trees and plants are cosmetic, so only their ids are checked for shape.</li>
 * </ul>
 * From that: a field note beside the picture, a Field Guide plate (first of a species, via the
 * inbox), an NPC's description box with their later chat lines as placeholder quotes, or an
 * Artifacts page with the item's name and lore.
 */
public final class PhotoNotes {

    private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,40}");
    private static final double NEAR = 128;

    private final PintlandLogPlugin plugin;

    public PhotoNotes(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public void write(Player p, LogRepository.ItemView image, int rev, JsonArray subjects, JsonObject imageMeta) {
        if (subjects == null || subjects.isEmpty() || !subjects.get(0).isJsonObject()) {
            return;
        }
        JsonObject s = subjects.get(0).getAsJsonObject(); // only the foreground subject counts
        String kind = str(s, "kind", "");
        UUID who = p.getUniqueId();
        boolean notesOn = plugin.logConfig().customization().photoNotes();
        switch (kind) {
            case "npc" -> {
                String npc = verifiedNpc(p, str(s, "uuid", null));
                if (npc != null && notesOn && plugin.prefs().wants(who, "npc-portrait-box")) {
                    npcBox(p, image, rev, npc);
                }
            }
            case "artifact" -> artifact(p, image, rev, s);
            case "animal", "hostile", "tree", "plant" -> {
                String key = shortId(str(s, "id", ""));
                if (key == null) {
                    return;
                }
                if (("animal".equals(kind) || "hostile".equals(kind)) && !verifiedEntity(p, str(s, "uuid", null), key)) {
                    return;
                }
                plugin.fieldGuide().fromPicture(p, key, image.id(), rev);
                if (notesOn && plugin.prefs().wants(who, "photo-note")) {
                    fieldNote(p, image, kind, key, imageMeta);
                }
            }
            default -> { }
        }
    }

    private void fieldNote(Player p, LogRepository.ItemView image, String kind, String key, JsonObject imageMeta) {
        UUID who = p.getUniqueId();
        String region = plugin.regionAt(p.getLocation());
        Map<String, String> vars = new HashMap<>();
        vars.put("player", p.getName());
        vars.put("location", region == null ? "the open sea" : plugin.firstVisitNames().apply(region));
        vars.put("date", plugin.dates().now().text());
        vars.put("biome", str(imageMeta, "biome", pretty(p.getLocation().getBlock().getBiome().getKey().getKey())));
        vars.put("time", timeOfDay(p.getWorld().getTime()));
        vars.put("weather", p.getWorld().hasStorm() ? (p.getWorld().isThundering() ? "in a thunderstorm" : "in the rain") : "under a clear sky");
        String name = pretty(key).toLowerCase(Locale.ROOT);
        vars.put("animal", name);
        vars.put("tree", name);
        vars.put("plant", name);
        var decision = plugin.prefs().decide(who, "photo-note", vars, image.tab(), null);
        List<String> lines = !decision.ownLines().isEmpty() ? decision.ownLines() : plugin.subjectNotes().linesFor(key, kind);
        if (lines.isEmpty()) {
            return;
        }
        JsonObject meta = new JsonObject();
        meta.addProperty("note", true);
        meta.addProperty("attachedTo", image.id());
        meta.addProperty("subject", key);
        meta.addProperty("subjectKind", kind);
        plugin.entries().writeRaw(p, image.tab(), "photo-note", plugin.templates().renderFrom(lines, "photo-note|" + key + "|" + who, vars), meta);
    }

    /** A blank box beside a photo of an NPC, and the photo on their People card. */
    private void npcBox(Player p, LogRepository.ItemView image, int rev, String npc) {
        JsonObject meta = new JsonObject();
        meta.addProperty("box", true);
        meta.addProperty("npc", npc);
        meta.addProperty("attachedTo", image.id());
        meta.addProperty("hint", plugin.subjectNotes().npcBoxHint().replace("{npc}", npc));
        meta.addProperty("title", npc);
        plugin.entries().writeRaw(p, image.tab(), "npc-box", "", meta);
        JsonObject card = new JsonObject();
        card.addProperty("image", true);
        card.addProperty("ref", image.id());
        card.addProperty("refRev", rev);
        card.addProperty("npc", npc);
        card.addProperty("title", npc);
        card.addProperty("tape", true);
        plugin.entries().writeRaw(p, plugin.prefs().route(p.getUniqueId(), "people"), "npc-photo", "", card);
        plugin.achievements().countNpcPortrait(p, npc);
    }

    /** An item with lore: its name, its lore, the picture, and a box for the player's own notes. */
    private void artifact(Player p, LogRepository.ItemView image, int rev, JsonObject s) {
        ItemStack stack = null;
        if ("held".equals(str(s, "source", ""))) {
            stack = p.getInventory().getItemInMainHand();
        } else {
            Entity e = entity(str(s, "uuid", null));
            if (near(p, e)) {
                if (e instanceof Item it) {
                    stack = it.getItemStack();
                } else if (e instanceof ItemFrame f) {
                    stack = f.getItem();
                }
            }
        }
        ItemMeta im = stack == null || stack.getType().isAir() ? null : stack.getItemMeta();
        if (im == null || !im.hasLore() || im.lore() == null) {
            plugin.shares().notice(p, "That item carries no lore, so it isn't an artifact. The picture is kept.");
            return;
        }
        String name = PlainTextComponentSerializer.plainText().serialize(stack.effectiveName());
        StringBuilder lore = new StringBuilder();
        JsonArray loreLines = new JsonArray();
        for (var line : im.lore()) {
            String l = PlainTextComponentSerializer.plainText().serialize(line);
            loreLines.add(l);
            lore.append(l).append('\n');
        }
        JsonObject meta = new JsonObject();
        meta.addProperty("title", name);
        meta.addProperty("item", stack.getType().getKey().toString());
        meta.addProperty("image", true);
        meta.addProperty("ref", image.id());
        meta.addProperty("refRev", rev);
        meta.addProperty("tape", true);
        meta.add("lore", loreLines);
        String tab = plugin.prefs().route(p.getUniqueId(), "artifacts");
        plugin.entries().writeRaw(p, tab, "artifact", lore.toString().strip(), meta);
        JsonObject notes = new JsonObject();
        notes.addProperty("box", true);
        notes.addProperty("npc", name);
        notes.addProperty("attachedTo", image.id());
        notes.addProperty("hint", "Your notes on " + name + "...");
        plugin.entries().writeRaw(p, tab, "npc-box", "", notes);
        plugin.achievements().countArtifact(p, name);
    }

    /**
     * Lines an NPC said after being photographed (the client hears them in chat). They become
     * placeholder quotes in that NPC's box until the player writes their own description.
     */
    public void dialogue(Player p, Messages.NpcDialogue d) {
        if (d == null || d.imageId() == null || d.lines() == null || d.lines().isEmpty()) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            List<LogRepository.ItemView> boxes = repo.attachedTo(LogRepository.Owner.player(uuid), d.imageId(), "npc-box");
            List<LogRepository.ItemView> changed = new java.util.ArrayList<>();
            for (LogRepository.ItemView box : boxes) {
                JsonObject m = com.google.gson.JsonParser.parseString(box.meta() == null ? "{}" : box.meta()).getAsJsonObject();
                JsonArray have = m.has("dialogue") && m.get("dialogue").isJsonArray() ? m.getAsJsonArray("dialogue") : new JsonArray();
                for (String line : d.lines()) {
                    String clean = line.replace('§', ' ').strip();
                    if (!clean.isEmpty() && clean.length() <= 200 && have.size() < 6 && !contains(have, clean)) {
                        have.add(clean);
                    }
                }
                repo.setMetaFlag(box.id(), "dialogue", have);
                repo.get(box.id()).ifPresent(changed::add);
            }
            return changed;
        }).whenComplete((changed, err) -> {
            if (err == null) {
                Bukkit.getScheduler().runTask(plugin, () -> changed.forEach(v ->
                        plugin.channel().pushEntry(p, com.pintland.log.server.entry.EntryService.Dto.entry(v))));
            }
        });
    }

    private static boolean contains(JsonArray a, String s) {
        for (JsonElement e : a) {
            if (s.equals(e.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean near(Player p, Entity e) {
        return e != null && e.getWorld().equals(p.getWorld()) && e.getLocation().distanceSquared(p.getLocation()) <= NEAR * NEAR;
    }

    private static boolean verifiedEntity(Player p, String uuid, String key) {
        Entity e = entity(uuid);
        return near(p, e) && e.getType().getKey().getKey().equals(key) && !e.hasMetadata("NPC");
    }

    private static String verifiedNpc(Player p, String uuid) {
        Entity e = entity(uuid);
        if (!near(p, e) || !e.hasMetadata("NPC")) {
            return null;
        }
        String name = PlainTextComponentSerializer.plainText().serialize(e.name()).strip();
        return name.isEmpty() ? null : name;
    }

    private static Entity entity(String uuid) {
        try {
            return uuid == null ? null : Bukkit.getEntity(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String shortId(String id) {
        String s = id.toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) {
            s = s.substring(10);
        }
        return ID.matcher(s).matches() ? s : null;
    }

    static String timeOfDay(long t) {
        long h = (t / 1000 + 6) % 24;
        if (h < 5) {
            return "the dead of night";
        }
        if (h < 8) {
            return "dawn";
        }
        if (h < 12) {
            return "morning";
        }
        if (h < 17) {
            return "afternoon";
        }
        if (h < 20) {
            return "dusk";
        }
        return "night";
    }

    private static String pretty(String key) {
        return SpecimenNames.pretty(key);
    }

    private static String str(JsonObject o, String k, String def) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }
}
