package com.pintland.hottrident.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.configuration.ConfigurationSection;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** MiniMessage-backed messages from the messages: section of config.yml. */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final Map<String, String> raw = new HashMap<>();
    private String prefix = "";

    public Messages(ConfigurationSection section) {
        if (section != null) {
            for (String key : section.getKeys(false)) {
                raw.put(key, section.getString(key, ""));
            }
        }
        prefix = raw.getOrDefault("prefix", "");
    }

    public static MiniMessage mm() {
        return MM;
    }

    public static TagResolver text(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    public static TagResolver comp(String name, Component value) {
        return Placeholder.component(name, value);
    }

    public boolean isEmpty(String key) {
        String r = raw.get(key);
        return r != null && r.isEmpty();
    }

    public String rawOr(String key, String def) {
        String r = raw.get(key);
        return r == null || r.isEmpty() ? def : r;
    }

    public Component get(String key, TagResolver... tags) {
        String r = raw.get(key);
        if (r == null) r = "<red>[missing message: " + key + "]</red>";
        TagResolver all = TagResolver.builder()
                .resolver(Placeholder.parsed("prefix", prefix))
                .resolvers(tags)
                .build();
        return MM.deserialize(r, all);
    }

    public void send(Audience to, String key, TagResolver... tags) {
        if (isEmpty(key)) return;
        to.sendMessage(get(key, tags));
    }

    public void actionBar(Audience to, String key, TagResolver... tags) {
        if (isEmpty(key)) return;
        to.sendActionBar(get(key, tags));
    }

    public void title(Audience to, String titleKey, String subtitleKey, int fadeInTicks, int stayTicks, int fadeOutTicks,
                      TagResolver... tags) {
        Component title = titleKey == null || isEmpty(titleKey) ? Component.empty() : get(titleKey, tags);
        Component sub = subtitleKey == null || isEmpty(subtitleKey) ? Component.empty() : get(subtitleKey, tags);
        to.showTitle(Title.title(title, sub, Title.Times.times(
                Duration.ofMillis(fadeInTicks * 50L), Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(fadeOutTicks * 50L))));
    }
}
