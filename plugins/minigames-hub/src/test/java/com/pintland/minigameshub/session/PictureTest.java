package com.pintland.minigameshub.session;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PictureTest {

    private static final String ROW = "  - \"ssssssssssssss\"\n";

    private static Picture read(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return Picture.read(y);
    }

    private static String why(String text) {
        return assertThrows(IllegalArgumentException.class, () -> read(text)).getMessage();
    }

    @Test
    void ourOwnPicturesCanBeRead() throws Exception {
        for (String name : new String[]{"game", "town1", "town2", "town3", "wild"}) {
            YamlConfiguration y = new YamlConfiguration();
            y.load(new InputStreamReader(getClass().getResourceAsStream("/pictures/" + name + ".yml"), StandardCharsets.UTF_8));
            Picture p = Picture.read(y);
            assertEquals(Picture.HEIGHT, p.rows().size());
            assertTrue(p.rows().stream().allMatch(r -> r.size() == Picture.WIDTH));
        }
    }

    @Test
    void mistakesAreExplained() {
        assertEquals("it has no tiles", why("rows:\n" + ROW));
        assertEquals("it needs 8 rows, not 1", why("tiles:\n  s: stone\nrows:\n" + ROW));
        assertEquals("row 8 needs 14 letters, not 2", why("tiles:\n  s: stone\nrows:\n" + ROW.repeat(7) + "  - ss\n"));
        assertEquals("row 1 uses 's', which isn't in tiles", why("tiles:\n  t: stone\nrows:\n" + ROW.repeat(8)));
        assertEquals("'red' isn't a colour like #3F76E4", why("tiles:\n  s: water_still red\nrows:\n" + ROW.repeat(8)));
        assertEquals("'../x' isn't a block texture", why("tiles:\n  s: ../x\nrows:\n" + ROW.repeat(8)));
    }
}
