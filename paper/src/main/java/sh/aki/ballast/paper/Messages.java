package sh.aki.ballast.paper;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Messages in each player's language, from lang/*.properties in MiniMessage. */
final class Messages {

    static final List<String> LANGUAGES = List.of("en", "ja");

    private final Map<String, Properties> texts;
    private final String forced;

    private Messages(Map<String, Properties> texts, String forced) {
        this.texts = texts;
        this.forced = forced;
    }

    /** @param language "auto" to follow each player's game language, or a language code */
    static Messages load(JavaPlugin plugin, String language) throws IOException {
        Map<String, Properties> texts = new HashMap<>();
        for (String lang : LANGUAGES) {
            Properties p = new Properties();
            try (InputStream in = plugin.getResource("lang/" + lang + ".properties")) {
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            // An admin's own file holds only the keys they changed, and wins over ours.
            File own = new File(plugin.getDataFolder(), "lang/" + lang + ".properties");
            if (own.isFile()) {
                Properties mine = new Properties();
                try (InputStream in = new FileInputStream(own)) {
                    mine.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                }
                p.putAll(mine);
            }
            texts.put(lang, p);
        }
        return new Messages(texts, LANGUAGES.contains(language) ? language : null);
    }

    String language(CommandSender to) {
        if (forced != null) {
            return forced;
        }
        Locale locale = to instanceof Player p ? p.locale() : Locale.getDefault();
        return LANGUAGES.contains(locale.getLanguage()) ? locale.getLanguage() : "en";
    }

    Component get(CommandSender to, String key, TagResolver... tags) {
        return MiniMessage.miniMessage().deserialize(raw(language(to), key), tags);
    }

    boolean has(String key) {
        return texts.get("en").containsKey(key);
    }

    String raw(String lang, String key) {
        String text = texts.get(lang).getProperty(key);
        return text != null ? text : texts.get("en").getProperty(key, key);
    }

    void send(CommandSender to, String key, TagResolver... tags) {
        to.sendMessage(get(to, key, tags));
    }

    void sendActionBar(CommandSender to, String key, TagResolver... tags) {
        to.sendActionBar(get(to, key, tags));
    }
}
