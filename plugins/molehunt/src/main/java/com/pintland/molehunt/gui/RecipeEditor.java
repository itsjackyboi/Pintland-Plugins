package com.pintland.molehunt.gui;

import com.pintland.molehunt.MoleHuntPlugin;
import com.pintland.molehunt.config.Settings;
import com.pintland.molehunt.game.GameManager;
import com.pintland.molehunt.world.RecipeKind;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A crafting-table screen for changing the blaze rod / ender pearl recipe.
 * <p>
 * Everything in the grid is a <b>copy</b>: placing an item never takes it from the player and nothing can be
 * taken back out, so the editor can't duplicate or lose items. Slot 0 is the result, slots 1-9 the grid.
 * Closing the screen saves the recipe to config.yml.
 */
public final class RecipeEditor implements Listener {

    private static final int RESULT = 0;
    private static final int GRID_SIZE = 9;
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private final MoleHuntPlugin plugin;
    private final GameManager games;

    public RecipeEditor(MoleHuntPlugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
    }

    /** One open editor. Being the inventory's holder is how events recognise our screen. */
    private static final class Session implements InventoryHolder {
        final RecipeKind kind;
        final Settings.Recipe before;
        boolean shapeless;
        int amount;
        Inventory inv;

        Session(RecipeKind kind, Settings.Recipe before) {
            this.kind = kind;
            this.before = before;
            this.shapeless = before.shapeless();
            this.amount = before.amount();
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    public void open(Player p, RecipeKind kind) {
        Settings.Recipe current = kind.from(plugin.settings());
        Session s = new Session(kind, current);
        s.inv = Bukkit.createInventory(s, InventoryType.WORKBENCH, Component.text("Recipe: " + kind.displayName));
        for (int row = 0; row < current.shape().size(); row++) {
            String line = current.shape().get(row);
            for (int col = 0; col < line.length(); col++) {
                char ch = line.charAt(col);
                if (ch != ' ') s.inv.setItem(1 + row * 3 + col, new ItemStack(current.key().get(ch)));
            }
        }
        showResult(s);
        p.openInventory(s.inv);
        tell(p, "Editing the " + kind.displayName + " recipe. Click a grid slot while holding an item to put a copy "
                + "there (you keep yours), or with an empty hand to clear it. Shift-click an item in your inventory "
                + "to add it. Result slot: left-click +1, right-click -1, shift-click switches shaped/shapeless. "
                + "Close the screen to save.", NamedTextColor.GRAY);
    }

    // ------------------------------------------------------------------ clicks

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Session s)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        int topSize = e.getView().getTopInventory().getSize();

        if (raw < 0 || raw >= topSize) {
            // The player's own inventory works as normal, except moves that would push items into the grid.
            if (e.isShiftClick() && raw >= 0) {
                e.setCancelled(true);
                ItemStack item = e.getCurrentItem();
                if (item != null && !item.isEmpty()) later(() -> addToFirstEmpty(s, item.getType()));
            } else if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                e.setCancelled(true);
            }
            return;
        }

