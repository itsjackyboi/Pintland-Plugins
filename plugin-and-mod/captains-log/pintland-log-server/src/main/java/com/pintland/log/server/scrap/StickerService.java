package com.pintland.log.server.scrap;

import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.server.PintlandLogPlugin;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Collectible Pintland stickers (stickers.yml): found in loot chests and fishing treasure, or
 * awarded by GMs. Right-click one to add it to your collection, where it can be placed on any
 * page; "peel off" turns a collected sticker back into an item to trade.
 */
public final class StickerService implements Listener {

    /** asset: the catalog picture (textures/scrap/<asset>.png). */
    public record Sticker(String id, String name, String tier, String asset) {

        public String texture() {
            return "pintland_log:scrap/" + (asset == null || asset.isBlank() ? id : asset.toLowerCase(java.util.Locale.ROOT));
        }
    }

    private final PintlandLogPlugin plugin;
    private final NamespacedKey key;
    private final Random random = new Random();
    private Map<String, Sticker> catalog = new LinkedHashMap<>();
    private Map<String, Map<String, Double>> odds = new LinkedHashMap<>();

    public StickerService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "sticker");
        load();
    }

    /** How many different collectible stickers exist (Sticker Collector). */
    public int catalogSize() {
        return catalog.size();
    }

    @SuppressWarnings("unchecked")
    public void load() {
        Map<String, Sticker> cat = new LinkedHashMap<>();
        Map<String, Map<String, Double>> od = new LinkedHashMap<>();
        try {
            File f = new File(plugin.getDataFolder(), "stickers.yml");
            if (!f.exists()) {
                plugin.saveResource("stickers.yml", false);
            }
            Object y = new org.yaml.snakeyaml.Yaml().load(Files.readString(f.toPath()));
            if (y instanceof Map<?, ?> m) {
                if (m.get("stickers") instanceof Map<?, ?> s) {
                    s.forEach((k, v) -> {
                        if (v instanceof Map<?, ?> sm) {
                            Map<String, Object> mm = (Map<String, Object>) sm;
                            cat.put(String.valueOf(k), new Sticker(String.valueOf(k), String.valueOf(mm.getOrDefault("name", k)),
                                    String.valueOf(mm.getOrDefault("tier", "common")), mm.get("asset") == null ? null : String.valueOf(mm.get("asset"))));
                        }
                    });
                }
                if (m.get("odds") instanceof Map<?, ?> o) {
                    o.forEach((where, tiers) -> {
                        Map<String, Double> t = new LinkedHashMap<>();
                        if (tiers instanceof Map<?, ?> tm) {
                            tm.forEach((tier, chance) -> t.put(String.valueOf(tier), ((Number) chance).doubleValue()));
                        }
                        od.put(String.valueOf(where), t);
                    });
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read stickers.yml: " + e.getMessage());
        }
        catalog = cat;
        odds = od;
    }

    public Map<String, Sticker> catalog() {
        return catalog;
    }

    public ItemStack item(Sticker s) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        NamedTextColor c = switch (s.tier()) {
            case "rare" -> NamedTextColor.GOLD;
            case "uncommon" -> NamedTextColor.AQUA;
            default -> NamedTextColor.WHITE;
        };
        m.displayName(Component.text("Sticker: " + s.name(), c));
        m.lore(List.of(Component.text(Character.toUpperCase(s.tier().charAt(0)) + s.tier().substring(1) + " Pintland sticker", NamedTextColor.GRAY),
                Component.text("Right-click to add it to your Captain's Log.", NamedTextColor.DARK_GRAY)));
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, s.id());
        it.setItemMeta(m);
        return it;
    }

    /** One random sticker for a place ("chest" or "fishing"), or null if luck says no. */
    private Sticker roll(String where) {
        Map<String, Double> o = odds.getOrDefault(where, Map.of());
        for (String tier : new String[] {"rare", "uncommon", "common"}) {
            if (random.nextDouble() < o.getOrDefault(tier, 0.0)) {
                List<Sticker> pool = catalog.values().stream().filter(s -> s.tier().equals(tier)).toList();
                if (!pool.isEmpty()) {
                    return pool.get(random.nextInt(pool.size()));
                }
            }
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onLoot(LootGenerateEvent e) {
        if (e.getInventoryHolder() == null) {
            return;
        }
        Sticker s = roll("chest");
        if (s != null) {
            e.getLoot().add(item(s));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH && e.getCaught() instanceof Item caught) {
            Sticker s = roll("fishing");
            if (s != null) {
                caught.setItemStack(item(s));
            }
        }
    }

    /** Right-click a sticker item to add it to your collection. */
    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getItem() == null) {
            return;
        }
        ItemMeta m = e.getItem().getItemMeta();
        String id = m == null ? null : m.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null || !catalog.containsKey(id)) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        e.getItem().setAmount(e.getItem().getAmount() - 1);
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            plugin.extras().addSticker(uuid, id, 1);
            return null;
        }).whenComplete((x, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            plugin.shares().notice(p, "Added " + the(catalog.get(id).name()) + " sticker to your collection.");
            send(p);
        }));
    }

    public void handle(Player p, Messages.StickerState s) {
        if (s == null) {
            return;
        }
        if ("peel".equals(s.action()) && s.sticker() != null && catalog.containsKey(s.sticker())) {
            String uuid = p.getUniqueId().toString();
            plugin.database().submit(() -> {
                if (plugin.extras().stickers(uuid).getOrDefault(s.sticker(), 0) <= 0) {
                    return false;
                }
                plugin.extras().addSticker(uuid, s.sticker(), -1);
                return true;
            }).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (Boolean.TRUE.equals(ok)) {
                    p.getInventory().addItem(item(catalog.get(s.sticker()))).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
                    plugin.shares().notice(p, "Peeled off " + the(catalog.get(s.sticker()).name()) + " sticker. It's in your pack.");
                }
                send(p);
            }));
            return;
        }
        send(p);
    }

    public void send(Player p) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> plugin.extras().stickers(uuid)).whenComplete((owned, err) -> {
            if (err != null) {
                return;
            }
            List<Messages.StickerOwned> list = new ArrayList<>();
            owned.forEach((id, n) -> {
                Sticker s = catalog.get(id);
                if (s != null) {
                    list.add(new Messages.StickerOwned(id, s.name(), s.tier(), s.texture(), n));
                }
            });
            Bukkit.getScheduler().runTask(plugin, () -> plugin.channel().send(p, Envelope.json(Protocol.STICKERS, new Messages.StickerState(list, null, null))));
        });
    }

    /** /log sticker give <player> <id>. */
    public String give(Player target, String id) {
        Sticker s = catalog.get(id);
        if (s == null) {
            return "No sticker called " + id + ". Stickers: " + String.join(", ", catalog.keySet());
        }
        target.getInventory().addItem(item(s)).values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        return "Gave " + target.getName() + " " + the(s.name()) + " sticker.";
    }

    /** "the Anchor", but "The Kraken" stays as it is. */
    private static String the(String name) {
        return name.regionMatches(true, 0, "the ", 0, 4) ? name : "the " + name;
    }
}
