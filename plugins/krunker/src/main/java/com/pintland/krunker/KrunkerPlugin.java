package com.pintland.krunker;

import com.pintland.krunker.classes.ClassFile;
import com.pintland.krunker.classes.KitBuilder;
import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.krunker.combat.Fight;
import com.pintland.krunker.combat.FightHost;
import com.pintland.krunker.combat.PlayArea;
import com.pintland.krunker.combat.StyleRules;
import com.pintland.krunker.game.KrunkerMinigame;
import com.pintland.krunker.movement.DoubleJump;
import com.pintland.krunker.place.TownSpots;
import com.pintland.krunker.rules.ModeCatalog;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Style;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class KrunkerPlugin extends JavaPlugin {

    private Map<String, KrunkerClass> classes = Map.of();
    private Texts texts;
    private TownSpots spots;
    private KrunkerMinigame game;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "classes.yml").exists()) saveResource("classes.yml", false);
        spots = new TownSpots(new File(getDataFolder(), "spots.yml"));
        reload();
        game = new KrunkerMinigame(this);
        KrunkerCommand command = new KrunkerCommand(this);
        getCommand("krunker").setExecutor(command);
        getCommand("krunker").setTabCompleter(command);
        register();
        getLogger().info("Loaded " + classes.size() + " classes and " + enabledModes().size() + " modes.");
    }

    /** The hub reads the player numbers and the description once, when a game registers. */
    void register() {
        getServer().getServicesManager().unregister(Minigame.class, game);
        getServer().getServicesManager().register(Minigame.class, game, this, ServicePriority.Normal);
    }

    /** Reads all files again. A match that is running keeps what it started with. Returns the problems found in classes.yml. */
    public List<String> reload() {
        reloadConfig();
        texts = Texts.load(this);
        spots.reload();
        YamlConfiguration file = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "classes.yml"));
        ClassFile.Result result = new ClassFile(KitBuilder::itemExists, KitBuilder::enchantmentExists).read(file);
        classes = result.classes();
        for (String problem : result.problems()) getLogger().warning("classes.yml, " + problem + ". This class is left out.");
        return result.problems();
    }

    public Texts texts() {
        return texts;
    }

    public TownSpots spots() {
        return spots;
    }

    public KrunkerMinigame game() {
        return game;
    }

    public Map<String, KrunkerClass> classes() {
        return classes;
    }

    public StyleRules style(Style style) {
        return StyleRules.read(section("styles." + style.id()));
    }

    public Fight newFight(Style style, FightHost host, PlayArea area) {
        ConfigurationSection c = section("combat");
        Fight.Settings settings = new Fight.Settings(
                new DoubleJump.Settings(c.getDouble("double-jump.forward"), c.getDouble("double-jump.up")),
                (int) (c.getDouble("spawn-protection-seconds") * 20), (int) (c.getDouble("kill-credit-seconds") * 20));
        return new Fight(this, style, style(style), settings, host, area);
    }

    public List<ModeType> enabledModes() {
        List<ModeType> enabled = new ArrayList<>();
        for (ModeType type : ModeCatalog.ALL) {
            if (getConfig().getBoolean("modes." + type.id() + ".enabled", true)) enabled.add(type);
        }
        return enabled;
    }

    public ModeSettings settings(ModeType type) {
        ModeSettings d = type.defaults();
        String path = "modes." + type.id() + ".";
        ModeSettings result = ModeSettings.of(Math.max(0, getConfig().getInt(path + "seconds", d.seconds())),
                Math.max(0, getConfig().getInt(path + "target", d.target())));
        for (Map.Entry<String, Integer> e : d.extra().entrySet()) {
            result = result.with(e.getKey(), Math.max(1, getConfig().getInt(path + e.getKey(), e.getValue())));
        }
        return result;
    }

    private ConfigurationSection section(String path) {
        ConfigurationSection c = getConfig().getConfigurationSection(path);
        if (c == null) throw new IllegalStateException("config.yml has no '" + path + "' section");
        return c;
    }
}
