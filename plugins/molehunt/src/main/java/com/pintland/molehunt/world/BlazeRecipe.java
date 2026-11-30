package com.pintland.molehunt.world;

import com.pintland.molehunt.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.Plugin;

/** The blaze rod recipe (no Nether, no blazes). It only exists on the server while a game is running. */
public final class BlazeRecipe {

    private final NamespacedKey key;

    public BlazeRecipe(Plugin plugin) {
        this.key = new NamespacedKey(plugin, "blaze_rod");
    }

    public NamespacedKey key() {
        return key;
    }

    public void register(Settings s) {
        unregister();
        Settings.Recipe r = s.blazeRod();
        ShapedRecipe recipe = new ShapedRecipe(key, new ItemStack(Material.BLAZE_ROD, r.amount()));
        recipe.shape(r.shape().toArray(String[]::new));
        r.key().forEach(recipe::setIngredient);
        Bukkit.addRecipe(recipe, true);
    }

    public void unregister() {
        if (Bukkit.getRecipe(key) != null) {
            Bukkit.removeRecipe(key, true);
        }
    }
}
