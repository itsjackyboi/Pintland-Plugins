package com.pintland.horror.roster;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;

/** Trigger spots for ambush scares, marked with /horror addtrap and saved to traps.yml. */
public final class Traps {

    private final File file;
    private final Logger log;
    private final Set<String> keys = new LinkedHashSet<>();

    public Traps(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "traps.yml");
        this.log = log;
    }

    /** "world:x:y:z" for a block. */
    public static String key(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    public void load() {
        keys.clear();
        if (file.exists()) {
            keys.addAll(YamlConfiguration.loadConfiguration(file).getStringList("traps"));
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("traps", new ArrayList<>(keys));
        try {
            yaml.save(file);
        } catch (IOException e) {
            log.severe("Could not save traps.yml: " + e.getMessage());
        }
    }

    /** Returns false if the block was already a trap. */
    public boolean add(Block b) {
        boolean added = keys.add(key(b));
        if (added) {
            save();
        }
        return added;
    }

    public void clear() {
        keys.clear();
        save();
    }

    public List<String> all() {
        return Collections.unmodifiableList(new ArrayList<>(keys));
    }
}
