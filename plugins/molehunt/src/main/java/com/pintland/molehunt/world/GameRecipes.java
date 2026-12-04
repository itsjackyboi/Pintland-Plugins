package com.pintland.molehunt.world;

import com.pintland.molehunt.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.Plugin;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The game's extra recipes (blaze rods without the Nether, ender pearls without endermen).
 * They only exist on the server while a game is running, and only living roster players get a result.
 */
public final class GameRecipes {

    private final Map<RecipeKind, NamespacedKey> keys = new EnumMap<>(RecipeKind.class);

    public GameRecipes(Plugin plugin) {
        keys.put(RecipeKind.BLAZE_ROD, new NamespacedKey(plugin, "blaze_rod"));
        keys.put(RecipeKind.ENDER_PEARL, new NamespacedKey(plugin, "ender_pearl"));
    }

    public List<NamespacedKey> keys() {
        return List.copyOf(keys.values());
    }

    public boolean isOurs(NamespacedKey key) {
        return keys.containsValue(key);
    }

    public void register(Settings s) {
        unregister();
        for (RecipeKind kind : RecipeKind.values()) {
            Bukkit.addRecipe(build(keys.get(kind), kind, kind.from(s)), false);
        }
        Bukkit.updateRecipes(); // one resend to clients after both are added
    }

    private static Recipe build(NamespacedKey key, RecipeKind kind, Settings.Recipe r) {
        ItemStack result = new ItemStack(kind.result, r.amount());
        if (r.shapeless()) {
            ShapelessRecipe recipe = new ShapelessRecipe(key, result);
            r.items().forEach(recipe::addIngredient);
            return recipe;
        }
        ShapedRecipe recipe = new ShapedRecipe(key, result);
        recipe.shape(r.shape().toArray(String[]::new));
        r.key().forEach(recipe::setIngredient);
        return recipe;
    }

    public void unregister() {
        boolean removed = false;
        for (NamespacedKey key : keys.values()) {
            if (Bukkit.getRecipe(key) != null) removed |= Bukkit.removeRecipe(key, false);
        }
        if (removed) Bukkit.updateRecipes();
    }
}
