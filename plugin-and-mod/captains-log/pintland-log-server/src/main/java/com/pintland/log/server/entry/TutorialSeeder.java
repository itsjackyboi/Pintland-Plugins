package com.pintland.log.server.entry;

import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.yaml.snakeyaml.Yaml;

/**
 * Writes the "How to use your book" chapter (tutorial.yml) into a player's Journal, once: the
 * first time they join with the mod, and again only if an admin raises the file's version. The
 * pages are ordinary pages, so a player can edit or bin them like anything else they own.
 */
public final class TutorialSeeder {

    private final PintlandLogPlugin plugin;
    private int version;
    private String tab = "journal";
    private String chapter;
    private List<String> pages = List.of();

    public TutorialSeeder(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    @SuppressWarnings("unchecked")
    public void load(Path file) {
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Object y = new Yaml().load(r);
            Map<String, Object> m = y instanceof Map<?, ?> mm ? (Map<String, Object>) mm : Map.of();
            version = m.get("version") instanceof Number n ? n.intValue() : 1;
            tab = String.valueOf(m.getOrDefault("tab", "journal"));
            chapter = m.get("chapter") == null ? null : String.valueOf(m.get("chapter"));
            List<String> ps = new ArrayList<>();
            if (m.get("pages") instanceof List<?> l) {
                for (Object o : l) {
                    if (o != null && !String.valueOf(o).isBlank()) {
                        ps.add(String.valueOf(o).strip());
                    }
                }
            }
            pages = List.copyOf(ps);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not read tutorial.yml; no how-to chapter will be written", e);
            pages = List.of();
        }
    }

    /** Give this player the chapter if they have not had this version of it yet. */
    public void ensure(Player player) {
        if (pages.isEmpty()) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        var stamp = plugin.dates().now();
        var loc = player.getLocation();
        String world = loc.getWorld() == null ? null : loc.getWorld().getName();
        long now = System.currentTimeMillis();
        String key = "v" + version;
        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            if (!repo.markSeen(uuid, "tutorial", key, now)) {
                return List.<LogRepository.ItemView>of();
            }
            LogRepository.Owner owner = LogRepository.Owner.player(uuid);
            List<LogRepository.ItemView> made = new ArrayList<>();
            long t = now;
            List<String[]> items = new ArrayList<>();
            if (chapter != null && !chapter.isBlank()) {
                items.add(new String[] {"chapter", chapter});
            }
            for (String p : pages) {
                items.add(new String[] {"journal-page", p});
            }
            for (String[] it : items) {
                String id = UUID.randomUUID().toString();
                // one millisecond apart, so the pages keep their order
                var item = new LogRepository.NewItem(id, owner, tab, it[0], t++, stamp.absoluteDay(), stamp.text(), world,
                        null, null, null, null, "{\"tutorial\":true}");
                repo.create(item, it[1], LogRepository.FORMAT_TEXT, "server", "tutorial-" + key + "-" + id);
                repo.get(id).ifPresent(made::add);
            }
            return made;
        }).whenComplete((made, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not write the how-to chapter for " + player.getName(), err);
                return;
            }
            if (player.isOnline()) {
                for (var v : made) {
                    plugin.channel().pushEntry(player, EntryService.Dto.entry(v));
                }
            }
        }));
    }
}
