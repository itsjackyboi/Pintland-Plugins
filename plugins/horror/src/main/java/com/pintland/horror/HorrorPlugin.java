package com.pintland.horror;

import com.pintland.horror.command.HorrorCommand;
import com.pintland.horror.command.TestCommand;
import com.pintland.horror.config.Messages;
import com.pintland.horror.effects.Figures;
import com.pintland.horror.killer.KillerSpeed;
import com.pintland.horror.effects.ScreenImages;
import com.pintland.horror.effects.SanityRules;
import com.pintland.horror.module.AmbushModule;
import com.pintland.horror.module.CatchModule;
import com.pintland.horror.module.EndModule;
import com.pintland.horror.module.IdentityModule;
import com.pintland.horror.module.IllusionModule;
import com.pintland.horror.module.KillerModule;
import com.pintland.horror.module.LossModule;
import com.pintland.horror.module.ModuleManager;
import com.pintland.horror.module.NoRegenModule;
import com.pintland.horror.module.ProximityChatModule;
import com.pintland.horror.module.ProximityModule;
import com.pintland.horror.module.SanityModule;
import com.pintland.horror.module.SignatureModule;
import com.pintland.horror.module.StaminaModule;
import com.pintland.horror.module.VoiceModule;
import com.pintland.horror.roster.ProfileResolver;
import com.pintland.horror.pack.PackService;
import com.pintland.horror.roster.Roster;
import com.pintland.horror.roster.Traps;
import com.pintland.horror.session.HorrorSession;
import com.pintland.horror.session.ThreatTracker;
import com.pintland.horror.test.ScareLab;
import com.pintland.horror.util.Sounds;
import org.bukkit.plugin.java.JavaPlugin;

public final class HorrorPlugin extends JavaPlugin {

    private Messages messages;
    private Roster roster;
    private ProfileResolver profiles;
    private ModuleManager modules;
    private HorrorSession session;
    private ThreatTracker threats;
    private Sounds sounds;
    private CatchModule catchModule;
    private KillerModule killerModule;
    private EndModule endModule;
    private SanityRules sanityRules;
    private Figures figures;
    private KillerSpeed killerSpeed;
    private ScreenImages screen;
    private Traps traps;
    private AmbushModule ambushModule;
    private LossModule lossModule;
    private PackService packs;
    private IllusionModule illusionModule;
    private SignatureModule signatureModule;
    private ScareLab lab;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        messages = new Messages(this);
        roster = new Roster(getDataFolder(), getLogger());
        profiles = new ProfileResolver(this);
        modules = new ModuleManager(this);
        session = new HorrorSession(this);
        threats = new ThreatTracker(this);
        sounds = new Sounds(this);
        figures = new Figures(this);
        killerSpeed = new KillerSpeed(this);
        screen = new ScreenImages(this);
        traps = new Traps(getDataFolder(), getLogger());
        packs = new PackService(this);

        modules.register(new ProximityModule(this, sounds));
        modules.register(signatureModule = new SignatureModule(this, sounds));
        modules.register(killerModule = new KillerModule(this));
        modules.register(catchModule = new CatchModule(this, sounds, screen));
        modules.register(new NoRegenModule(this));
        modules.register(endModule = new EndModule(this));
        modules.register(new SanityModule(this));
        modules.register(illusionModule = new IllusionModule(this, sounds, figures));
        modules.register(ambushModule = new AmbushModule(this, sounds, figures, screen));
        modules.register(lossModule = new LossModule(this, sounds));
        modules.register(new StaminaModule(this));
        modules.register(new IdentityModule(this));
        modules.register(new ProximityChatModule(this));
        VoiceModule voice = new VoiceModule(this);
        voice.hook();
        modules.register(voice);

        getServer().getPluginManager().registerEvents(session, this);
        getServer().getPluginManager().registerEvents(figures, this);
        getServer().getPluginManager().registerEvents(killerSpeed, this);
        getServer().getPluginManager().registerEvents(packs, this);
        new HorrorCommand(this).register();
        lab = new ScareLab(this);
        new TestCommand(this, lab).register();
        reload();
        roster.load();
        traps.load();
    }

    @Override
    public void onDisable() {
        if (session != null) {
            session.stop();
        }
        if (figures != null) {
            figures.removeAll();
        }
        if (packs != null) {
            packs.stop();
        }
        if (lab != null) {
            lab.stopAll();
        }
    }

    /** Re-reads config.yml and messages.yml. Main thread only. */
    /**
     * The pack's namespace used to be "horror". Saved configs keep their old values, so point any
     * that still use it at the new namespace; otherwise sounds, images and the skin would break.
     */
    private void migratePackNames() {
        org.bukkit.configuration.ConfigurationSection sounds = getConfig().getConfigurationSection("sounds");
        if (sounds != null) {
            for (String key : sounds.getKeys(false)) {
                migratePackName("sounds." + key);
            }
        }
        migratePackName("illusions.figure.skin-texture");
        migratePackName("screen-images.font");
    }

    /**
     * Configs from before config-version hold the old figure distances, which only suited open
     * ground. Values someone changed themselves are left alone.
     */
    private void migrateFigureDistances() {
        if (getConfig().getDouble("illusions.figure.min-distance") == 15) {
            getConfig().set("illusions.figure.min-distance", 6);
        }
        if (getConfig().getDouble("illusions.figure.vanish-distance") == 12) {
            getConfig().set("illusions.figure.vanish-distance", 4);
        }
    }

    private void migratePackName(String path) {
        String value = getConfig().getString(path);
        if (value != null && value.startsWith("horror:")) {
            getConfig().set(path, "tipsyvibes:" + value.substring("horror:".length()));
        }
    }

    public void reload() {
        reloadConfig();
        // Write any keys added in a newer version into the server's config.yml (comments are kept),
        // so every value the plugin reads is visible and editable there.
        boolean oldConfig = !getConfig().contains("config-version", true);
        getConfig().options().copyDefaults(true);
        migratePackNames();
        if (oldConfig) {
            migrateFigureDistances();
        }
        saveConfig();
        messages.load();
        sanityRules = new SanityRules(SanityRules.Tuning.from(getConfig().getConfigurationSection("sanity")));
        if (packs != null) {
            packs.reload();
        }
        if (threats != null) {
            threats.reload();
            session.reload();
        }
    }

    public Messages messages() {
        return messages;
    }

    public Roster roster() {
        return roster;
    }

    public ProfileResolver profiles() {
        return profiles;
    }

    public ModuleManager modules() {
        return modules;
    }

    public HorrorSession session() {
        return session;
    }

    public ThreatTracker threats() {
        return threats;
    }

    public Sounds sounds() {
        return sounds;
    }

    public KillerModule killerModule() {
        return killerModule;
    }

    public CatchModule catchModule() {
        return catchModule;
    }

    public EndModule endModule() {
        return endModule;
    }

    public SanityRules sanityRules() {
        return sanityRules;
    }

    public KillerSpeed killerSpeed() {
        return killerSpeed;
    }

    public Figures figures() {
        return figures;
    }

    public Traps traps() {
        return traps;
    }

    public AmbushModule ambushModule() {
        return ambushModule;
    }

    public LossModule lossModule() {
        return lossModule;
    }

    public PackService packs() {
        return packs;
    }

    public IllusionModule illusionModule() {
        return illusionModule;
    }

    public SignatureModule signatureModule() {
        return signatureModule;
    }

    public ScreenImages screen() {
        return screen;
    }
}
