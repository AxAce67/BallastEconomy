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
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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
        String lang = language(to);
        return render(to instanceof Player, raw(lang, "chat.run"), raw(lang, "chat.fill"), raw(lang, key), tags);
    }

    /**
     * Besides MiniMessage's own tags, messages use these, so that all of them look the same:
     * <ul>
     * <li>{@code <ok>}, {@code <warn>}, {@code <no>} and {@code <info>} start a message with a mark: done, look out,
     * not possible, for your information. {@code <row>} indents a line under a heading.
     * <li>{@code <cmd:'/mail'>} is a command that runs when clicked; {@code <suggest:'/land plot create '>} goes into
     * the chat box. A second argument is what is shown, a third is for when the pointer rests on it.
     * <li>{@code <button:'/mail':'Open'>} and {@code <fill:'/ballast tune release <key>':'Undo'>} do the same as
     * buttons. The message's own values can stand in their commands.
     * <li>{@code <link:'https://...':'Label'>} is a button that opens a page; the address is shown on it.
     * </ul>
     * The console cannot click and may lack the marks, so it gets coloured text and the commands themselves.
     */
    static Component render(boolean player, String runHint, String fillHint, String text, TagResolver... tags) {
        return MiniMessage.miniMessage().deserialize(text, TagResolver.resolver(TagResolver.resolver(tags),
                mark(player, "ok", "✔ ", NamedTextColor.GREEN),
                mark(player, "warn", "⚠ ", NamedTextColor.YELLOW),
                mark(player, "no", "✖ ", NamedTextColor.RED),
                mark(player, "info", "● ", NamedTextColor.GRAY),
                TagResolver.resolver("row", Tag.selfClosingInserting(Component.text("  "))),
                command(player, "cmd", true, false, runHint),
                command(player, "suggest", false, false, fillHint),
                command(player, "button", true, true, runHint),
                command(player, "fill", false, true, fillHint),
                link(player)));
    }

    private static TagResolver mark(boolean player, String name, String mark, TextColor color) {
        return TagResolver.resolver(name, player
                ? Tag.inserting(Component.text().color(NamedTextColor.WHITE).append(Component.text(mark, color)).build())
                : Tag.styling(color));
    }

    private static TagResolver link(boolean player) {
        return TagResolver.resolver("link", (given, ctx) -> {
            String url = PlainTextComponentSerializer.plainText()
                    .serialize(ctx.deserialize(given.popOr("link needs an address").value()));
            String label = given.hasNext() ? given.pop().value() : url;
            return Tag.selfClosingInserting(player
                    ? Component.text("[" + label + "]", NamedTextColor.AQUA).clickEvent(ClickEvent.openUrl(url))
                            .hoverEvent(HoverEvent.showText(Component.text(url, NamedTextColor.GRAY)))
                    : Component.text(url, NamedTextColor.YELLOW));
        });
    }

    private static TagResolver command(boolean player, String name, boolean run, boolean button, String hint) {
        return TagResolver.resolver(name, (given, ctx) -> {
            String command = PlainTextComponentSerializer.plainText()
                    .serialize(ctx.deserialize(given.popOr(name + " needs a command").value()));
            String label = given.hasNext() ? given.pop().value() : command.strip();
            String hover = given.hasNext() ? given.pop().value() : hint;
            if (!player) {
                return Tag.selfClosingInserting(Component.text(button ? "(" + command.strip() + ")" : label,
                        NamedTextColor.YELLOW));
            }
            return Tag.selfClosingInserting(Component.text(button ? "[" + label + "]" : label,
                            button ? NamedTextColor.AQUA : NamedTextColor.YELLOW)
                    .clickEvent(run ? ClickEvent.runCommand(command) : ClickEvent.suggestCommand(command))
                    .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY))));
        });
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
