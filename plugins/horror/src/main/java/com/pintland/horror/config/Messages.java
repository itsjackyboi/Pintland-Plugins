package com.pintland.horror.config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * messages.yml, parsed with MiniMessage. Keys missing from the server's copy fall back to the
 * copy bundled in the jar, so new messages work after an upgrade without editing the file.
 */
public final class Messages {

    private final JavaPlugin plugin;
    private final MiniMessage mini = MiniMessage.miniMessage();
    private YamlConfiguration yaml = new YamlConfiguration();

    public Messages(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        yaml = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                yaml.setDefaults(YamlConfiguration.loadConfiguration(
                        new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read bundled messages.yml: " + e.getMessage());
        }
    }

    /** The raw MiniMessage string for a key, or "" when it is missing. */
    public String raw(String key) {
        // getString(key, def) would skip the bundled defaults, so fall back by hand.
        String value = yaml.getString(key);
        return value == null ? "" : value;
    }

    public boolean isBlank(String key) {
        return raw(key).isBlank();
    }

    public Component get(String key, TagResolver... resolvers) {
        TagResolver prefix = Placeholder.parsed("prefix", raw("prefix"));
        return mini.deserialize(raw(key), TagResolver.resolver(TagResolver.resolver(resolvers), prefix));
    }

    /** A list key as raw MiniMessage strings (falls back to the bundled list when missing). */
    public List<String> rawList(String key) {
        return yaml.getStringList(key);
    }

    /** Parses one MiniMessage string that came from messages.yml, with the prefix available. */
    public Component parse(String miniMessage, TagResolver... resolvers) {
        TagResolver prefix = Placeholder.parsed("prefix", raw("prefix"));
        return mini.deserialize(miniMessage, TagResolver.resolver(TagResolver.resolver(resolvers), prefix));
    }

    /** A list key (item lore), one component per line, with italics turned off. */
    public List<Component> list(String key, TagResolver... resolvers) {
        List<Component> out = new ArrayList<>();
        for (String line : yaml.getStringList(key)) {
            out.add(mini.deserialize(line, resolvers).decoration(TextDecoration.ITALIC, false));
        }
        return out;
    }

    /** Sends a chat message unless it is blank in messages.yml. */
    public void send(Audience to, String key, TagResolver... resolvers) {
        if (!isBlank(key)) {
            to.sendMessage(get(key, resolvers));
        }
    }

    /** Sends an actionbar message unless it is blank in messages.yml. */
    public void actionBar(Audience to, String key, TagResolver... resolvers) {
        if (!isBlank(key)) {
            to.sendActionBar(get(key, resolvers));
        }
    }

    /** A placeholder inserted as plain text. Use for anything a player could have typed, like names. */
    public static TagResolver tag(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    /** A placeholder whose value is itself MiniMessage, such as another entry from messages.yml. */
    public static TagResolver text(String name, String miniMessage) {
        return Placeholder.parsed(name, miniMessage);
    }
}
