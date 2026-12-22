package com.pintland.minigameshub.session;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A picture for the vote screen, made of the game's own textures: {@value #WIDTH} tiles wide, {@value #HEIGHT} high.
 * Every client can draw it, without a resource pack.
 * <pre>
 *   tiles:
 *     s: light_blue_concrete     # a block texture
 *     w: "water_still #3F76E4"   # with a colour over it
 *     1: face steve              # a face: steve, alex, ari, efe, kai, makena, noor, sunny or zuri
 *   rows:
 *     - "ssssssssssssss"         # one letter per tile, from the top down
 * </pre>
 */
record Picture(List<List<Component>> rows) {

    static final int WIDTH = 14;
    static final int HEIGHT = 8;
    /** Each tile is as wide as this many pixels of text. */
    static final int TILE = 8;

    /** @throws IllegalArgumentException with a reason an admin can use */
    static Picture read(YamlConfiguration file) {
        ConfigurationSection legend = file.getConfigurationSection("tiles");
        if (legend == null) throw new IllegalArgumentException("it has no tiles");
        Map<Character, Component> tiles = new HashMap<>();
        for (String letter : legend.getKeys(false)) {
            if (letter.length() != 1) throw new IllegalArgumentException("'" + letter + "' has to be one letter");
            tiles.put(letter.charAt(0), tile(legend.getString(letter, "")));
        }
        List<String> lines = file.getStringList("rows");
        if (lines.size() != HEIGHT) throw new IllegalArgumentException("it needs " + HEIGHT + " rows, not " + lines.size());
        List<List<Component>> rows = new ArrayList<>();
        for (int y = 0; y < HEIGHT; y++) {
            String line = lines.get(y);
            if (line.length() != WIDTH) {
                throw new IllegalArgumentException("row " + (y + 1) + " needs " + WIDTH + " letters, not " + line.length());
            }
            List<Component> row = new ArrayList<>();
            for (char letter : line.toCharArray()) {
                Component tile = tiles.get(letter);
                if (tile == null) throw new IllegalArgumentException("row " + (y + 1) + " uses '" + letter + "', which isn't in tiles");
                row.add(tile);
            }
            rows.add(List.copyOf(row));
        }
        return new Picture(List.copyOf(rows));
    }

    static Component tile(String text) {
        String[] words = text.trim().toLowerCase(Locale.ROOT).split("\\s+");
        if (words[0].equals("face")) {
            if (words.length != 2 || !words[1].matches("[a-z]+")) throw new IllegalArgumentException("'" + text + "' isn't a face");
            return Component.object(ObjectContents.playerHead().texture(Key.key("entity/player/wide/" + words[1])).hat(true).build());
        }
        if (!words[0].matches("[a-z0-9_]+")) throw new IllegalArgumentException("'" + text + "' isn't a block texture");
        Component tile = Component.object(ObjectContents.sprite(Key.key("block/" + words[0])));
        if (words.length == 1) return tile;
        TextColor colour = TextColor.fromHexString(words[1]);
        if (colour == null) throw new IllegalArgumentException("'" + words[1] + "' isn't a colour like #3F76E4");
        return tile.color(colour);
    }
}
