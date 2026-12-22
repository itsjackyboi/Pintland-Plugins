package com.pintland.firsttothree;

import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.kit.SimpleGame;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * The whole game: a sword fight where the first player with 3 kills wins. Note what isn't here: nothing about
 * protecting the town, saving inventories, borders or bystanders. The minigames hub does all of that.
 */
public final class FirstToThree extends SimpleGame {

    private static final int GOAL = 3;

    public FirstToThree(Plugin plugin) {
        super(plugin, "first_to_three", "First to Three", Material.IRON_SWORD,
                "A quick sword fight.", "The first player with 3 kills wins.");
        players(2, 0);                             // at least 2, no most
        places(GamePlace.TOWN, GamePlace.WILD);    // players vote on where
        area(60, 24);                              // 60 blocks wide, 24 will do in a small town
        respawnAfter(3);                           // back 3 seconds after dying
        timeLimit(10 * 60);                        // then the highest score wins
    }

    /** Each time a player enters play: at the start and after every respawn. */
    @Override
    protected void onSpawn(Player player) {
        tools.kit(player,
                new ItemStack(Material.STONE_SWORD),
                new ItemStack(Material.BOW),
                new ItemStack(Material.ARROW, 8),
                new ItemStack(Material.LEATHER_CHESTPLATE),
                new ItemStack(Material.COOKED_BEEF, 4));
    }

    @Override
    protected void onStart() {
        for (Player p : alive()) addScore(p, 0); // shows the sidebar right away
    }

    @Override
    protected void onKill(Player killer, Player victim) {
        addScore(killer, 1);
        if (score(killer) >= GOAL) win(killer);
    }
}
