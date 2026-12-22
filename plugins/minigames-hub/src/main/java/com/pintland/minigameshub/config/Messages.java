package com.pintland.minigameshub.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Messages from config.yml (MiniMessage). Keys missing from the server's file fall back to the defaults
 * bundled in the jar, so messages added in an update work with an older config.yml.
 */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Map<String, String> raw = new HashMap<>();
    private final Component prefix;

    private Messages(FileConfiguration c) {
        var section = c.getConfigurationSection("messages");
        var defaults = c.getDefaults() == null ? null : c.getDefaults().getConfigurationSection("messages");
        if (defaults != null) for (String k : defaults.getKeys(false)) raw.put(k, defaults.getString(k, ""));
        if (section != null) for (String k : section.getKeys(false)) raw.put(k, section.getString(k, ""));
        prefix = MM.deserialize(raw.getOrDefault("prefix", ""));
    }

    static Messages load(FileConfiguration c) {
        return new Messages(c);
    }

    public static TagResolver tag(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    public static TagResolver tag(String key, Component value) {
        return Placeholder.component(key, value);
    }

    /** The message, or an empty component if it's blank or missing. Never italic (for item names/lore). */
    public Component get(String key, TagResolver... tags) {
        String s = raw.get(key);
        if (s == null || s.isEmpty()) return Component.empty();
        return MM.deserialize(s, tags).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public String plain(String key) {
        return raw.getOrDefault(key, key);
    }

    public boolean has(String key) {
        String s = raw.get(key);
        return s != null && !s.isEmpty();
    }

    /** Chat with the prefix. Blank messages are not sent. */
    public void send(Audience to, String key, TagResolver... tags) {
        if (has(key)) to.sendMessage(prefix.append(get(key, tags)));
    }

    public void sendRaw(Audience to, Component line) {
        to.sendMessage(prefix.append(line));
    }

    public void actionBar(Audience to, String key, TagResolver... tags) {
        if (has(key)) to.sendActionBar(get(key, tags));
    }

    public void title(Audience to, String titleKey, String subKey, int fadeIn, int stay, int fadeOut, TagResolver... tags) {
        Component t = titleKey == null ? Component.empty() : get(titleKey, tags);
        Component s = subKey == null ? Component.empty() : get(subKey, tags);
        to.showTitle(Title.title(t, s, Title.Times.times(
                Duration.ofMillis(fadeIn * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(fadeOut * 50L))));
    }
}