        e.setCancelled(true);
        if (raw == RESULT) {
            if (e.isShiftClick()) s.shapeless = !s.shapeless;
            else if (e.isLeftClick()) s.amount = Math.min(64, s.amount + 1);
            else if (e.isRightClick()) s.amount = Math.max(1, s.amount - 1);
            later(() -> showResult(s));
            return;
        }
        ItemStack with = switch (e.getClick()) {
            case NUMBER_KEY -> p.getInventory().getItem(e.getHotbarButton());
            case DROP, CONTROL_DROP -> null;
            default -> e.getCursor();
        };
        Material type = with == null || with.isEmpty() ? null : with.getType();
        later(() -> s.inv.setItem(raw, type == null ? null : new ItemStack(type)));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Session s)) return;
        int topSize = e.getView().getTopInventory().getSize();
        List<Integer> grid = e.getRawSlots().stream().filter(r -> r > RESULT && r < topSize).toList();
        if (grid.isEmpty() && e.getRawSlots().stream().noneMatch(r -> r < topSize)) return; // only own inventory
        e.setCancelled(true);
        Material type = e.getOldCursor().getType();
        later(() -> grid.forEach(r -> s.inv.setItem(r, new ItemStack(type))));
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Session s)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        Material[] grid = new Material[GRID_SIZE];
        for (int i = 0; i < GRID_SIZE; i++) {
            ItemStack item = s.inv.getItem(i + 1);
            grid[i] = item == null || item.isEmpty() ? null : item.getType();
        }
        Settings.Recipe edited = fromGrid(grid, s.shapeless, s.amount);
        if (edited == null) {
            tell(p, "The grid was empty, so the " + s.kind.displayName + " recipe wasn't changed.", NamedTextColor.RED);
            return;
        }
        if (same(edited, s.before)) {
            tell(p, "No changes to the " + s.kind.displayName + " recipe.", NamedTextColor.GRAY);
            return;
        }
        save(p, s.kind, edited);
    }

    /** Writes the recipe to config.yml and, if a game is running, swaps it in right away. */
    public void save(Player p, RecipeKind kind, Settings.Recipe recipe) {
        plugin.saveRecipe(kind, recipe);
        boolean live = games.game() != null;
        if (live) games.recipes().register(plugin.settings());
        tell(p, kind.displayName + " recipe saved: " + describe(kind, recipe)
                + (live ? " It works in the running game now." : " It's used from the next game."), NamedTextColor.GREEN);
    }

    // ------------------------------------------------------------------ helpers

    private void later(Runnable r) {
        // Changing the screen inside a click event can be undone by the client resync, so wait a tick.
        Bukkit.getScheduler().runTask(plugin, r);
    }

    private static void addToFirstEmpty(Session s, Material type) {
        for (int i = 1; i <= GRID_SIZE; i++) {
            ItemStack at = s.inv.getItem(i);
            if (at == null || at.isEmpty()) {
                s.inv.setItem(i, new ItemStack(type));
                return;
            }
        }
    }

    private static void showResult(Session s) {
        ItemStack result = new ItemStack(s.kind.result, s.amount);
        ItemMeta meta = result.getItemMeta();
        meta.displayName(plain(s.kind.displayName + " x" + s.amount, NamedTextColor.GOLD));
        meta.lore(List.of(
                plain(s.shapeless ? "Shapeless: items can go anywhere" : "Shaped: players must copy this layout",
                        NamedTextColor.AQUA),
                plain("Left-click: +1   Right-click: -1", NamedTextColor.GRAY),
                plain("Shift-click: switch shaped/shapeless", NamedTextColor.GRAY),
                plain("Close the screen to save", NamedTextColor.YELLOW)));
        result.setItemMeta(meta);
        s.inv.setItem(RESULT, result);
    }

    /**
     * Turns the 3x3 grid into a recipe, trimmed to the used rows and columns so a shaped recipe works
     * anywhere in a crafting table. Each item gets a letter (its first letter if free). Null if empty.
     */
    static Settings.Recipe fromGrid(Material[] grid, boolean shapeless, int amount) {
        int minRow = 3, maxRow = -1, minCol = 3, maxCol = -1;
        for (int i = 0; i < GRID_SIZE; i++) {
            if (grid[i] == null) continue;
            minRow = Math.min(minRow, i / 3);
            maxRow = Math.max(maxRow, i / 3);
            minCol = Math.min(minCol, i % 3);
            maxCol = Math.max(maxCol, i % 3);
        }
        if (maxRow < 0) return null;
        Map<Material, Character> letters = new LinkedHashMap<>();
        List<String> shape = new ArrayList<>();
        for (int row = minRow; row <= maxRow; row++) {
            StringBuilder line = new StringBuilder();
            for (int col = minCol; col <= maxCol; col++) {
                Material m = grid[row * 3 + col];
                if (m == null) {
                    line.append(' ');
                    continue;
                }
                Character ch = letters.get(m);
                if (ch == null) {
                    ch = pickLetter(m, letters);
                    letters.put(m, ch);
                }
                line.append(ch);
            }
            shape.add(line.toString());
        }
        Map<Character, Material> key = new HashMap<>();
        letters.forEach((m, ch) -> key.put(ch, m));
        return new Settings.Recipe(shapeless, List.copyOf(shape), Map.copyOf(key), amount);
    }

    private static char pickLetter(Material m, Map<Material, Character> used) {
        char first = m.name().charAt(0);
        if (!used.containsValue(first)) return first;
        for (char c : LETTERS.toCharArray()) {
            if (!used.containsValue(c)) return c;
        }
        throw new IllegalStateException("more than 26 different items"); // a 3x3 grid holds at most 9
    }

    /** True if both recipes ask players for the same thing (letters may differ). */
    static boolean same(Settings.Recipe a, Settings.Recipe b) {
        if (a.shapeless() != b.shapeless() || a.amount() != b.amount()) return false;
        if (a.shapeless()) {
            return a.items().stream().sorted().toList().equals(b.items().stream().sorted().toList());
        }
        return layout(a).equals(layout(b));
    }

    private static List<List<Material>> layout(Settings.Recipe r) {
        return r.shape().stream()
                .map(row -> row.chars().mapToObj(ch -> ch == ' ' ? null : r.key().get((char) ch)).toList())
                .toList();
    }

    /** "shapeless, 1 Gold Ingot + 1 Coal -> 1 Ender Pearl" or a row-by-row layout for shaped recipes. */
    public static String describe(RecipeKind kind, Settings.Recipe r) {
        String body;
        if (r.shapeless()) {
            Map<Material, Long> counts = r.items().stream()
                    .collect(Collectors.groupingBy(m -> m, LinkedHashMap::new, Collectors.counting()));
            body = "shapeless, " + counts.entrySet().stream()
                    .map(en -> en.getValue() + " " + pretty(en.getKey())).collect(Collectors.joining(" + "));
        } else {
            body = "shaped, " + r.shape().stream()
                    .map(row -> row.chars().mapToObj(ch -> ch == ' ' ? "empty" : pretty(r.key().get((char) ch)))
                            .collect(Collectors.joining(", ")))
                    .collect(Collectors.joining(" / "));
        }
        return body + " -> " + r.amount() + " " + kind.displayName + ".";
    }

    private static String pretty(Material m) {
        String[] words = m.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder out = new StringBuilder();
        for (String w : words) {
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return out.toString();
    }

    private static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static void tell(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text("[MoleHunt] ", NamedTextColor.GOLD).append(Component.text(text, color)));
    }
}
