package com.pintland.horror.module;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.plugin.java.JavaPlugin;

/** Owns every module and starts the ones whose switch is on. */
public final class ModuleManager {

    private final JavaPlugin plugin;
    private final List<Module> modules = new ArrayList<>();
    private final List<Module> running = new ArrayList<>();

    public ModuleManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void register(Module module) {
        modules.add(module);
    }

    public boolean isEnabled(String key) {
        return plugin.getConfig().getBoolean("modules." + key, false);
    }

    public boolean isRunning(String key) {
        return running.stream().anyMatch(m -> m.key().equals(key));
    }

    public void startAll() {
        for (Module module : modules) {
            if (isEnabled(module.key()) && !running.contains(module)) {
                try {
                    module.start();
                    running.add(module);
                } catch (RuntimeException e) {
                    plugin.getLogger().severe("Module " + module.key() + " failed to start: " + e);
                }
            }
        }
    }

    /** Starts or stops one module so it matches its switch, for changes made while effects are on. */
    public void sync(String key) {
        for (Module module : modules) {
            if (!module.key().equals(key)) {
                continue;
            }
            boolean want = isEnabled(key);
            try {
                if (want && !running.contains(module)) {
                    module.start();
                    running.add(module);
                } else if (!want && running.contains(module)) {
                    module.stop();
                    running.remove(module);
                }
            } catch (RuntimeException e) {
                plugin.getLogger().severe("Module " + key + " failed to switch: " + e);
            }
        }
    }

    /** Stops in reverse start order so later modules can rely on earlier ones while stopping. */
    public void stopAll() {
        for (int i = running.size() - 1; i >= 0; i--) {
            Module module = running.get(i);
            try {
                module.stop();
            } catch (RuntimeException e) {
                plugin.getLogger().severe("Module " + module.key() + " failed to stop: " + e);
            }
        }
        running.clear();
    }
}
