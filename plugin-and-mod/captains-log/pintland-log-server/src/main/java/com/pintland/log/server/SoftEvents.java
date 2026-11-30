package com.pintland.log.server;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/**
 * Listen to another plugin's event by class name, so this plugin has no compile-time or
 * load-time dependency on it (EssentialsX, for example). If the class is missing, nothing is
 * registered and the feature is simply off.
 */
public final class SoftEvents {
    private SoftEvents() {}

    private static final Listener HOLDER = new Listener() { };

    /** @return true if the event class exists and the handler was registered. */
    public static boolean listen(Plugin plugin, String eventClass, EventPriority priority, Consumer<Event> handler) {
        Class<? extends Event> cls;
        try {
            cls = Class.forName(eventClass, true, Bukkit.getPluginManager().getClass().getClassLoader()).asSubclass(Event.class);
        } catch (ClassNotFoundException | ClassCastException e) {
            try {
                cls = Class.forName(eventClass).asSubclass(Event.class);
            } catch (ClassNotFoundException | ClassCastException e2) {
                return false;
            }
        }
        Class<? extends Event> type = cls;
        Bukkit.getPluginManager().registerEvent(type, HOLDER, priority, (listener, event) -> {
            if (type.isInstance(event)) {
                try {
                    handler.accept(event);
                } catch (RuntimeException ex) {
                    plugin.getLogger().log(Level.WARNING, "Error handling " + type.getSimpleName(), ex);
                }
            }
        }, plugin, true);
        return true;
    }

    /** Call a no-argument getter by name, or return null. */
    public static Object get(Object target, String method) {
        try {
            Method m = target.getClass().getMethod(method);
            return m.invoke(target);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
