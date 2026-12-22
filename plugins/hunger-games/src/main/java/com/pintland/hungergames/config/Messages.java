package com.pintland.hungergames.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Player-facing strings from config.yml, parsed with MiniMessage. */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final Map<String, String> raw;

    private Messages(Map<String, String> raw) {
        this.raw = raw;
    }

    static Messages load(ConfigurationSection section) {
        Map<String, String> map = new HashMap<>();
        if (section != null) {
            // Include the jar's defaults so messages added in an update work with an older config.yml.
            Set<String> keys = new HashSet<>(section.getKeys(false));
            if (section.getDefaultSection() != null) keys.addAll(section.getDefaultSection().getKeys(false));
            for (String key : keys) {
                map.put(key, section.getString(key, ""));
            }
        }
        return new Messages(map);
    }

    public Component get(String key, TagResolver... tags) {
        return MM.deserialize(raw.getOrDefault(key, key), tags);
    }

    /** Sends a prefixed chat message. */
    public void send(Audience to, String key, TagResolver... tags) {
        to.sendMessage(get("prefix").append(get(key, tags)));
    }

    public void title(Audience to, String titleKey, String subtitleKey) {
        to.showTitle(Title.title(get(titleKey), subtitleKey == null ? Component.empty() : get(subtitleKey)));
    }
}
