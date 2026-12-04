package com.pintland.molehunt.world;

import com.pintland.molehunt.config.Settings;
import org.bukkit.Material;

import java.util.Locale;

/** The game's two editable recipes. */
public enum RecipeKind {
    BLAZE_ROD("blazerod", "blazeRodRecipe", "Blaze Rod", Material.BLAZE_ROD, Settings.Recipe.BLAZE_ROD),
    ENDER_PEARL("enderpearl", "enderPearlRecipe", "Ender Pearl", Material.ENDER_PEARL, Settings.Recipe.ENDER_PEARL);

    /** Name used in /mh recipe. */
    public final String id;
    /** Section in config.yml. */
    public final String configPath;
    public final String displayName;
    public final Material result;
    public final Settings.Recipe defaults;

    RecipeKind(String id, String configPath, String displayName, Material result, Settings.Recipe defaults) {
        this.id = id;
        this.configPath = configPath;
        this.displayName = displayName;
        this.result = result;
        this.defaults = defaults;
    }

    public Settings.Recipe from(Settings s) {
        return this == BLAZE_ROD ? s.blazeRod() : s.enderPearl();
    }

    public static RecipeKind byId(String id) {
        String want = id.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        for (RecipeKind k : values()) {
            if (k.id.equals(want)) return k;
        }
        return null;
    }
}
