package com.pintland.econ.guard;

import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Works out which plugin is calling the Vault guard, by walking the call stack and
 * matching each frame's class loader to a plugin's. Used for ledger entries such as
 * "paid Steve via Dice", so a GM can see exactly where money went.
 */
public final class CallerResolver implements Supplier<String> {

    private volatile Map<ClassLoader, String> loaders = Map.of();
    private final ClassLoader own;
    private final ClassLoader vault;

    public CallerResolver(ClassLoader own, ClassLoader vault) {
        this.own = own;
        this.vault = vault;
    }

    /** Call after every plugin has loaded (and on reload). */
    public void refresh(Plugin[] plugins) {
        Map<ClassLoader, String> m = new HashMap<>();
        for (Plugin p : plugins) {
            m.put(p.getClass().getClassLoader(), p.getName());
        }
        loaders = m;
    }

    @Override
    public String get() {
        Map<ClassLoader, String> map = loaders;
        Optional<String> name = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> frames
                .map(f -> f.getDeclaringClass().getClassLoader())
                .filter(l -> l != null && l != own && l != vault && map.containsKey(l))
                .map(map::get)
                .findFirst());
        return name.orElse(null);
    }
}
